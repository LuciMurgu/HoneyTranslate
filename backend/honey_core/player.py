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


REGION = re.compile(r"^[A-Z]{2}$")


@dataclass(frozen=True)
class VideoMatch:
    video_id: str
    channel: str
    # Other recordings of the same song, best first. The app tries them in turn
    # when YouTube's player refuses one (some owners block playback inside apps,
    # which no API call reveals in advance).
    backups: tuple[str, ...] = ()


class VideoFinder(Protocol):
    def find(self, title: str, artist: str, region: str | None = None) -> VideoMatch | None:
        """An embeddable video of this exact song, playable in `region`, or None when unsure."""

    def refused(self, video_id: str) -> None:
        """The app's player refused this video (e.g. its owner blocks playback in apps)."""


def without(match: VideoMatch | None, refused: set[str]) -> VideoMatch | None:
    """The match minus videos players have refused; a backup moves up if needed."""
    if match is None:
        return None
    ids = [v for v in (match.video_id, *match.backups) if v not in refused]
    if not ids:
        return None
    channel = match.channel if ids[0] == match.video_id else ""
    return VideoMatch(ids[0], channel, tuple(ids[1:]))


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
        self._cache: OrderedDict[tuple[str, str, str], VideoMatch | None] = OrderedDict()
        self._cache_size = cache_size
        self._day = self._today()
        self._used = 0
        # Videos the app's player refused. Owners can block playback inside apps
        # in ways no API call shows, so the app tells us and we stop offering them.
        self._refused: OrderedDict[str, None] = OrderedDict()

    def refused(self, video_id: str) -> None:
        if not VIDEO_ID.match(video_id):
            return
        with self._lock:
            self._refused[video_id] = None
            self._refused.move_to_end(video_id)
            if len(self._refused) > 20_000:
                self._refused.popitem(last=False)

    @staticmethod
    def _today() -> int:
        return int(time.time() // 86_400)

    def find(self, title: str, artist: str, region: str | None = None) -> VideoMatch | None:
        region = region if region and REGION.match(region) else self._region
        key = (normalize(title), normalize(artist), region or "")
        with self._lock:
            if key in self._cache:
                self._cache.move_to_end(key)
                return without(self._cache[key], set(self._refused))
            if self._today() != self._day:
                self._day, self._used = self._today(), 0
            if self._used >= self._daily:
                raise QuotaExhausted
            self._used += 1
        match = self._search(title, artist, region)
        with self._lock:
            self._cache[key] = match
            if len(self._cache) > self._cache_size:
                self._cache.popitem(last=False)
            return without(match, set(self._refused))

    def _search(self, title: str, artist: str, region: str | None) -> VideoMatch | None:
        params = {
            "part": "snippet",
            "q": f"{artist} {title}",
            "type": "video",
            "videoEmbeddable": "true",  # playable inside other apps
            "videoSyndicated": "true",  # playable outside youtube.com
            "videoCategoryId": "10",  # Music
            "maxResults": "10",
            "fields": "items(id/videoId,snippet/title,snippet/channelTitle)",
            "key": self._key,
        }
        if region:
            params["regionCode"] = region  # only videos viewable in that country
        r = self._http.get("/search", params=params)
        if r.status_code == 403:
            # quotaExceeded or a bad key: stop searching for today.
            log.warning("YouTube search refused (403); pausing lookups for today")
            with self._lock:
                self._used = self._daily
            raise QuotaExhausted
        r.raise_for_status()
        ranked: list[tuple[int, int, VideoMatch]] = []
        for i, item in enumerate(r.json().get("items", [])):
            vid = item.get("id", {}).get("videoId")
            snip = item.get("snippet", {})
            if not vid or not VIDEO_ID.match(vid):
                continue
            s = _score(title, artist, _unescape(snip.get("title", "")), _unescape(snip.get("channelTitle", "")))
            if s is None:
                continue
            ranked.append((-s, i, VideoMatch(video_id=vid, channel=snip.get("channelTitle", ""))))
        ranked.sort(key=lambda t: (t[0], t[1]))
        matches = [m for _, _, m in ranked][:MAX_CANDIDATES]
        matches = self._playable(matches, region)
        if not matches:
            return None
        best = matches[0]
        return VideoMatch(best.video_id, best.channel, tuple(m.video_id for m in matches[1:]))

    def _playable(self, matches: list[VideoMatch], region: str | None) -> list[VideoMatch]:
        """Drops videos that can't play in the app: not embeddable, private, still
        processing, age-restricted (never plays embedded) or blocked in the
        listener's country. Costs 1 quota unit. If the check itself fails, the
        search order stands and the app's own fallback handles refusals."""
        if not matches:
            return matches
        try:
            r = self._http.get(
                "/videos",
                params={
                    "part": "status,contentDetails",
                    "id": ",".join(m.video_id for m in matches),
                    "fields": "items(id,status(embeddable,privacyStatus,uploadStatus),"
                    "contentDetails(regionRestriction,contentRating/ytRating))",
                    "key": self._key,
                },
            )
            r.raise_for_status()
            info = {it["id"]: it for it in r.json().get("items", []) if isinstance(it.get("id"), str)}
        except (httpx.HTTPError, ValueError):
            log.warning("YouTube video check failed; using search order", exc_info=True)
            return matches
        return [m for m in matches if _can_play(info.get(m.video_id), region)]


MAX_CANDIDATES = 5


def _can_play(item: dict | None, region: str | None) -> bool:
    if not item:
        return False  # deleted or hidden since the search
    status = item.get("status", {})
    details = item.get("contentDetails", {})
    if status.get("embeddable") is False:
        return False
    if status.get("privacyStatus", "public") != "public":
        return False
    if status.get("uploadStatus", "processed") != "processed":
        return False
    if details.get("contentRating", {}).get("ytRating") == "ytAgeRestricted":
        return False
    rr = details.get("regionRestriction") or {}
    if region:
        if "allowed" in rr and region not in rr["allowed"]:
            return False
        if region in rr.get("blocked", []):
            return False
    elif "allowed" in rr and len(rr["allowed"]) < 50:
        return False  # unknown listener country and the video plays in only a few
    return True


def _unescape(text: str) -> str:
    # The Data API returns HTML-escaped titles ("Don&#39;t Stop Me Now").
    return html.unescape(text)
