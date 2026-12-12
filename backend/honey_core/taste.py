"""Personal song ranking from the listener's on-device taste.

The learning happens on the phone: onboarding answers plus thumbs up/down feed a
small Beta-Bernoulli learner per vibe (Thompson sampling, so it keeps exploring).
Each request carries only the result, a few numbers and up to 25 artist names
(`Taste`). This module turns that into an order over the songs MusicBrainz
verified. The server keeps nothing between requests.

Scoring, per verified candidate (higher is better):

    vibe fit     sum over vibes of learned weight x the song's share of that vibe
    goal fit     afterwards slot only: closeness to what the listener wants music
                 to do after a hard message (calm / lift / feel)
    era          the song comes from the listener's era (or next to it); with no
                 era chosen, the house default leans to songs from before 2010
    artists      the listener named the artist, or keeps liking them; a smaller
                 bonus for artists they often listen to (optional YouTube likes or
                 music apps, learned on the phone)
    reader fit   afterwards slot only, when the listener uses the check-in: how they
                 usually feel after messages this intense. The target sits halfway
                 between that state and where they want to land (the iso principle:
                 meet the listener where they are, then move them gently)
    model order  small bonus for the order Claude proposed, so ties keep its pick

Calm limit: a "Calm me" song must actually be settled. Songs darker than -0.3
valence (-0.5 for listeners who chose "let me feel it first") or with energy above 0.2
(0.4 for "lift me gently") are dropped, for every listener. The evaluation of Dec 12 2026 found sad songs served
there (The Night We Met, Breathe Me) because the calm target only applied with taste.

Care limit: the message song mirrors the sender's mood. Sad music can deepen a
low mood for people who ruminate, so message songs darker than the listener's
floor (default -0.6 valence) are dropped. The floor is never below -0.85, even
when the listener asks to "feel it".
"""

from __future__ import annotations

import math

from .music import Candidate, MatchContext, Slot, normalize, vibe_profile
from .schema import Band, SongIdea, Taste

DEFAULT_MIRROR_FLOOR = -0.6
FEEL_MIRROR_FLOOR = -0.85
MIN_MIRROR_FLOOR = -0.85

# "Calm me" must be settled: not darker than this, and not more energetic than CALM_MAX_AROUSAL.
CALM_MIN_VALENCE = -0.3
CALM_FEEL_MIN_VALENCE = -0.5
CALM_MAX_AROUSAL = 0.2
CALM_LIFT_MAX_AROUSAL = 0.4  # "lift me gently" may carry a little more energy

# Where each after-goal sits on the valence/arousal plane.
GOAL_TARGETS: dict[str, tuple[float, float]] = {
    "calm": (0.2, -0.7),  # quiet, settled
    "lift": (0.55, 0.0),  # gently warmer, not forced cheer
    "feel": (-0.3, -0.4),  # stays near the feeling, but slower
}

# Where the afterwards song should lead when the listener named no goal: settled.
DEFAULT_LANDING: tuple[float, float] = (0.2, -0.5)

W_VIBE = 1.0
W_READER = 0.5
W_GOAL = 0.6
W_ERA_EXACT = 0.4
W_ERA_NEAR = 0.15
W_ARTIST = 0.6
W_LISTENS = 0.3
# House default (Lucian, Dec 2026): mostly older music, newer only for hits or indie.
CLASSIC_BEFORE = 2010
W_CLASSIC = 0.25
W_ORDER = 0.15


def mirror_floor(taste: Taste | None) -> float:
    """The darkest message song this listener is shown."""
    if taste is None:
        return DEFAULT_MIRROR_FLOOR
    if taste.mirror_floor is not None:
        return max(MIN_MIRROR_FLOOR, taste.mirror_floor)
    return FEEL_MIRROR_FLOOR if taste.after_goal == "feel" else DEFAULT_MIRROR_FLOOR


def intensity_band(intensity: int) -> Band:
    return "low" if intensity <= 3 else "mid" if intensity <= 6 else "high"


def reader_target(taste: Taste, intensity: int | None) -> tuple[float, float] | None:
    """Iso-principle target for the afterwards song, or None without check-in data."""
    if intensity is None:
        return None
    state = taste.reader_states.get(intensity_band(intensity))
    if state is None:
        return None
    lv, la = GOAL_TARGETS[taste.after_goal] if taste.after_goal else DEFAULT_LANDING
    return (state.valence + lv) / 2, (state.arousal + la) / 2


def _era_start(era: str) -> int:
    return int(era[:4])


def _artist_hit(names: list[str], credited: str) -> bool:
    credit = normalize(credited)
    for name in names:
        n = normalize(name)
        if n and (n == credit or n in credit.split(" and ")):
            return True
    return False


def score(candidate: Candidate, slot: Slot, taste: Taste, order: int, intensity: int | None = None) -> float:
    idea, match = candidate.idea, candidate.match
    _, mix = vibe_profile(idea.valence, idea.arousal)
    weights = taste.after_vibes if slot == "after_song" else taste.message_vibes
    s = W_VIBE * sum(weights.get(v, 1.0) * share for v, share in mix.items())

    if slot == "after_song" and taste.after_goal:
        tv, ta = GOAL_TARGETS[taste.after_goal]
        dist = math.hypot(idea.valence - tv, idea.arousal - ta)  # 0 .. ~2.8
        s -= W_GOAL * dist

    target = reader_target(taste, intensity) if slot == "after_song" else None
    if target:
        s -= W_READER * math.hypot(idea.valence - target[0], idea.arousal - target[1])

    if match.year and match.year.isdigit():
        year = int(match.year)
        if taste.era:
            start = _era_start(taste.era)
            if start <= year < start + 10:
                s += W_ERA_EXACT
            elif start - 10 <= year < start + 20:
                s += W_ERA_NEAR
        elif year < CLASSIC_BEFORE:
            s += W_CLASSIC

    if taste.artists and _artist_hit(taste.artists, match.artist):
        s += W_ARTIST
    elif taste.listens_to and _artist_hit(taste.listens_to, match.artist):
        s += W_LISTENS

    return s - W_ORDER * order


def allowed(slot: Slot, idea: SongIdea, taste: Taste | None) -> bool:
    """Checked before the catalog lookup, for every listener (with or without taste):
    too-dark message songs, calm songs that aren't settled, and artists the listener
    keeps turning down are skipped."""
    if slot == "after_song":
        floor = CALM_FEEL_MIN_VALENCE if taste and taste.after_goal == "feel" else CALM_MIN_VALENCE
        ceiling = CALM_LIFT_MAX_AROUSAL if taste and taste.after_goal == "lift" else CALM_MAX_AROUSAL
        if idea.valence < floor or idea.arousal > ceiling:
            return False
    elif idea.valence < mirror_floor(taste):
        return False
    return not (taste and _artist_hit(taste.avoid_artists, idea.artist))


class TasteRanker:
    """SongRanker that orders verified songs by the listener's taste (see module doc)."""

    def rank(self, slot: Slot, candidates: list[Candidate], context: MatchContext) -> list[Candidate]:
        taste = context.taste or Taste()
        kept = [c for c in candidates if allowed(slot, c.idea, taste)]
        scored = [(score(c, slot, taste, i, context.intensity), i, c) for i, c in enumerate(kept)]
        scored.sort(key=lambda t: (-t[0], t[1]))
        return [c for _, _, c in scored]
