"""Generates the short instrumental for "Hear this message as music".

The provider receives only the prompt built by song_recipe (fixed words: style,
key, tempo, mood journey). Never message text, names or the summary. Nothing is
stored here: the audio goes straight back to the phone.

Provider today: Stability AI's Stable Audio 2.5 (licensed training data,
$0.08 a track, outputs usable commercially under Stability's terms).
Swap it by writing another class with the same `generate` method.
"""

from __future__ import annotations

import base64
import logging
import os
from dataclasses import dataclass
from typing import Callable, Protocol

import httpx

from .song_recipe import MessageWave, Recipe, make_recipe

log = logging.getLogger(__name__)

STABLE_AUDIO_URL = "https://api.stability.ai/v2beta/audio/stable-audio-2/text-to-audio"
STABLE_AUDIO_MODEL = "stable-audio-2.5"

SONG_LABEL = (
    "AI-made instrumental. It was generated from the mood numbers of this summary, "
    "not from the messages. An interpretation, not advice."
)
SONG_LABEL_RO = (
    "Instrumental creat de AI din cifrele de stare ale acestui rezumat, nu din "
    "mesaje. O interpretare, nu un sfat."
)


class SongRefused(Exception):
    """The provider refused this prompt (moderation). Not charged."""


class SongUnavailable(Exception):
    """The provider is busy, down or misconfigured."""


@dataclass(frozen=True)
class GeneratedAudio:
    audio: bytes
    mime: str
    seed: int | None
    model: str


class SongProvider(Protocol):
    def generate(self, prompt: str, duration_s: int) -> GeneratedAudio: ...


class StableAudio:
    """Stability AI text-to-audio (multipart form, raw MP3 back)."""

    def __init__(
        self,
        api_key: str,
        model: str = STABLE_AUDIO_MODEL,
        url: str = STABLE_AUDIO_URL,
        client: httpx.Client | None = None,
        timeout_s: float = 90.0,
    ) -> None:
        self._key = api_key
        self.model = model
        self._url = url
        self._client = client or httpx.Client(timeout=timeout_s)

    def generate(self, prompt: str, duration_s: int) -> GeneratedAudio:
        form = {
            "prompt": prompt,
            "duration": str(duration_s),
            "model": self.model,
            "output_format": "mp3",
        }
        try:
            # files=... forces multipart/form-data, which this endpoint requires.
            r = self._client.post(
                self._url,
                headers={"authorization": f"Bearer {self._key}", "accept": "audio/*"},
                data=form,
                files={"none": ("", b"")},
            )
        except httpx.HTTPError as exc:
            raise SongUnavailable("music service unreachable") from exc
        if r.status_code == 200:
            seed = r.headers.get("seed")
            return GeneratedAudio(
                audio=r.content,
                mime=r.headers.get("content-type", "audio/mpeg").split(";")[0],
                seed=int(seed) if seed and seed.isdigit() else None,
                model=self.model,
            )
        if r.status_code in (403, 422):
            raise SongRefused(f"music service refused the prompt ({r.status_code})")
        log.warning("stable audio error %s: %s", r.status_code, r.text[:300])
        raise SongUnavailable(f"music service error {r.status_code}")


@dataclass(frozen=True)
class ComposedSong:
    audio_b64: str
    mime: str
    recipe: Recipe
    seed: int | None
    model: str


RecipeFn = Callable[..., Recipe]


class SongComposer:
    """Wave + choices -> recipe -> audio. `recipe` is the replaceable mapping."""

    def __init__(self, provider: SongProvider, recipe: RecipeFn = make_recipe, duration_s: int = 60) -> None:
        self.provider = provider
        self.recipe = recipe
        self.duration_s = duration_s

    def compose(self, wave: MessageWave, style: str, era: str | None = None) -> ComposedSong:
        recipe = self.recipe(wave, style, era=era, duration_s=self.duration_s)
        out = self.provider.generate(recipe.prompt(), recipe.duration_s)
        return ComposedSong(
            audio_b64=base64.b64encode(out.audio).decode("ascii"),
            mime=out.mime,
            recipe=recipe,
            seed=out.seed,
            model=out.model,
        )


def composer_from_env() -> SongComposer | None:
    """None when HONEY_STABILITY_API_KEY is unset: the app then hides the feature."""
    key = os.environ.get("HONEY_STABILITY_API_KEY", "").strip()
    if not key:
        return None
    model = os.environ.get("HONEY_SONG_MODEL", STABLE_AUDIO_MODEL).strip() or STABLE_AUDIO_MODEL
    try:
        seconds = int(os.environ.get("HONEY_SONG_SECONDS", "60"))
    except ValueError:
        seconds = 60
    return SongComposer(StableAudio(key, model=model), duration_s=max(10, min(190, seconds)))
