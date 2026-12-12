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
    # How much listeners play it (Deezer's rank, 0..1,000,000), when the catalog says.
    popularity: int | None = None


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
    # The summary's own valence/arousal for the message, when it gave one.
    message_point: tuple[float, float] | None = None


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
        params = {"query": query, "fmt": "json", "limit": 10}
        # MusicBrainz answers 503 when an IP goes over its rate (common on shared hosting
        # IPs): wait a moment and try once more before giving up on this song.
        for attempt in range(2):
            self._throttle()
            try:
                r = self._http.get("/recording", params=params)
            except httpx.TimeoutException:
                if attempt:
                    raise
                time.sleep(1.5)
                continue
            if r.status_code in (429, 503) and not attempt:
                time.sleep(1.5)
                continue
            break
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


class DeezerCatalog:
    """Looks songs up in Deezer's public search API (keyless, about 50 requests per 5 s).

    Used first because MusicBrainz's 1-request-a-second rule, counted per IP, is often
    already spent on shared hosting. A match needs the same title and artist, as above.
    """

    def __init__(self, base_url: str = "https://api.deezer.com", client: httpx.Client | None = None,
                 cache_size: int = 2048) -> None:
        self._http = client or httpx.Client(base_url=base_url, timeout=4.0)
        self._cache: OrderedDict[tuple[str, str], CatalogMatch | None] = OrderedDict()
        self._cache_lock = threading.Lock()
        self._cache_size = cache_size

    def find(self, title: str, artist: str) -> CatalogMatch | None:
        key = (normalize(title), normalize(artist))
        with self._cache_lock:
            if key in self._cache:
                self._cache.move_to_end(key)
                return self._cache[key]
        q = f'artist:"{artist.replace(chr(34), "")}" track:"{title.replace(chr(34), "")}"'
        r = self._http.get("/search", params={"q": q, "limit": 10})
        r.raise_for_status()
        body = r.json()
        if "error" in body:  # Deezer reports quota and other errors with HTTP 200
            raise RuntimeError(f"deezer: {body['error']}")
        match = None
        for t in body.get("data", []):
            name = (t.get("artist") or {}).get("name", "")
            found = t.get("title_short") or t.get("title", "")
            if not ((titles_match(title, found) or titles_match(title, t.get("title", ""))) and artists_match(artist, name)):
                continue
            # Several versions (live, remaster, karaoke) can match: keep the one listeners
            # play most, which is almost always the well-known original.
            rank = int(t.get("rank") or 0)
            if match is None or rank > (match.popularity or 0):
                match = CatalogMatch(title=found, artist=name, year=None, popularity=rank,
                                     source_url=t.get("link") or f"https://www.deezer.com/track/{t.get('id')}")
        with self._cache_lock:
            self._cache[key] = match
            if len(self._cache) > self._cache_size:
                self._cache.popitem(last=False)
        return match


class ChainCatalog:
    """Asks each catalog in turn. The next one is asked only when one fails (error),
    not when it says a song doesn't exist, so a made-up song stays rejected."""

    def __init__(self, *catalogs: MusicCatalog) -> None:
        self._catalogs = catalogs
        # Counts only (no titles), shown on /health so the operator can see which
        # catalog actually answers from this server.
        self.stats: dict[str, dict[str, object]] = {
            type(c).__name__: {"found": 0, "not_found": 0, "errors": 0, "last_error": ""} for c in catalogs
        }

    def find(self, title: str, artist: str) -> CatalogMatch | None:
        error: Exception | None = None
        for cat in self._catalogs:
            st = self.stats[type(cat).__name__]
            try:
                match = cat.find(title, artist)
                st["found" if match else "not_found"] += 1  # type: ignore[operator]
                return match
            except Exception as e:  # noqa: BLE001
                log.warning("music catalog %s failed: %s", type(cat).__name__, e)
                st["errors"] += 1  # type: ignore[operator]
                st["last_error"] = f"{type(e).__name__}: {str(e)[:80]}"
                error = e
        if error:
            raise error
        return None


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
    if len(text) < 8 or " " not in text:  # a stray token ("x") is not a translation
        return ""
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
        popularity=c.match.popularity,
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
        except Exception:  # network, rate limit, bad JSON: try the next idea
            log.warning("music catalog lookup failed", exc_info=True)
            continue
        if match is None:
            continue
        found.append(Candidate(idea, match))
        if stop_at_first:
            break
    return found


# How many known songs each manner keeps. MusicBrainz allows ~1 lookup/s, so
# the total stays small; the deadline cuts it shorter when the catalog is slow.
KEEP = {"message_song": 3, "gentle_song": 2, "after_song": 2}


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
    # Filter before looking anything up: it saves catalog calls.
    ideas = [i for i in ideas[: want + 2] if keep is None or keep(slot, i)]
    # Without a ranker Claude's order (best fit first) decides, so stop once enough
    # well-loved real songs are found. A ranker needs every candidate to compare.
    found: list[Candidate] = []
    for idea in ideas:
        if ranker is None and sum(1 for c in found if not _obscure(c)) >= want:
            break
        got = _verify(catalog, [idea], exclude, deadline, stop_at_first=True)
        if not got and time.monotonic() > deadline:
            break
        found += got
    # Songs few people play go last: fit first, but among fitting songs the loved ones.
    found = [c for c in found if not _obscure(c)] + [c for c in found if _obscure(c)]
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


# Deezer rank under this (out of 1,000,000) means few listeners play the recording.
# Well-loved classics sit around 500,000-900,000; deep cuts and covers far lower.
OBSCURE_RANK = 150_000


def _obscure(c: Candidate) -> bool:
    return c.match.popularity is not None and c.match.popularity < OBSCURE_RANK


# Hand-checked songs for when the catalog can't confirm Claude's ideas in time.
# (title, artist, year, valence, arousal, what it's about in English, in Romanian)
FALLBACK: dict[str, dict[str, list[tuple[str, str, str, float, float, str, str]]]] = {
    "message_song": {
        "ache": [
            ("Someone Like You", "Adele", "2011", -0.6, -0.2,
             "Accepting that someone has moved on, while still aching for them.",
             "Acceptarea că cineva a mers mai departe, deși încă doare."),
            ("Everybody Hurts", "R.E.M.", "1992", -0.5, -0.4,
             "Everyone goes through dark days, and no one is alone in them.",
             "Toată lumea trece prin zile grele și nimeni nu e singur în ele."),
            ("The Night We Met", "Lord Huron", "2015", -0.6, -0.3,
             "Wishing to go back to a time with someone who is now missed.",
             "Dorința de a te întoarce la un timp cu cineva care îți lipsește."),
        ],
        "heat": [
            ("Rolling in the Deep", "Adele", "2010", -0.3, 0.8,
             "Hurt turned into fierce anger at someone who broke trust.",
             "Durere transformată în furie față de cineva care a trădat încrederea."),
            ("Since U Been Gone", "Kelly Clarkson", "2004", 0.1, 0.9,
             "Frustration with a partner, and relief at finally being free.",
             "Frustrare față de un partener și ușurarea de a fi în sfârșit liber."),
            ("You Oughta Know", "Alanis Morissette", "1995", -0.4, 0.9,
             "Raw anger at being left and replaced.",
             "Furie fără filtru pentru că ai fost părăsit și înlocuit."),
        ],
        "love": [
            ("Make You Feel My Love", "Adele", "2008", 0.7, -0.2,
             "Promising steady love and comfort through hard times.",
             "Promisiunea unei iubiri statornice și a alinării în vremuri grele."),
            ("Lucky", "Jason Mraz", "2008", 0.8, 0.0,
             "Feeling lucky to be in love with your best friend.",
             "Norocul de a fi îndrăgostit de cel mai bun prieten."),
            ("Just the Way You Are", "Bruno Mars", "2010", 0.9, 0.4,
             "Telling someone they are perfect exactly as they are.",
             "A-i spune cuiva că e perfect exact așa cum este."),
        ],
        "balance": [
            ("Let It Be", "The Beatles", "1970", 0.3, -0.5,
             "Finding peace by letting hard things be in troubled times.",
             "Liniștea găsită lăsând lucrurile grele să fie, în vremuri tulburi."),
            ("The Sound of Silence", "Simon & Garfunkel", "1964", -0.2, -0.5,
             "Loneliness and people failing to really talk to each other.",
             "Singurătatea și oamenii care nu reușesc să vorbească cu adevărat."),
        ],
    },
    "gentle_song": {
        "love": [
            ("Lean on Me", "Bill Withers", "1972", 0.7, 0.1,
             "Offering to be there and carry part of the load.",
             "Oferta de a fi acolo și de a duce o parte din greutate."),
            ("You've Got a Friend", "Carole King", "1971", 0.7, -0.2,
             "Whenever you need someone, a friend will come.",
             "Oricând ai nevoie de cineva, un prieten va veni."),
            ("Here Comes the Sun", "The Beatles", "1969", 0.8, 0.2,
             "After a long cold stretch, warmth and light are returning.",
             "După o perioadă lungă și rece, căldura și lumina se întorc."),
        ],
    },
    "after_song": {
        "balance": [
            ("Holocene", "Bon Iver", "2011", 0.2, -0.7,
             "Feeling small in a vast world, and finding peace in that.",
             "Senzația că ești mic într-o lume vastă și liniștea găsită în asta."),
            ("Pink Moon", "Nick Drake", "1972", 0.1, -0.6,
             "A quiet, gentle song about change that comes to everyone.",
             "Un cântec liniștit despre schimbarea care vine pentru toți."),
            ("Fade Into You", "Mazzy Star", "1993", 0.0, -0.7,
             "A slow, dreamy wish to be close to someone.",
             "O dorință lentă și visătoare de a fi aproape de cineva."),
        ],
    },
}


def fallback_picks(
    slot: Slot, vibe: str, language: str, used: list[str], keep: IdeaFilter | None = None
) -> list[SongPick]:
    """Up to KEEP[slot] hand-checked songs for a slot, nearest vibe first, none already used."""
    table = FALLBACK[slot]
    rows = table.get(vibe) or next(iter(table.values()))
    if vibe in table:
        rows = rows + [r for v, rs in table.items() if v != vibe for r in rs]
    picks: list[SongPick] = []
    for title, artist, year, valence, arousal, en, ro in rows:
        if any(titles_match(title, u) for u in used):
            continue
        idea = SongIdea(title=title, artist=artist, why="", translation=ro if language == "ro" else en,
                        valence=valence, arousal=arousal, arc=[])
        if keep is not None and not keep(slot, idea):
            continue
        spotify, youtube = play_links(title, artist)
        peak, mix = vibe_profile(valence, arousal)
        picks.append(SongPick(
            title=title, artist=artist, year=year, why="", translation=idea.translation,
            vibe=peak, vibe_mix=mix, valence=valence, arousal=arousal,
            spotify_url=spotify, youtube_music_url=youtube,
            source_url="https://musicbrainz.org/search?type=recording&query=" + quote_plus(f"{title} {artist}"),
        ))
        if len(picks) >= KEEP[slot]:
            break
    return picks


def _message_vibe(ideas: MusicIdeas, context: MatchContext | None) -> str:
    """The vibe the backup "Feel it" songs should carry: the message's own reading first
    (its valence/arousal, else its emotion words), and only then Claude's first song idea,
    which may be one the catalog could not confirm or the care floor dropped."""
    if context is not None:
        point = context.message_point
        if point is None:
            # Imported here: song_recipe imports this module.
            from .song_recipe import emotion_point

            point = emotion_point([context.primary_emotion, *context.secondary_emotions])
        if point is not None:
            return vibe_profile(*point)[0]
    first = ideas.message_song[0] if ideas.message_song else None
    return vibe_profile(first.valence, first.arousal)[0] if first else "ache"


def pick_songs(
    catalog: MusicCatalog,
    ideas: MusicIdeas,
    language: str = "en",
    budget_s: float = 15.0,
    ranker: SongRanker | None = None,
    context: MatchContext | None = None,
    keep: IdeaFilter | None = None,
    fill: bool = False,
) -> MusicPicks | None:
    """Verify Claude's ideas and keep a few real songs per manner. None if nothing verified.

    `keep(slot, idea)` can drop ideas before they are looked up (see taste.allowed).
    `fill=True` fills a choice the catalog couldn't confirm with a hand-checked song.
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
    # Music is the heart of the app: a choice must never come back empty because the
    # catalog was slow or rate-limited. Then a known song, checked by hand, fills it.
    used = [p.title for p in message_songs + gentle_songs + calm_songs]
    if fill and not message_songs:
        vibe = _message_vibe(ideas, context)
        message_songs = fallback_picks("message_song", vibe, language, used, keep)
        used += [p.title for p in message_songs]
    if fill and not gentle_songs:
        gentle_songs = fallback_picks("gentle_song", "love", language, used, keep)
        used += [p.title for p in gentle_songs]
    if fill and not calm_songs:
        calm_songs = fallback_picks("after_song", "balance", language, used, keep)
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
