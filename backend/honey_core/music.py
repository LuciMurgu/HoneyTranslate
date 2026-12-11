"""Turn Claude's song ideas into songs that really exist, with links to play them.

Language models sometimes invent song titles or pair a title with the wrong
artist. So Claude proposes 2-3 candidates per slot, and each one is checked
against MusicBrainz, the open music encyclopedia. The first candidate that
matches a real recording wins; if none matches, the slot is left empty rather
than showing a made-up song.

Only the song title and artist are sent to MusicBrainz, never message text.
"""

from __future__ import annotations

import logging
import math
import re
import threading
import time
import unicodedata
from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from typing import Callable, Literal, Protocol
from urllib.parse import quote, quote_plus

import httpx

from .guardrails import strip_advice
from .schema import MusicIdeas, MusicPicks, SongIdea, SongPick, Taste

log = logging.getLogger(__name__)

MUSIC_NOTE = (
    "Songs picked by AI to match the mood. They are not advice, and lyrics may "
    "not fit every detail."
)
MUSIC_NOTE_RO = (
    "Melodii alese de AI după starea mesajului. Nu sunt un sfat, iar versurile "
    "pot să nu se potrivească în toate detaliile."
)


@dataclass(frozen=True)
class CatalogMatch:
    title: str
    artist: str
    year: str | None
    source_url: str
    # MusicBrainz recording id: the key a future song-feature table will use.
    recording_id: str | None = None


class MusicCatalog(Protocol):
    def find(self, title: str, artist: str) -> CatalogMatch | None:
        """Return the catalog's canonical song if title+artist really exist, else None."""


Slot = Literal["message_song", "gentle_song", "after_song"]


@dataclass(frozen=True)
class MatchContext:
    """What a ranker may know about the message. Numbers only, never message text.

    A future wave-based ranker adds the message's valence/arousal trajectory here.
    """

    intensity: int
    primary_emotion: str
    secondary_emotions: tuple[str, ...]
    language: str
    # The listener's on-device taste, if they shared it with this request.
    taste: Taste | None = None


@dataclass(frozen=True)
class Candidate:
    idea: SongIdea
    match: CatalogMatch


class SongRanker(Protocol):
    """Orders verified candidates for one slot, best first.

    Plug-in point for wave-based matching: compare the message's emotional wave
    with each song's wave (looked up by `candidate.match.recording_id`) and sort.
    Return an empty list to show nothing for that slot.
    """

    def rank(self, slot: Slot, candidates: list[Candidate], context: MatchContext) -> list[Candidate]: ...


# --- matching -------------------------------------------------------------

_BRACKETS = re.compile(r"\s*[\(\[][^\)\]]*[\)\]]")
_FEAT = re.compile(r"\s+(?:feat\.?|ft\.?|featuring|with)\s+.*$", re.IGNORECASE)
_NON_WORD = re.compile(r"[^\w]+")


def normalize(text: str) -> str:
    """'Don’t Stop Me Now (Remastered 2011)' -> 'dont stop me now'."""
    text = _FEAT.sub("", _BRACKETS.sub("", text))
    text = unicodedata.normalize("NFKD", text)
    text = "".join(c for c in text if not unicodedata.combining(c))
    text = text.casefold().replace("&", " and ").replace("'", "").replace("’", "")
    return " ".join(_NON_WORD.sub(" ", text).split()).removeprefix("the ")


def titles_match(proposed: str, found: str) -> bool:
    return normalize(proposed) == normalize(found)


def artists_match(proposed: str, credited: str) -> bool:
    a, b = normalize(proposed), normalize(credited)
    if not a or not b:
        return False
    # "Simon & Garfunkel" vs "Simon and Garfunkel", or "Beyoncé" vs "Beyoncé & Jay-Z".
    return a == b or a in b or b in a


# --- MusicBrainz ----------------------------------------------------------


class MusicBrainzCatalog:
    """Looks songs up in MusicBrainz (https://musicbrainz.org/doc/MusicBrainz_API).

    Free and keyless. Its rules: send a descriptive User-Agent, and make at most
    one request per second per IP. Lookups are cached, so popular songs cost
    nothing after the first time. For high traffic, point `base_url` at a
    self-hosted MusicBrainz mirror.
    """

    def __init__(
        self,
        user_agent: str = "HoneyTranslate/0.1 ( https://github.com/LuciMurgu/HoneyTranslate )",
        base_url: str = "https://musicbrainz.org/ws/2",
        client: httpx.Client | None = None,
        min_interval: float = 1.0,
        min_score: int = 80,
        cache_size: int = 2048,
    ) -> None:
        self._http = client or httpx.Client(
            base_url=base_url, headers={"User-Agent": user_agent}, timeout=4.0
        )
        self._min_interval = min_interval
        self._min_score = min_score
        self._lock = threading.Lock()
        self._last_call = 0.0
        self._cache_lock = threading.Lock()
        self._cache: OrderedDict[tuple[str, str], CatalogMatch | None] = OrderedDict()
        self._cache_size = cache_size

    def find(self, title: str, artist: str) -> CatalogMatch | None:
        key = (normalize(title), normalize(artist))
        with self._cache_lock:
            if key in self._cache:
                self._cache.move_to_end(key)
                return self._cache[key]
        match = self._search(title, artist)
        with self._cache_lock:
            self._cache[key] = match
            if len(self._cache) > self._cache_size:
                self._cache.popitem(last=False)
        return match

    def _search(self, title: str, artist: str) -> CatalogMatch | None:
        query = f'recording:"{_lucene_escape(title)}" AND artist:"{_lucene_escape(artist)}"'
        self._throttle()
        r = self._http.get("/recording", params={"query": query, "fmt": "json", "limit": 10})
        r.raise_for_status()
        best: CatalogMatch | None = None
        best_date = "9999"
        for rec in r.json().get("recordings", []):
            if int(rec.get("score", 0)) < self._min_score:
                continue
            credit = "".join(
                c.get("name", "") + c.get("joinphrase", "") for c in rec.get("artist-credit", [])
            )
            if not (titles_match(title, rec.get("title", "")) and artists_match(artist, credit)):
                continue
            date = rec.get("first-release-date") or "9999"
            year = date[:4] if date != "9999" else None
            candidate = CatalogMatch(
                title=rec["title"],
                artist=credit,
                year=year,
                source_url=f"https://musicbrainz.org/recording/{rec['id']}",
                recording_id=rec["id"],
            )
            # Many recordings of one song exist (live, remaster...). Prefer the one
            # with the earliest release date, which is usually the original.
            if best is None or date < best_date:
                best, best_date = candidate, date
        return best

    def _throttle(self) -> None:
        with self._lock:
            wait = self._last_call + self._min_interval - time.monotonic()
            if wait > 0:
                time.sleep(wait)
            self._last_call = time.monotonic()


def _lucene_escape(text: str) -> str:
    return re.sub(r'([+\-!(){}\[\]^"~*?:\\/]|&&|\|\|)', r"\\\1", text)


# --- picking --------------------------------------------------------------


def play_links(title: str, artist: str) -> tuple[str, str]:
    """Search links that open the Spotify / YouTube Music app when installed."""
    q = f"{title} {artist}"
    return (
        f"https://open.spotify.com/search/{quote(q, safe='')}",
        f"https://music.youtube.com/search?q={quote_plus(q)}",
    )


# --- vibes ----------------------------------------------------------------

# Each vibe is a point on the valence/arousal plane used by the wave design:
# valence -1 dark .. 1 warm, arousal -1 still .. 1 intense.
VIBE_ANCHORS: dict[str, tuple[float, float]] = {
    "love": (0.7, 0.1),  # warm, tender
    "heat": (-0.2, 0.8),  # intense: anger, passion, urgency
    "ache": (-0.6, -0.3),  # hurt, longing, sadness
    "balance": (0.2, -0.6),  # steady, quiet, settled
}
_VIBE_SHARPNESS = 3.0


def vibe_profile(valence: float, arousal: float) -> tuple[str, dict[str, float]]:
    """Peak vibe and the share of each vibe, from where the song sits on the plane."""
    weights = {
        name: math.exp(-_VIBE_SHARPNESS * ((valence - v) ** 2 + (arousal - a) ** 2))
        for name, (v, a) in VIBE_ANCHORS.items()
    }
    total = sum(weights.values())
    mix = {name: round(w / total, 2) for name, w in weights.items()}
    peak = max(weights, key=weights.__getitem__)
    return peak, mix


_QUOTES = re.compile(r"[\"“”„«»]")


def clean_translation(text: str, limit: int = 140) -> str:
    """One plain line: no quote marks (so no quoted lyrics), no advice, bounded length."""
    text, _ = strip_advice(_QUOTES.sub("", text).strip())
    text = " ".join(text.split())
    if len(text) > limit:
        text = text[: limit - 1].rsplit(" ", 1)[0] + "…"
    return text


def _to_pick(c: Candidate) -> SongPick:
    why, _ = strip_advice(c.idea.why)
    spotify, youtube = play_links(c.match.title, c.match.artist)
    vibe, mix = vibe_profile(c.idea.valence, c.idea.arousal)
    return SongPick(
        translation=clean_translation(c.idea.translation),
        vibe=vibe,
        vibe_mix=mix,
        valence=c.idea.valence,
        arousal=c.idea.arousal,
        arc=c.idea.arc[:8] if len(c.idea.arc) >= 2 else [],
        title=c.match.title,
        artist=c.match.artist,
        year=c.match.year,
        why=why,
        spotify_url=spotify,
        youtube_music_url=youtube,
        source_url=c.match.source_url,
        recording_id=c.match.recording_id,
    )


IdeaFilter = Callable[[Slot, SongIdea], bool]


def _verify(
    catalog: MusicCatalog,
    ideas: list[SongIdea],
    exclude: set[tuple[str, str]],
    deadline: float,
    stop_at_first: bool,
) -> list[Candidate]:
    """Check ideas against the catalog, in Claude's order. Unverifiable ideas are dropped."""
    found: list[Candidate] = []
    for idea in ideas:
        if time.monotonic() > deadline:
            log.info("music lookup deadline reached")
            break
        key = (normalize(idea.title), normalize(idea.artist))
        if key in exclude:
            continue
        try:
            match = catalog.find(idea.title, idea.artist)
        except Exception:  # network, rate limit, bad JSON: music is optional
            log.warning("music catalog lookup failed", exc_info=True)
            break
        if match is None:
            continue
        found.append(Candidate(idea, match))
        if stop_at_first:
            break
    return found


# How many known songs each manner keeps. MusicBrainz allows ~1 lookup/s, so
# the total stays small; the deadline cuts it shorter when the catalog is slow.
KEEP = {"message_song": 3, "gentle_song": 3, "after_song": 3}


def _choose(
    slot: Slot,
    catalog: MusicCatalog,
    ideas: list[SongIdea],
    exclude: set[tuple[str, str]],
    deadline: float,
    ranker: SongRanker | None,
    context: MatchContext | None,
    keep: IdeaFilter | None,
) -> list[SongPick]:
    want = KEEP[slot]
    # Filter before looking anything up: it saves MusicBrainz calls.
    ideas = [i for i in ideas[: want + 1] if keep is None or keep(slot, i)]
    # Without a ranker Claude's order decides, so stop once enough real songs are
    # found. A ranker needs every candidate to compare.
    found: list[Candidate] = []
    for idea in ideas:
        if ranker is None and len(found) >= want:
            break
        got = _verify(catalog, [idea], exclude, deadline, stop_at_first=True)
        if not got and time.monotonic() > deadline:
            break
        found += got
    if ranker is not None and context is not None and found:
        try:
            found = ranker.rank(slot, found, context)
        except Exception:
            log.warning("song ranker failed; keeping model order", exc_info=True)
    picks: list[SongPick] = []
    for c in found:
        if any(titles_match(c.match.title, p.title) for p in picks):
            continue
        picks.append(_to_pick(c))
        if len(picks) >= want:
            break
    return picks


def pick_songs(
    catalog: MusicCatalog,
    ideas: MusicIdeas,
    language: str = "en",
    budget_s: float = 12.0,
    ranker: SongRanker | None = None,
    context: MatchContext | None = None,
    keep: IdeaFilter | None = None,
) -> MusicPicks | None:
    """Verify Claude's ideas and keep a few real songs per manner. None if nothing verified.

    `keep(slot, idea)` can drop ideas before they are looked up (see taste.allowed).
    """
    deadline = time.monotonic() + budget_s
    # Avoid recommending the top message_song idea again in another manner.
    taken = {(normalize(i.title), normalize(i.artist)) for i in ideas.message_song[:1]}
    with ThreadPoolExecutor(max_workers=3) as pool:
        first = pool.submit(
            _choose, "message_song", catalog, ideas.message_song, set(), deadline, ranker, context, keep
        )
        gentle = pool.submit(
            _choose, "gentle_song", catalog, ideas.gentle_song, taken, deadline, ranker, context, keep
        )
        second = pool.submit(
            _choose, "after_song", catalog, ideas.after_song, taken, deadline, ranker, context, keep
        )
        message_songs, gentle_songs, after = first.result(), gentle.result(), second.result()
    gentle_songs = [g for g in gentle_songs if not any(titles_match(g.title, m.title) for m in message_songs)]
    calm_songs = [a for a in after if not any(titles_match(a.title, m.title) for m in message_songs + gentle_songs)]
    after_song = calm_songs[0] if calm_songs else None
    if not (message_songs or gentle_songs or after_song):
        return None
    return MusicPicks(
        message_song=message_songs[0] if message_songs else None,
        after_song=after_song,
        message_songs=message_songs,
        gentle_songs=gentle_songs,
        calm_songs=calm_songs,
        note=MUSIC_NOTE_RO if language == "ro" else MUSIC_NOTE,
    )
