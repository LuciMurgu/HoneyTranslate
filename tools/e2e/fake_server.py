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

if __name__ == "__main__":
    import uvicorn

    uvicorn.run(app, host="0.0.0.0", port=int(os.environ.get("PORT", "8000")), log_level="warning")
