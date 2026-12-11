"""HTTP API the Android app calls.

Privacy: message text is processed in memory and never logged or stored.
"""

from __future__ import annotations

import json
import os
import secrets
import threading
import time
from functools import lru_cache
from pathlib import Path
from typing import Literal

import anthropic
from fastapi import Depends, FastAPI, Header, HTTPException
from pydantic import BaseModel, Field

from honey_core import Summarizer, SummaryRequest, SummaryResult
from honey_core.music import MusicBrainzCatalog
from honey_core.summarizer import SummarizerError

app = FastAPI(title="Honey Translate API", version="0.1.0")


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


@app.get("/health")
def health() -> dict[str, str]:
    return {"status": "ok"}


@app.post("/v1/summarize", response_model=SummaryResult, dependencies=[Depends(check_app_key)])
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


def reports_path() -> Path:
    return Path(os.environ.get("HONEY_REPORTS_PATH", "reports.jsonl"))


@app.post("/v1/report", status_code=204, dependencies=[Depends(check_app_key)])
def report(body: SummaryReport) -> None:
    line = json.dumps({"at": int(time.time()), **body.model_dump()}, ensure_ascii=False)
    with _report_lock, reports_path().open("a", encoding="utf-8") as f:
        f.write(line + "\n")
