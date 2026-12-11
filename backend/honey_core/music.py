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
import re
import threading
import time
import unicodedata
from collections import OrderedDict
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass
from typing import Protocol
from urllib.parse import quote, quote_plus

import httpx

from .guardrails import strip_advice
from .schema import MusicIdeas, MusicPicks, SongIdea, SongPick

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


class MusicCatalog(Protocol):
    def find(self, title: str, artist: str) -> CatalogMatch | None:
        """Return the catalog's canonical song if title+artist really exist, else None."""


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


def _verify_first(
    catalog: MusicCatalog, ideas: list[SongIdea], exclude: set[tuple[str, str]], deadline: float
) -> SongPick | None:
    for idea in ideas[:3]:
        if time.monotonic() > deadline:
            log.info("music lookup deadline reached")
            return None
        key = (normalize(idea.title), normalize(idea.artist))
        if key in exclude:
            continue
        try:
            match = catalog.find(idea.title, idea.artist)
        except Exception:  # network, rate limit, bad JSON: music is optional
            log.warning("music catalog lookup failed", exc_info=True)
            return None
        if match is None:
            continue
        why, _ = strip_advice(idea.why)
        spotify, youtube = play_links(match.title, match.artist)
        return SongPick(
            title=match.title,
            artist=match.artist,
            year=match.year,
            why=why,
            spotify_url=spotify,
            youtube_music_url=youtube,
            source_url=match.source_url,
        )
    return None


def pick_songs(
    catalog: MusicCatalog, ideas: MusicIdeas, language: str = "en", budget_s: float = 10.0
) -> MusicPicks | None:
    """Verify Claude's ideas and keep one real song per slot. None if nothing verified."""
    deadline = time.monotonic() + budget_s
    with ThreadPoolExecutor(max_workers=2) as pool:
        first = pool.submit(_verify_first, catalog, ideas.message_song, set(), deadline)
        # Avoid recommending the top message_song idea again as the after-song.
        taken = {(normalize(i.title), normalize(i.artist)) for i in ideas.message_song[:1]}
        second = pool.submit(_verify_first, catalog, ideas.after_song, taken, deadline)
        message_song, after_song = first.result(), second.result()
    if message_song and after_song and titles_match(message_song.title, after_song.title):
        after_song = None
    if not (message_song or after_song):
        return None
    return MusicPicks(
        message_song=message_song,
        after_song=after_song,
        note=MUSIC_NOTE_RO if language == "ro" else MUSIC_NOTE,
    )
