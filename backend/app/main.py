"""HTTP API the Android app calls.

Privacy: message text is processed in memory and never logged or stored.
"""

from __future__ import annotations

import json
import logging
import os
import secrets
import threading
import time
from functools import lru_cache
from pathlib import Path
from typing import Literal

import anthropic
import httpx
from fastapi import Depends, FastAPI, Header, HTTPException, Request
from pydantic import BaseModel, Field

from honey_core import Summarizer, SummaryRequest, SummaryResult
from honey_core.auth import InstallTokens, InvalidToken
from honey_core.music import MusicBrainzCatalog
from honey_core.player import QuotaExhausted, VideoFinder, YouTubeFinder
from honey_core.ratelimit import SlidingWindowLimiter
from honey_core.summarizer import SummarizerError

app = FastAPI(title="Honey Translate API", version="0.2.0")
log = logging.getLogger("honey")


@lru_cache
def get_summarizer() -> Summarizer:
    # HONEY_MUSIC=off turns song picks off for the whole server.
    music_on = os.environ.get("HONEY_MUSIC", "on").lower() != "off"
    return Summarizer(music_catalog=MusicBrainzCatalog() if music_on else None)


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
        raise _too_many(wait, f"You've reached {limits.per_hour.limit} summaries this hour. Try again later.")
    if wait := limits.per_day.hit(install_id):
        raise _too_many(wait, f"You've reached {limits.per_day.limit} summaries today. Try again tomorrow.")
    return install_id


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
def health() -> dict[str, str]:
    return {"status": "ok"}


@app.post("/v1/summarize", response_model=SummaryResult, dependencies=[Depends(limit_summaries)])
def summarize(
    request: SummaryRequest, summarizer: Summarizer = Depends(get_summarizer)
) -> SummaryResult:
    try:
        return summarizer.summarize(request)
    except SummarizerError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    except anthropic.RateLimitError as exc:
        raise HTTPException(status_code=429, detail="Busy, try again shortly") from exc
    except anthropic.APIStatusError as exc:
        raise HTTPException(status_code=502, detail="AI service error") from exc
    except anthropic.APIConnectionError as exc:
        raise HTTPException(status_code=503, detail="AI service unreachable") from exc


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


class PlayResponse(BaseModel):
    provider: Literal["youtube"] = "youtube"
    video_id: str | None = Field(
        default=None, description="Embeddable YouTube video id, or null when none was found"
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
        match = finder.find(body.title, body.artist)
    except QuotaExhausted:
        return PlayResponse(reason="unavailable")
    except httpx.HTTPError:
        log.warning("video lookup failed", exc_info=True)
        return PlayResponse(reason="unavailable")
    if match is None:
        return PlayResponse(reason="not_found")
    return PlayResponse(video_id=match.video_id)
