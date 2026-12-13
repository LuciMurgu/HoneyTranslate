"""Generates the song for "Hear this message as music".

The provider receives only the prompt built by song_recipe (fixed words: style,
key, tempo, mood journey). Never message text, names or the summary. Nothing is
stored here: the audio goes straight back to the phone.

Providers today:
- instrumental: Stability AI's Stable Audio 2.5 (licensed training data,
  $0.08 a track, outputs usable commercially under Stability's terms);
- with words: Google's Lyria 3.5 through the Gemini API ($0.08 a song, paid
  tier only, so Google doesn't use the requests to improve its products). It
  receives the fixed-word music description plus the finished lyrics from
  lyrics.py, never the messages.
Swap either by writing another class with the same `generate` method.
"""

from __future__ import annotations

import base64
import binascii
import logging
import os
from dataclasses import dataclass, replace
from typing import Callable, Protocol

import httpx

from .lyrics import Lyrics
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
SUNG_LABEL = (
    "AI-made song. The words are an AI retelling of the summary and may be wrong. "
    "An interpretation, not advice."
)
SUNG_LABEL_RO = (
    "Cântec creat de AI. Versurile repovestesc rezumatul și pot fi greșite. "
    "O interpretare, nu un sfat."
)

LYRIA_URL = "https://generativelanguage.googleapis.com/v1beta/interactions"
LYRIA_MODEL = "lyria-3.5"
LYRIA_API_REVISION = "2026-05-20"

LANGUAGE_NAMES = {
    "en": "English", "ro": "Romanian", "es": "Spanish", "fr": "French", "de": "German",
    "it": "Italian", "pt": "Portuguese", "nl": "Dutch", "pl": "Polish", "hu": "Hungarian",
}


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


class Lyria:
    """Google Lyria through the Gemini API (Interactions endpoint, MP3 back as base64)."""

    def __init__(
        self,
        api_key: str,
        model: str = LYRIA_MODEL,
        url: str = LYRIA_URL,
        client: httpx.Client | None = None,
        timeout_s: float = 240.0,
    ) -> None:
        self._key = api_key
        self.model = model
        self._url = url
        self._client = client or httpx.Client(timeout=timeout_s)

    def generate(self, prompt: str, duration_s: int) -> GeneratedAudio:
        try:
            r = self._client.post(
                self._url,
                headers={"x-goog-api-key": self._key, "Api-Revision": LYRIA_API_REVISION},
                json={"model": self.model, "input": prompt},
            )
        except httpx.HTTPError as exc:
            raise SongUnavailable("music service unreachable") from exc
        if r.status_code == 400 and "safety" in r.text.lower():
            raise SongRefused("music service refused the prompt")
        if r.status_code != 200:
            log.warning("lyria error %s: %s", r.status_code, r.text[:300])
            raise SongUnavailable(f"music service error {r.status_code}")
        audio, mime = _find_audio(r.json())
        if audio is None:
            # No audio usually means a safety filter stopped it.
            raise SongRefused("music service returned no audio")
        try:
            data = base64.b64decode(audio)
        except (binascii.Error, ValueError) as exc:
            raise SongUnavailable("music service sent unreadable audio") from exc
        return GeneratedAudio(audio=data, mime=mime or "audio/mpeg", seed=None, model=self.model)


def _find_audio(body: object) -> tuple[str | None, str | None]:
    """First audio block in an Interactions response (steps[].content[] with type audio)."""
    stack = [body]
    while stack:
        node = stack.pop(0)
        if isinstance(node, dict):
            if node.get("type") == "audio" and isinstance(node.get("data"), str):
                return node["data"], node.get("mime_type") or node.get("mimeType")
            stack.extend(node.values())
        elif isinstance(node, list):
            stack.extend(node)
    return None, None


def sung_prompt(recipe: Recipe, lyrics: Lyrics) -> str:
    """Music direction first, then the lyrics, clearly apart (as Lyria's guide asks)."""
    lang = LANGUAGE_NAMES.get(lyrics.language.lower()[:2], "the language of the lyrics")
    return (
        f"{recipe.description(sung=True)} Sung in {lang}. About one minute long. "
        "Sing only the lyrics below, exactly as written and in this order; add no other words.\n\n"
        f"Lyrics:\n{lyrics.tagged()}"
    )


@dataclass(frozen=True)
class ComposedSong:
    audio_b64: str
    mime: str
    recipe: Recipe
    seed: int | None
    model: str
    lyrics: Lyrics | None = None


RecipeFn = Callable[..., Recipe]


class SongComposer:
    """Wave + choices -> recipe -> audio. `recipe` is the replaceable mapping."""

    def __init__(
        self,
        provider: SongProvider | None,
        recipe: RecipeFn = make_recipe,
        duration_s: int = 60,
        singer: SongProvider | None = None,
    ) -> None:
        self.provider = provider  # instrumental
        self.singer = singer  # songs with words
        self.recipe = recipe
        self.duration_s = duration_s

    def recipe_for(
        self,
        wave: MessageWave,
        style: str,
        era: str | None = None,
        pace: str | None = None,
        voice: str | None = None,
    ) -> Recipe:
        # pace only when chosen, so custom recipe functions without it keep working.
        extra = {"pace": pace} if pace else {}
        recipe = self.recipe(wave, style, era=era, duration_s=self.duration_s, **extra)
        return replace(recipe, voice=voice) if voice else recipe

    def compose_sung(self, recipe: Recipe, lyrics: Lyrics) -> ComposedSong:
        if self.singer is None:
            raise SongUnavailable("no singing provider")
        out = self.singer.generate(sung_prompt(recipe, lyrics), recipe.duration_s)
        return ComposedSong(
            audio_b64=base64.b64encode(out.audio).decode("ascii"),
            mime=out.mime,
            recipe=recipe,
            seed=out.seed,
            model=out.model,
            lyrics=lyrics,
        )

    def compose(
        self, wave: MessageWave, style: str, era: str | None = None, pace: str | None = None
    ) -> ComposedSong:
        if self.provider is None:
            raise SongUnavailable("no instrumental provider")
        recipe = self.recipe_for(wave, style, era, pace=pace)
        out = self.provider.generate(recipe.prompt(), recipe.duration_s)
        return ComposedSong(
            audio_b64=base64.b64encode(out.audio).decode("ascii"),
            mime=out.mime,
            recipe=recipe,
            seed=out.seed,
            model=out.model,
        )


def composer_from_env() -> SongComposer | None:
    """None when neither key is set: the app then hides the feature.

    HONEY_STABILITY_API_KEY turns on instrumentals, HONEY_GEMINI_API_KEY songs
    with words. Either one alone is enough."""
    key = os.environ.get("HONEY_STABILITY_API_KEY", "").strip()
    gemini = os.environ.get("HONEY_GEMINI_API_KEY", "").strip()
    if not key and not gemini:
        return None
    model = os.environ.get("HONEY_SONG_MODEL", STABLE_AUDIO_MODEL).strip() or STABLE_AUDIO_MODEL
    sung_model = os.environ.get("HONEY_LYRICS_MODEL", LYRIA_MODEL).strip() or LYRIA_MODEL
    try:
        seconds = int(os.environ.get("HONEY_SONG_SECONDS", "60"))
    except ValueError:
        seconds = 60
    return SongComposer(
        StableAudio(key, model=model) if key else None,
        duration_s=max(10, min(190, seconds)),
        singer=Lyria(gemini, model=sung_model) if gemini else None,
    )
