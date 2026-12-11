"""Data shapes shared by the summarizer, the API and the Android app."""

from __future__ import annotations

from typing import Literal

from pydantic import BaseModel, Field, field_validator, model_validator

# Caps the cost of one request (roughly 15k tokens of chat text).
MAX_TOTAL_CHARS = 60_000


class Message(BaseModel):
    """One chat message as the app captured it."""

    sender: Literal["them", "me"] = "them"
    text: str = Field(min_length=1, max_length=20_000)
    sent_at: str | None = Field(default=None, max_length=40, description="ISO-8601 time, if known")


class SummaryRequest(BaseModel):
    messages: list[Message] = Field(min_length=1, max_length=200)
    sender_name: str | None = Field(default=None, max_length=60)
    output_language: str | None = Field(
        default=None,
        pattern=r"^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8})?$",
        description="e.g. 'en' or 'ro'. Default: the language the messages are written in.",
    )

    @model_validator(mode="after")
    def _limit_total_size(self) -> "SummaryRequest":
        total = sum(len(m.text) for m in self.messages)
        if total > MAX_TOTAL_CHARS:
            raise ValueError(f"conversation too long ({total} characters, max {MAX_TOTAL_CHARS})")
        if not any(m.sender == "them" for m in self.messages):
            raise ValueError("at least one message must be from 'them'")
        return self


class EmotionalState(BaseModel):
    """The model's reading of how the sender may be feeling."""

    primary: str = Field(description="One word or short phrase, e.g. 'hurt', 'frustrated'")
    secondary: list[str] = Field(description="Up to 3 other emotions that may be present")
    description: str = Field(description="1-2 neutral sentences describing the likely state")


class ModelOutput(BaseModel):
    """Exactly what Claude must return (structured output schema)."""

    summary: str = Field(description="Neutral summary of what the sender is saying, 2-5 sentences")
    key_points: list[str] = Field(description="The main points or requests, 1-6 short bullets")
    intensity: int = Field(description="Emotional intensity from 0 (calm) to 10 (extreme)")
    intensity_reason: str = Field(description="One sentence citing what in the text signals the intensity")
    emotional_state: EmotionalState
    mentions_safety_concern: bool = Field(
        description="True only if the text mentions self-harm, harm to others or danger"
    )
    language: str = Field(description="ISO 639-1 code of the language used in this output")

    @field_validator("intensity")
    @classmethod
    def _clamp_intensity(cls, v: int) -> int:
        return max(0, min(10, v))


class SummaryResult(ModelOutput):
    """What the API returns to the app: model output plus fixed labels."""

    disclaimer: str
    is_ai_generated: Literal[True] = True
    advice_filtered: bool = Field(
        default=False, description="True if advice-like sentences were removed from the output"
    )
    safety_note: str | None = Field(
        default=None,
        description="Fixed pointer to crisis resources, set only when a safety concern is flagged",
    )
    model: str
