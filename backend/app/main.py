"""HTTP API the Android app calls.

Privacy: message text is processed in memory and never logged or stored.
"""

from __future__ import annotations

import os
import secrets
from functools import lru_cache

import anthropic
from fastapi import Depends, FastAPI, Header, HTTPException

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
