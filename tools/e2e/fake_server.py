"""The real Honey Translate API with offline stand-ins for Claude, MusicBrainz and the
music provider, for the emulator end-to-end test (tools/e2e/run_e2e.py).

Everything above the AI calls is the real server: app key check, install tokens, rate
limits, request validation, screenshot handling, song recipes. Only the paid outside
services are replaced, so the test is free and deterministic. Never used in production.

Run from backend/:  python ../tools/e2e/fake_server.py  (listens on 0.0.0.0:8000)
"""

from __future__ import annotations

import io
import math
import os
import struct
import sys
import wave
from pathlib import Path
from types import SimpleNamespace

BACKEND = Path(__file__).resolve().parents[2] / "backend"
sys.path.insert(0, str(BACKEND))
sys.path.insert(0, str(BACKEND / "tests"))

# Fixed test values (the CI job may export empty HONEY_* variables when secrets are unset).
os.environ["HONEY_APP_KEY"] = "e2e-test-key"
os.environ["HONEY_TOKEN_SECRET"] = "e2e-token-secret-for-the-emulator-test-only-0123456789"
os.environ["HONEY_REPORTS_PATH"] = "-"

from fakes import FakeCatalog, make_output  # noqa: E402

from app import main  # noqa: E402
from honey_core import Summarizer  # noqa: E402
from honey_core.lyrics import LyricSection, LyricsOutput, LyricsWriter  # noqa: E402
from honey_core.schema import EmotionalState, ModelOutput  # noqa: E402
from honey_core.screenshots import TranscribedMessage, Transcript  # noqa: E402
from honey_core.song_maker import GeneratedAudio, SongComposer  # noqa: E402

RO_WORDS = (" nu ", " și ", " că ", " mă ", " te ", " ești ", " am ", " azi ")
CALLS: dict[str, int] = {}
# Test-only switch for the deep run: "ok", "error" (AI unreachable -> 503) or "slow" (25 s).
MODE = {"mode": "ok"}
# Phrases in the made-up test messages that ask the stand-in for a special answer.
SAFETY_TRIGGER = "don't see the point of anything anymore"
ADVICE_TRIGGER = "tell me what to do"


def _count(kind: str) -> None:
    CALLS[kind] = CALLS.get(kind, 0) + 1
    print(f"[fake] {kind} call #{CALLS[kind]}", flush=True)  # never the content


def _text_of(kwargs) -> str:
    parts = []
    for m in kwargs.get("messages", []):
        c = m.get("content")
        if isinstance(c, str):
            parts.append(c)
        else:
            parts.extend(b.get("text", "") for b in c if isinstance(b, dict))
    return " ".join(parts)


def _summary_output(text: str) -> ModelOutput:
    low = f" {text.lower()} "
    if SAFETY_TRIGGER in low:
        # The real server must add its safety note and drop the music.
        return make_output(
            summary="They write that they feel hopeless and don't see the point of anything.",
            intensity=9,
            mentions_safety_concern=True,
        )
    if ADVICE_TRIGGER in low:
        # Advice the model should never give: the real server's guardrail must strip it.
        return make_output(
            summary="She feels ignored after plans were cancelled. You should call her tonight and apologize.",
            key_points=["Plans were cancelled twice", "You need to apologize first"],
        )
    if "whose message: the reader's own" in low:
        # The reader's own message: described to them as "you", never with suggestions.
        return make_output(
            summary="Your message says you waited all evening and felt left out when plans changed.",
            key_points=["You waited all evening", "You want plans to be kept"],
            intensity=5,
        )
    if sum(w in low for w in RO_WORDS) >= 2:
        return make_output(
            summary="Se simte ignorată pentru că planurile au fost anulate de două ori săptămâna asta.",
            key_points=["Planurile au fost anulate de două ori", "Vrea mai multă siguranță"],
            intensity=6,
            intensity_reason="Multe semne de exclamare și propoziții scurte.",
            emotional_state=EmotionalState(
                primary="rănită", secondary=["frustrată"],
                description="Pare rănită și frustrată și s-ar putea simți neimportantă.",
            ),
            language="ro",
        )
    return make_output()


class FakeClaude:
    """Answers whichever structured output the server asks for."""

    def __init__(self) -> None:
        self.beta = SimpleNamespace(messages=SimpleNamespace(parse=self._parse))

    def _parse(self, **kwargs):
        if MODE["mode"] == "error":
            import anthropic
            import httpx

            _count("error")
            raise anthropic.APIConnectionError(request=httpx.Request("POST", "https://api.anthropic.com/v1/messages"))
        if MODE["mode"] == "slow":
            import time

            time.sleep(25)
        fmt = kwargs.get("output_format")
        if fmt is Transcript:
            _count("transcribe")
            out = Transcript(
                chat_name="Alex", is_group=False, readable=True,
                messages=[
                    TranscribedMessage(sender="them", text="I waited for an hour and you didn't even text me."),
                    TranscribedMessage(sender="me", text="I'm so sorry, my phone died."),
                    TranscribedMessage(sender="them", text="It's always something. I feel like I'm the only one trying here."),
                ],
            )
        elif fmt is LyricsOutput:
            _count("lyrics")
            out = LyricsOutput(language="en", sections=[
                LyricSection(part="verse", lines=["I waited by the door", "the evening wore thin"]),
                LyricSection(part="chorus", lines=["I want to matter", "I want to be seen"]),
            ])
        else:
            _count("summarize")
            out = _summary_output(_text_of(kwargs))
        return SimpleNamespace(stop_reason="end_turn", parsed_output=out, model="fake-claude")


def _tone_wav(seconds: int = 30) -> bytes:
    rate = 8000
    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(rate)
        frames = bytearray()
        for i in range(rate * seconds):
            t = i / rate
            env = min(1.0, t * 4, (seconds - t) * 4)
            v = 0.25 * env * (math.sin(2 * math.pi * 220 * t) + 0.5 * math.sin(2 * math.pi * 330 * t))
            frames += struct.pack("<h", int(v * 32767 / 1.5))
        w.writeframes(bytes(frames))
    return buf.getvalue()


class FakeMusic:
    def __init__(self, model: str) -> None:
        self.model = model

    def generate(self, prompt: str, duration_s: int) -> GeneratedAudio:
        _count(f"song:{self.model}")
        return GeneratedAudio(audio=_tone_wav(), mime="audio/wav", seed=42, model=self.model)


claude = FakeClaude()
summarizer = Summarizer(client=claude, music_catalog=FakeCatalog())
composer = SongComposer(FakeMusic("fake-instrumental"), duration_s=30, singer=FakeMusic("fake-sung"))
main.app.dependency_overrides[main.get_summarizer] = lambda: summarizer
main.app.dependency_overrides[main.get_composer] = lambda: composer
main.app.dependency_overrides[main.get_lyrics_writer] = lambda: LyricsWriter(client=claude)
main.app.dependency_overrides[main.get_video_finder] = lambda: None
app = main.app


@app.post("/__e2e/mode/{mode}")
def set_mode(mode: str) -> dict[str, str]:
    """Test-only: make the stand-in AI fail or slow down. Exists only in this fake server."""
    if mode in ("ok", "error", "slow"):
        MODE["mode"] = mode
    return MODE

if __name__ == "__main__":
    import uvicorn

    uvicorn.run(app, host="0.0.0.0", port=int(os.environ.get("PORT", "8000")), log_level="warning")
