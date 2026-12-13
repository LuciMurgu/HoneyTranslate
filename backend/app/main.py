"""HTTP API the Android app calls.

Privacy: message text is processed in memory and never logged or stored.
"""

from __future__ import annotations

import json
import logging
import os
import re
import secrets
import threading
import time
from functools import lru_cache
from pathlib import Path
from typing import Literal

import anthropic
import httpx
from fastapi import Depends, FastAPI, Header, HTTPException, Request, Response
from pydantic import BaseModel, Field, field_validator

from honey_core import Summarizer, SummaryRequest, SummaryResult
from honey_core.auth import InstallTokens, InvalidToken
from honey_core.music import ChainCatalog, DeezerCatalog, MusicBrainzCatalog
from honey_core.player import QuotaExhausted, VideoFinder, YouTubeFinder
from honey_core.ratelimit import SlidingWindowLimiter
from honey_core.schema import MAX_TOTAL_CHARS, AfterGoal, Era, ReaderState, Taste, Vibe
from honey_core.screenshots import MAX_IMAGES, ScreenshotError, ScreenshotImage, transcribe
from honey_core.lyrics import MANNERS, LyricsError, LyricsWriter
from honey_core.song_maker import (
    SONG_LABEL,
    SONG_LABEL_RO,
    SUNG_LABEL,
    SUNG_LABEL_RO,
    SongComposer,
    SongRefused,
    SongUnavailable,
    composer_from_env,
)
from honey_core.song_recipe import PACES, STYLES, VIBES, VOICES, Pace, Style, Voice, message_wave
from honey_core.summarizer import SummarizerError

app = FastAPI(title="Honey Translate API", version="0.2.0")
log = logging.getLogger("honey")


@lru_cache
def get_summarizer() -> Summarizer | None:
    # HONEY_MUSIC=off turns song picks off for the whole server.
    music_on = os.environ.get("HONEY_MUSIC", "on").lower() != "off"
    if not (os.environ.get("ANTHROPIC_API_KEY") or os.environ.get("ANTHROPIC_AUTH_TOKEN")):
        return None  # answered as "not configured" instead of a bare 500
    # Deezer first (generous limits), MusicBrainz when Deezer is down.
    return Summarizer(music_catalog=ChainCatalog(DeezerCatalog(), MusicBrainzCatalog()) if music_on else None)


def check_app_key(x_honey_key: str | None = Header(default=None)) -> None:
    """Fail closed: without HONEY_APP_KEY the API refuses requests, unless local
    development is switched on explicitly with HONEY_DEV_NO_KEY=1. Otherwise a
    deployed server with a forgotten env var is a free, open Claude proxy."""
    expected = os.environ.get("HONEY_APP_KEY")
    if not expected:
        if os.environ.get("HONEY_DEV_NO_KEY") == "1":
            return
        raise HTTPException(status_code=503, detail="Server is not configured (HONEY_APP_KEY)")
    if not x_honey_key or not secrets.compare_digest(x_honey_key, expected):
        raise HTTPException(status_code=401, detail="Missing or wrong X-Honey-Key")


def _dev_mode() -> bool:
    return os.environ.get("HONEY_DEV_NO_KEY") == "1"


def _env_int(name: str, default: int) -> int:
    try:
        return int(os.environ.get(name, default))
    except ValueError:
        return default


@lru_cache
def get_tokens() -> InstallTokens | None:
    secret = os.environ.get("HONEY_TOKEN_SECRET")
    return InstallTokens(secret) if secret else None


class Limits:
    """Rate limits, configurable with environment variables."""

    def __init__(self) -> None:
        self.per_hour = SlidingWindowLimiter(_env_int("HONEY_LIMIT_PER_HOUR", 20), 3600)
        self.per_day = SlidingWindowLimiter(_env_int("HONEY_LIMIT_PER_DAY", 60), 86_400)
        # Cost ceiling for the whole server, across all installs.
        self.global_day = SlidingWindowLimiter(_env_int("HONEY_GLOBAL_DAILY_LIMIT", 2000), 86_400)
        self.register_per_ip = SlidingWindowLimiter(_env_int("HONEY_REGISTER_PER_IP_HOUR", 10), 3600)
        self.reports_per_day = SlidingWindowLimiter(_env_int("HONEY_REPORTS_PER_DAY", 20), 86_400)
        self.plays_per_day = SlidingWindowLimiter(_env_int("HONEY_PLAYS_PER_DAY", 40), 86_400)
        # Generated songs cost money per track ($0.08 with Stable Audio 2.5), so they
        # get their own small caps: per install, and for the whole server.
        self.songs_per_day = SlidingWindowLimiter(_env_int("HONEY_SONGS_PER_DAY", 3), 86_400)
        self.songs_global_day = SlidingWindowLimiter(_env_int("HONEY_SONGS_GLOBAL_DAILY", 30), 86_400)


@lru_cache
def get_limits() -> Limits:
    return Limits()


def _too_many(wait: float, message: str) -> HTTPException:
    return HTTPException(status_code=429, detail=message, headers={"Retry-After": str(int(wait) + 1)})


def client_ip(request: Request) -> str:
    # Cloud Run and most proxies put the real client first in X-Forwarded-For.
    if os.environ.get("HONEY_TRUST_PROXY") == "1":
        forwarded = request.headers.get("x-forwarded-for", "")
        if forwarded:
            return forwarded.split(",")[0].strip()
    return request.client.host if request.client else "unknown"


def require_install(
    authorization: str | None = Header(default=None),
    _key: None = Depends(check_app_key),
) -> str:
    """Identifies the app install from its Bearer token (see /v1/register)."""
    tokens = get_tokens()
    if _dev_mode() and (tokens is None or not authorization):
        return "dev"  # local development only
    if tokens is None:
        raise HTTPException(status_code=503, detail="Server is not configured (HONEY_TOKEN_SECRET)")
    unauthorized = HTTPException(
        status_code=401,
        detail="Missing or invalid install token",
        headers={"WWW-Authenticate": 'Bearer error="invalid_token"'},
    )
    if not authorization or not authorization.startswith("Bearer "):
        raise unauthorized
    try:
        install_id = tokens.verify(authorization.removeprefix("Bearer ").strip())
    except InvalidToken:
        raise unauthorized from None
    blocked = {b.strip() for b in os.environ.get("HONEY_BLOCKED_INSTALLS", "").split(",") if b.strip()}
    if install_id in blocked:
        raise HTTPException(status_code=403, detail="This install has been blocked")
    return install_id


def limit_summaries(install_id: str = Depends(require_install)) -> str:
    limits = get_limits()
    if wait := limits.global_day.hit("*"):
        raise _too_many(wait, "Honey Translate is very busy today. Please try again later.")
    if wait := limits.per_hour.hit(install_id):
        limits.global_day.refund("*")
        raise _too_many(wait, f"You've reached {limits.per_hour.limit} summaries this hour. Try again later.")
    if wait := limits.per_day.hit(install_id):
        limits.global_day.refund("*")
        limits.per_hour.refund(install_id)
        raise _too_many(wait, f"You've reached {limits.per_day.limit} summaries today. Try again tomorrow.")
    return install_id


def _refund_summary(install_id: str) -> None:
    """A summary that failed cost the person nothing, so it doesn't count against them."""
    limits = get_limits()
    limits.global_day.refund("*")
    limits.per_hour.refund(install_id)
    limits.per_day.refund(install_id)


class RegisterResponse(BaseModel):
    token: str


@app.post("/v1/register", response_model=RegisterResponse, dependencies=[Depends(check_app_key)])
def register(request: Request) -> RegisterResponse:
    """Gives a new app install its anonymous token. Nothing about the install is stored."""
    tokens = get_tokens()
    if tokens is None:
        if _dev_mode():
            return RegisterResponse(token="dev")
        raise HTTPException(status_code=503, detail="Server is not configured (HONEY_TOKEN_SECRET)")
    if wait := get_limits().register_per_ip.hit(client_ip(request)):
        raise _too_many(wait, "Too many new installs from this network. Try again later.")
    _, token = tokens.issue()
    return RegisterResponse(token=token)


@app.get("/health")
def health() -> dict[str, object]:
    out: dict[str, object] = {"status": "ok"}
    s = get_summarizer()
    stats = getattr(getattr(s, "music_catalog", None), "stats", None)
    if stats is not None:
        out["music_catalogs"] = stats  # counts since start, no song titles
    return out


@app.post("/v1/summarize", response_model=SummaryResult)
def summarize(
    request: SummaryRequest,
    install_id: str = Depends(limit_summaries),
    summarizer: Summarizer | None = Depends(get_summarizer),
) -> SummaryResult:
    if summarizer is None:
        _refund_summary(install_id)
        raise HTTPException(status_code=503, detail="Server is not configured (ANTHROPIC_API_KEY)")
    try:
        return summarizer.summarize(request)
    except Exception as exc:
        # A failed summary cost the person nothing, so it doesn't count against them.
        _refund_summary(install_id)
        if isinstance(exc, SummarizerError):
            raise HTTPException(status_code=422, detail=str(exc)) from exc
        if isinstance(exc, anthropic.RateLimitError):
            raise HTTPException(status_code=429, detail="Busy, try again shortly") from exc
        if isinstance(exc, anthropic.APIStatusError):
            raise HTTPException(status_code=502, detail="AI service error") from exc
        if isinstance(exc, anthropic.APIConnectionError):
            raise HTTPException(status_code=503, detail="AI service unreachable") from exc
        raise


class ScreenshotRequest(BaseModel):
    """Screenshots of one chat, from any messenger. Used in memory for this request only."""

    images: list[ScreenshotImage] = Field(min_length=1, max_length=MAX_IMAGES)
    output_language: str | None = Field(default=None, pattern=r"^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8})?$")
    include_music: bool = True
    taste: Taste | None = None
    song_words: bool = False


class ScreenshotSummary(BaseModel):
    """The summary, and who and how many messages it was read from. Never the text."""

    sender_name: str | None
    message_count: int
    result: SummaryResult


@app.post("/v1/summarize/screenshots", response_model=ScreenshotSummary)
def summarize_screenshots(
    request: ScreenshotRequest,
    install_id: str = Depends(limit_summaries),
    summarizer: Summarizer | None = Depends(get_summarizer),
) -> ScreenshotSummary:
    if summarizer is None:
        _refund_summary(install_id)
        raise HTTPException(status_code=503, detail="Server is not configured (ANTHROPIC_API_KEY)")
    try:
        name, messages = transcribe(summarizer.client, summarizer.model, request.images)
        # Keep the newest messages within the usual size cap.
        while len(messages) > 1 and sum(len(m.text) for m in messages) > MAX_TOTAL_CHARS:
            messages = messages[1:]
        summary_request = SummaryRequest(
            messages=messages,
            sender_name=name,
            output_language=request.output_language,
            include_music=request.include_music,
            taste=request.taste,
            song_words=request.song_words,
        )
        result = summarizer.summarize(summary_request)
        return ScreenshotSummary(sender_name=name, message_count=len(messages), result=result)
    except Exception as exc:
        _refund_summary(install_id)
        if isinstance(exc, (ScreenshotError, SummarizerError)):
            raise HTTPException(status_code=422, detail=str(exc)) from exc
        if isinstance(exc, ValueError):  # e.g. what was read didn't make a valid conversation
            raise HTTPException(status_code=422, detail="These screenshots couldn't be read as a chat.") from exc
        if isinstance(exc, anthropic.RateLimitError):
            raise HTTPException(status_code=429, detail="Busy, try again shortly") from exc
        if isinstance(exc, anthropic.APIStatusError):
            raise HTTPException(status_code=502, detail="AI service error") from exc
        if isinstance(exc, anthropic.APIConnectionError):
            raise HTTPException(status_code=503, detail="AI service unreachable") from exc
        raise


class SummaryReport(BaseModel):
    """A user's report that an AI summary was wrong or harmful (Google Play AI
    content policy). Carries the summary the user saw, never the original messages."""

    reason: Literal["inaccurate", "advice", "harmful", "other"]
    note: str = Field(default="", max_length=500)
    summary: str = Field(max_length=4000)
    intensity: int = Field(ge=0, le=10)
    emotion: str = Field(default="", max_length=60)
    model: str = Field(default="", max_length=80)


_report_lock = threading.Lock()


def reports_path() -> str:
    # "-" writes reports to the server log instead (use this on Cloud Run, whose disk
    # is temporary; reports then show up in Cloud Logging).
    return os.environ.get("HONEY_REPORTS_PATH", "reports.jsonl")


@app.post("/v1/report", status_code=204)
def report(body: SummaryReport, install_id: str = Depends(require_install)) -> None:
    if wait := get_limits().reports_per_day.hit(install_id):
        raise _too_many(wait, "Thanks, we already have your reports for today.")
    # Anonymous on purpose: no install ID, no messages, only the summary that was shown.
    line = json.dumps({"at": int(time.time()), **body.model_dump()}, ensure_ascii=False)
    path = reports_path()
    if path == "-":
        log.warning("summary_report %s", line)
        return
    with _report_lock, Path(path).open("a", encoding="utf-8") as f:
        f.write(line + "\n")


# --- in-app playback --------------------------------------------------------


@lru_cache
def get_video_finder() -> VideoFinder | None:
    """None when HONEY_YOUTUBE_API_KEY is unset: the app then shows only the
    Spotify / YouTube buttons."""
    key = os.environ.get("HONEY_YOUTUBE_API_KEY", "").strip()
    if not key:
        return None
    return YouTubeFinder(
        key,
        daily_searches=_env_int("HONEY_YOUTUBE_DAILY_SEARCHES", 90),
        region=os.environ.get("HONEY_YOUTUBE_REGION") or None,
    )


class PlayRequest(BaseModel):
    """Which song to play. Song title and artist only, never message text."""

    title: str = Field(min_length=1, max_length=200)
    artist: str = Field(min_length=1, max_length=200)
    region: str | None = Field(
        default=None,
        pattern=r"^[A-Z]{2}$",
        description="The phone's country (ISO 3166-1 alpha-2), so the video plays there",
    )


class PlayResponse(BaseModel):
    provider: Literal["youtube"] = "youtube"
    video_id: str | None = Field(
        default=None, description="Embeddable YouTube video id, or null when none was found"
    )
    backup_ids: list[str] = Field(
        default_factory=list, description="Other videos of the same song to try if the player refuses video_id"
    )
    reason: Literal["found", "not_found", "unavailable"] = "found"


@app.post("/v1/play", response_model=PlayResponse)
def play(
    body: PlayRequest,
    install_id: str = Depends(require_install),
    finder: VideoFinder | None = Depends(get_video_finder),
) -> PlayResponse:
    """Finds a video of the song for the app's embedded player."""
    if finder is None:
        return PlayResponse(reason="unavailable")
    if wait := get_limits().plays_per_day.hit(install_id):
        raise _too_many(wait, "That's a lot of songs today. Open them in Spotify or YouTube instead.")
    try:
        match = finder.find(body.title, body.artist, region=body.region)
    except QuotaExhausted:
        return PlayResponse(reason="unavailable")
    except httpx.HTTPError:
        log.warning("video lookup failed", exc_info=True)
        return PlayResponse(reason="unavailable")
    if match is None:
        return PlayResponse(reason="not_found")
    return PlayResponse(video_id=match.video_id, backup_ids=list(match.backups))


class PlayRefused(BaseModel):
    """Videos the app's YouTube player refused. Video ids only."""

    video_ids: list[str] = Field(min_length=1, max_length=6)
    error: int | None = Field(default=None, ge=0, le=999, description="The player's error code, for the log")


@app.post("/v1/play/refused", status_code=204)
def play_refused(
    body: PlayRefused,
    install_id: str = Depends(require_install),
    finder: VideoFinder | None = Depends(get_video_finder),
) -> Response:
    """Stops offering videos that won't play inside the app, for every listener."""
    if finder is not None:
        if wait := get_limits().plays_per_day.hit(install_id):
            raise _too_many(wait, "That's a lot of songs today.")
        for vid in body.video_ids:
            finder.refused(vid)
        log.info("player refused %d video(s), error %s", len(body.video_ids), body.error)
    return Response(status_code=204)


# --- a song made from the message ------------------------------------------


@lru_cache
def get_composer() -> SongComposer | None:
    """None when no music key is set: the app then hides the feature."""
    return composer_from_env()


@lru_cache
def get_lyrics_writer() -> LyricsWriter:
    return LyricsWriter()


# Emotion words are only looked up in a fixed table (song_recipe.EMOTION_POINTS);
# they never reach the music provider. Letters, spaces and hyphens only.
_EMOTION = r"^(?=.{1,40}$)[^\W\d_]+(?:[ -][^\W\d_]+){0,3}$"


class SongPoint(BaseModel):
    valence: float = Field(ge=-1, le=1)
    arousal: float = Field(ge=-1, le=1)


class SongStory(BaseModel):
    """For a song with words only: the AI summary the phone already has. Never the messages.

    Goes to Claude to write the lyrics; the music provider only gets the finished lyrics.
    Names are used only to remove them from the lyrics and are sent to no one.
    """

    summary: str = Field(min_length=1, max_length=2000)
    key_points: list[str] = Field(default_factory=list, max_length=8)
    phrases: list[str] = Field(
        default_factory=list,
        max_length=2,
        description="Only with the reader's 'Use words from the message' opt-in: up to 2 phrases",
    )
    voice: str = Field(default="", max_length=120, description="How the sender writes (a description, not a quote)")
    names: list[str] = Field(default_factory=list, max_length=4, description="Sender and reader names, to keep out")

    @field_validator("key_points", "phrases", "names")
    @classmethod
    def _short(cls, items: list[str]) -> list[str]:
        return [" ".join(x.split())[:200] for x in items if x and x.strip()]


class SongRequest(BaseModel):
    """What the phone sends to make a song. Numbers and choices; with words, also the AI summary."""

    intensity: int = Field(ge=0, le=10)
    emotions: list[str] = Field(default_factory=list, max_length=4, description="The summary's emotion words")
    vibe: Vibe | None = Field(default=None, description="Reader's choice; null = from the message")
    style: Style = Field(default="piano", description='"any" = a style that fits the message\'s mood')
    pace: Pace | None = Field(default=None, description="slow / medium / fast; null = from the message")
    voice: Voice | None = Field(default=None, description="Singer for a song with words; null = any")
    era: Era | None = None
    after_goal: AfterGoal | None = None
    reader_state: ReaderState | None = Field(
        default=None, description="How the listener usually feels after messages this intense (check-in)"
    )
    song_point: SongPoint | None = Field(
        default=None, description="Valence/arousal of the 'song in this message' pick, if any"
    )
    message_point: SongPoint | None = Field(
        default=None, description="The summary's own valence/arousal for the message; leads when present"
    )
    language: str | None = Field(default=None, pattern=r"^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8})?$")
    words: bool = Field(default=False, description="Sing lyrics that retell the message (needs story)")
    story: SongStory | None = None

    @field_validator("emotions")
    @classmethod
    def _clean(cls, words: list[str]) -> list[str]:
        out = []
        for w in words:
            w = " ".join(w.split())
            if re.match(_EMOTION, w):
                out.append(w)
        return out


class SongOptions(BaseModel):
    available: bool
    instrumental_available: bool = False
    lyrics_available: bool = False
    # Downloads ("Keep this song", sold through Google Play in the app). Instrumentals
    # (Stability assigns output rights to us) are on by default; songs with words
    # (Lyria) stay off until Google's terms for reselling Gemini API output are confirmed.
    sell_instrumental: bool = False
    sell_sung: bool = False
    vibes: list[str] = list(VIBES)
    styles: list[str] = list(STYLES)
    paces: list[str] = list(PACES)
    voices: list[str] = list(VOICES)
    # Version of the Romanian singer descriptions (song_recipe.STYLE_VOCAL); checks read it.
    lautar_voice: int = 4
    label: str = SONG_LABEL


class SongResponse(BaseModel):
    audio_b64: str = Field(description="Base64 audio, played and kept on the phone only")
    mime: str
    duration_s: int
    label: str = Field(description="Fixed AI-generated label to show with the player")
    describe: str = Field(description="Short line like 'Ache to balance · piano · 68 BPM'")
    vibe: str
    landing_vibe: str
    style: str
    voice: str | None = None
    bpm: int
    key: str
    model: str
    seed: int | None = None
    words: bool = False
    lyrics: str | None = Field(default=None, description="The sung words, shown with the AI label")
    personal_use: bool = Field(
        default=False, description="Made with words from the message (reader's opt-in): personal use only"
    )


@app.post("/v1/song/options", response_model=SongOptions)
def song_options(
    _install: str = Depends(require_install),
    composer: SongComposer | None = Depends(get_composer),
) -> SongOptions:
    """Whether the server can make songs (the app hides the button when not)."""
    if composer is None:
        return SongOptions(available=False)
    return SongOptions(
        available=True,
        instrumental_available=composer.provider is not None,
        lyrics_available=composer.singer is not None,
        sell_instrumental=composer.provider is not None and os.environ.get("HONEY_SELL_INSTRUMENTAL", "1") == "1",
        sell_sung=composer.singer is not None and os.environ.get("HONEY_SELL_SUNG", "0") == "1",
    )


@app.post("/v1/song", response_model=SongResponse)
def make_song(
    body: SongRequest,
    install_id: str = Depends(require_install),
    composer: SongComposer | None = Depends(get_composer),
    writer: LyricsWriter = Depends(get_lyrics_writer),
) -> SongResponse:
    """Makes a short song from the summary's emotional wave, optionally with words.

    Tap-to-create only (each track costs money). The audio is returned and not
    kept: the server stores nothing. The music provider gets fixed music words,
    plus, for a song with words, only the finished lyrics.
    """
    if composer is None:
        raise HTTPException(status_code=404, detail="Songs aren't available on this server.")
    sung = body.words and body.story is not None and composer.singer is not None
    if not sung and composer.provider is None:
        raise HTTPException(status_code=404, detail="Songs aren't available on this server.")
    limits = get_limits()
    if wait := limits.songs_global_day.hit("*"):
        raise _too_many(wait, "Lots of songs were made today. Try again tomorrow.")
    if wait := limits.songs_per_day.hit(install_id):
        limits.songs_global_day.refund("*")
        raise _too_many(wait, f"You've made {limits.songs_per_day.limit} songs today. More tomorrow.")
    wave = message_wave(
        body.intensity,
        body.emotions,
        vibe=body.vibe,
        after_goal=body.after_goal,
        reader_state=body.reader_state,
        song_point=(body.song_point.valence, body.song_point.arousal) if body.song_point else None,
        message_point=(body.message_point.valence, body.message_point.arousal) if body.message_point else None,
    )
    lang = (body.language or "en").lower()
    ro = lang.startswith("ro")
    try:
        if sung:
            recipe = composer.recipe_for(wave, body.style, era=body.era, pace=body.pace, voice=body.voice)
            story = body.story
            lyrics = writer.write(
                summary=story.summary,
                key_points=story.key_points,
                phrases=story.phrases,
                feelings=body.emotions,
                language=lang,
                mood=recipe.describe(),
                names=story.names,
                voice=story.voice,
                landing=body.after_goal,
                manner=MANNERS.get(recipe.style, ""),
            )
            song = composer.compose_sung(recipe, lyrics)
        else:
            song = composer.compose(wave, body.style, era=body.era, pace=body.pace)
    except (SongRefused, SongUnavailable, LyricsError) as exc:
        # Failed tracks aren't charged by the provider, so they don't count either.
        limits.songs_global_day.refund("*")
        limits.songs_per_day.refund(install_id)
        log.warning("song generation failed: %s", exc)
        raise HTTPException(status_code=502, detail="Couldn't make the song right now. Try again later.") from exc
    r = song.recipe
    label = (SUNG_LABEL_RO if ro else SUNG_LABEL) if song.lyrics else (SONG_LABEL_RO if ro else SONG_LABEL)
    personal = bool(song.lyrics and body.story and body.story.phrases)
    if personal:
        label += (
            " Conține cuvinte din mesaj: doar pentru uz personal."
            if ro
            else " It uses words from the message: for personal use only."
        )
    return SongResponse(
        audio_b64=song.audio_b64,
        mime=song.mime,
        duration_s=r.duration_s,
        label=label,
        describe=r.describe(),
        vibe=r.vibe,
        landing_vibe=r.landing_vibe,
        style=r.style,
        voice=r.voice if song.lyrics else None,
        bpm=r.bpm,
        key=r.key,
        model=song.model,
        seed=song.seed,
        words=song.lyrics is not None,
        lyrics=song.lyrics.plain() if song.lyrics else None,
        personal_use=personal,
    )
