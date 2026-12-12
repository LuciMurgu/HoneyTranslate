"""Calls Claude and turns its structured output into a SummaryResult."""

from __future__ import annotations

import logging
import os
from typing import Any

import anthropic

from .guardrails import contains_advice, strip_advice
from .lyrics import clean_phrases, clean_voice
from .music import MatchContext, MusicCatalog, SongRanker, pick_songs
from .taste import TasteRanker, allowed, mirror_floor
from .prompt import SYSTEM_PROMPT, render_conversation
from .schema import ModelOutput, SummaryRequest, SummaryResult

log = logging.getLogger(__name__)

DEFAULT_MODEL = os.environ.get("HONEY_MODEL", "claude-opus-5-5")

DISCLAIMER = (
    "This is an AI-generated summary. It may be inaccurate or miss context, "
    "and it is not advice. Read the original messages for the full picture."
)
DISCLAIMER_RO = (
    "Acesta este un rezumat generat de AI. Poate fi inexact sau poate omite context "
    "și nu reprezintă un sfat. Citește mesajele originale pentru imaginea completă."
)
_DISCLAIMERS = {"en": DISCLAIMER, "ro": DISCLAIMER_RO}

# Not relationship advice: a fixed, standard pointer shown only when the text
# mentions self-harm or danger. The app shows local helpline numbers with it.
SAFETY_NOTE = (
    "These messages mention possible harm or danger. If someone may be at risk, "
    "contact local emergency services or a crisis line."
)
SAFETY_NOTE_RO = (
    "Aceste mesaje menționează un posibil pericol. Dacă cineva poate fi în pericol, "
    "contactează serviciile de urgență (112) sau o linie de criză."
)


def _point(state) -> tuple[float, float] | None:
    """The message's own valence/arousal, when the model gave both."""
    if state.valence is None or state.arousal is None:
        return None
    return state.valence, state.arousal


class SummarizerError(RuntimeError):
    """Raised when Claude declines or returns something unusable."""


class Summarizer:
    def __init__(
        self,
        client: Any | None = None,
        model: str = DEFAULT_MODEL,
        effort: str = "low",
        music_catalog: MusicCatalog | None = None,
        song_ranker: SongRanker | None = None,
    ) -> None:
        # Zero-arg client picks up ANTHROPIC_API_KEY or an `ant auth login` profile.
        self.client = client if client is not None else anthropic.Anthropic()
        self.model = model
        self.effort = effort
        # None means no song picks: keeps tests and offline runs network-free.
        self.music_catalog = music_catalog
        # None keeps Claude's order. A wave-based ranker plugs in here later.
        self.song_ranker = song_ranker

    def summarize(self, request: SummaryRequest) -> SummaryResult:
        taste = request.taste if request.taste and not request.taste.is_empty else None
        user_text = render_conversation(
            request.messages,
            request.sender_name,
            request.output_language,
            taste=taste if request.include_music else None,
            mirror_floor=mirror_floor(taste),
            song_words=request.song_words,
            whose=request.whose,
        )
        response = self.client.beta.messages.parse(
            model=self.model,
            # Opus 5.5 always thinks, and thinking counts toward max_tokens, so leave
            # room; the effort setting keeps real usage far below this.
            max_tokens=16000,
            # Prompt-cached: the system prompt is identical on every call.
            system=[
                {
                    "type": "text",
                    "text": SYSTEM_PROMPT,
                    "cache_control": {"type": "ephemeral"},
                }
            ],
            messages=[{"role": "user", "content": user_text}],
            output_format=ModelOutput,
            output_config={"effort": self.effort},
            # If a safety classifier declines (e.g. message mentions violence),
            # the API re-runs on a fallback model instead of returning nothing.
            betas=["server-side-fallback-2026-07-01"],
            fallbacks="default",
        )

        if response.stop_reason == "refusal":
            raise SummarizerError("The model declined to summarize this conversation.")
        if response.stop_reason == "max_tokens":
            raise SummarizerError("The summary was cut off. Try fewer messages.")
        parsed: ModelOutput | None = response.parsed_output
        if parsed is None:
            raise SummarizerError("The model returned no structured output.")

        result = self._finalize(parsed, served_by=response.model)
        # Songs are written from the summary. The sender's own words are used only when
        # the reader opted in ("Use words from the message", personal use): then at most
        # two short phrases, nothing identifying, and none when the messages mention danger.
        names = [request.sender_name or ""]
        result.song_phrases = (
            clean_phrases(result.song_phrases, names)[:2]
            if request.song_words and not result.mentions_safety_concern
            else []
        )
        # The voice note must describe, never quote: dropped if it copies the messages.
        their_text = " ".join(m.text for m in request.messages if m.sender == "them")
        result.sender_voice = clean_voice(result.sender_voice, their_text, names)
        # Music is a bonus: skipped when off, and never shown next to a safety concern.
        if self.music_catalog and request.include_music and not result.mentions_safety_concern:
            lang = result.language.lower()[:2]
            context = MatchContext(
                intensity=result.intensity,
                primary_emotion=result.emotional_state.primary,
                secondary_emotions=tuple(result.emotional_state.secondary),
                language=lang,
                taste=taste,
                message_point=_point(result.emotional_state),
            )
            # A custom ranker (e.g. wave matching) wins; otherwise taste orders the
            # songs when the listener shared it, and Claude's order decides when not.
            ranker = self.song_ranker or (TasteRanker() if taste else None)
            result.music = pick_songs(
                self.music_catalog,
                parsed.music_ideas,
                language=lang,
                ranker=ranker,
                context=context,
                keep=lambda slot, idea: allowed(slot, idea, taste),
                fill=True,
            )
        return result

    @staticmethod
    def _finalize(parsed: ModelOutput, served_by: str) -> SummaryResult:
        data = parsed.model_dump(exclude={"music_ideas"})
        filtered = False
        for field in ("summary", "intensity_reason"):
            data[field], changed = strip_advice(data[field])
            filtered |= changed
        data["emotional_state"]["description"], changed = strip_advice(
            data["emotional_state"]["description"]
        )
        filtered |= changed
        kept_points = [p for p in data["key_points"] if not contains_advice(p)]
        filtered |= len(kept_points) != len(data["key_points"])
        data["key_points"] = kept_points
        data["emotional_state"]["secondary"] = data["emotional_state"]["secondary"][:3]
        if not data["summary"].strip():
            # Everything the model wrote was advice: better no summary than a bad one.
            raise SummarizerError("Could not produce a neutral summary. Please try again.")
        if filtered:
            # Log that it happened, never the content.
            log.warning("advice-like text removed from model output")

        lang = (data.get("language") or "en").lower()[:2]
        return SummaryResult(
            **data,
            disclaimer=_DISCLAIMERS.get(lang, DISCLAIMER),
            advice_filtered=filtered,
            safety_note=(SAFETY_NOTE_RO if lang == "ro" else SAFETY_NOTE)
            if data["mentions_safety_concern"]
            else None,
            model=served_by,
        )
