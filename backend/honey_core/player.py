"""Find a song's video so the app can play it inside its own screen.

The app plays songs with YouTube's embedded player (the IFrame Player API),
which is free, needs no account from the listener, and covers older music
well. The player itself needs a video id, and the only sanctioned way to get
one is the YouTube Data API. That call is made here, on the server, so the
API key never ships inside the app.

Only the song title and artist go to YouTube, never message text. Lookups
happen when the listener taps Play, not for every summary, and are cached,
because each search costs 100 of the 10,000 free daily quota units.
"""

from __future__ import annotations

import html
import logging
import re
import threading
import time
from collections import OrderedDict
from dataclasses import dataclass
from typing import Protocol

import httpx

from .music import normalize

log = logging.getLogger(__name__)

# The app puts the id into its player page, so accept only the real id shape.
VIDEO_ID = re.compile(r"^[A-Za-z0-9_-]{11}$")


@dataclass(frozen=True)
class VideoMatch:
    video_id: str
    channel: str


class VideoFinder(Protocol):
    def find(self, title: str, artist: str) -> VideoMatch | None:
        """An embeddable video of this exact song, or None when unsure."""


class QuotaExhausted(Exception):
    """The daily search budget is spent; the app falls back to external links."""


# Words that usually mean "not the original recording".
_AVOID = ("cover", "karaoke", "instrumental", "8d audio", "slowed", "sped up", "reverb", "nightcore", "tutorial", "lesson", "reaction")


def _score(title: str, artist: str, video_title: str, channel: str) -> int | None:
    """How well a search result fits the song. None = not this song."""
    want_title, want_artist = normalize(title), normalize(artist)
    got_title, got_channel = normalize(video_title), normalize(channel.removesuffix(" - Topic"))
    if not want_title or want_title not in got_title:
        return None
    vt = video_title.casefold()
    if any(word in vt for word in _AVOID) and not any(word in title.casefold() for word in _AVOID):
        return None
    artist_in_title = bool(want_artist) and want_artist in got_title
    artist_is_channel = bool(want_artist) and (want_artist in got_channel or got_channel in want_artist)
    if not (artist_in_title or artist_is_channel):
        return None
    score = 0
    if channel.endswith(" - Topic") and artist_is_channel:
        score += 3  # YouTube's auto-generated artist channel: the studio recording
    if channel.casefold().endswith("vevo") or artist_is_channel:
        score += 2  # the artist's own channel
    if "official" in vt:
        score += 1
    if "live" in vt.split() and "live" not in title.casefold().split():
        score -= 2
    return score


class YouTubeFinder:
    """Searches the YouTube Data API v3 for an embeddable recording of a song.

    Results (including misses) are cached in memory. `daily_searches` caps
    quota use: past it, lookups raise QuotaExhausted until the next UTC day.
    """

    def __init__(
        self,
        api_key: str,
        client: httpx.Client | None = None,
        daily_searches: int = 90,
        cache_size: int = 4096,
        region: str | None = None,
    ) -> None:
        self._key = api_key
        self._http = client or httpx.Client(base_url="https://www.googleapis.com/youtube/v3", timeout=5.0)
        self._daily = daily_searches
        self._region = region
        self._lock = threading.Lock()
        self._cache: OrderedDict[tuple[str, str], VideoMatch | None] = OrderedDict()
        self._cache_size = cache_size
        self._day = self._today()
        self._used = 0

    @staticmethod
    def _today() -> int:
        return int(time.time() // 86_400)

    def find(self, title: str, artist: str) -> VideoMatch | None:
        key = (normalize(title), normalize(artist))
        with self._lock:
            if key in self._cache:
                self._cache.move_to_end(key)
                return self._cache[key]
            if self._today() != self._day:
                self._day, self._used = self._today(), 0
            if self._used >= self._daily:
                raise QuotaExhausted
            self._used += 1
        match = self._search(title, artist)
        with self._lock:
            self._cache[key] = match
            if len(self._cache) > self._cache_size:
                self._cache.popitem(last=False)
        return match

    def _search(self, title: str, artist: str) -> VideoMatch | None:
        params = {
            "part": "snippet",
            "q": f"{artist} {title}",
            "type": "video",
            "videoEmbeddable": "true",  # playable inside other apps
            "videoSyndicated": "true",  # playable outside youtube.com
            "videoCategoryId": "10",  # Music
            "maxResults": "8",
            "fields": "items(id/videoId,snippet/title,snippet/channelTitle)",
            "key": self._key,
        }
        if self._region:
            params["regionCode"] = self._region
        r = self._http.get("/search", params=params)
        if r.status_code == 403:
            # quotaExceeded or a bad key: stop searching for today.
            log.warning("YouTube search refused (403); pausing lookups for today")
            with self._lock:
                self._used = self._daily
            raise QuotaExhausted
        r.raise_for_status()
        best: tuple[int, VideoMatch] | None = None
        for item in r.json().get("items", []):
            vid = item.get("id", {}).get("videoId")
            snip = item.get("snippet", {})
            if not vid or not VIDEO_ID.match(vid):
                continue
            s = _score(title, artist, _unescape(snip.get("title", "")), _unescape(snip.get("channelTitle", "")))
            if s is None:
                continue
            if best is None or s > best[0]:
                best = (s, VideoMatch(video_id=vid, channel=snip.get("channelTitle", "")))
        return best[1] if best else None


def _unescape(text: str) -> str:
    # The Data API returns HTML-escaped titles ("Don&#39;t Stop Me Now").
    return html.unescape(text)
