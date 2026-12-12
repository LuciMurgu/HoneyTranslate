"""Reads chat screenshots into messages, so they can be summarized like any chat.

Any messenger works: Claude reads the bubbles on the images. The images are used for
this one request, in memory, and are never stored or logged. The transcript is passed
straight on to the summarizer and is not returned to the phone.
"""

from __future__ import annotations

import base64
import binascii
from typing import Any, Literal

from pydantic import BaseModel, Field, field_validator

from .schema import Message

MAX_IMAGES = 8
# Base64 characters per image (about 2.2 MB of image). The app sends JPEGs well below this.
MAX_IMAGE_B64 = 3_000_000

TRANSCRIBE_PROMPT = """You are reading screenshots of ONE chat conversation from a messaging app \
(WhatsApp, Messenger, Instagram, iMessage, Telegram, Signal, SMS or similar). The images are in order.

Transcribe the chat messages, oldest first, exactly as written (keep the original language, \
spelling and emoji). Rules:
- sender "me" = bubbles on the right side (the phone owner's); "them" = bubbles on the left.
- Skip timestamps, read receipts, reactions, date separators, system notices, the keyboard, \
and anything outside the chat bubbles. For a photo, voice note or sticker write nothing.
- If the same message appears on two overlapping screenshots, include it once.
- Join a message that continues across two screenshots.
- chat_name: the name shown at the top of the chat, if visible, else empty.
- is_group: true if several different people write on the left (names above bubbles).
- readable: false if these are not screenshots of a chat or the text can't be read.
Never add, guess or summarize text."""


class ScreenshotImage(BaseModel):
    # Defaults to JPEG: app builds up to 0.1.4 left this field out (and every screenshot failed).
    media_type: Literal["image/jpeg", "image/png", "image/webp"] = "image/jpeg"
    data: str = Field(min_length=100, max_length=MAX_IMAGE_B64, description="Base64 image")

    @field_validator("data")
    @classmethod
    def _is_base64(cls, v: str) -> str:
        try:
            base64.b64decode(v[:4000] + "=" * (-len(v[:4000]) % 4), validate=True)
        except (binascii.Error, ValueError) as exc:
            raise ValueError("data must be base64") from exc
        return v


class TranscribedMessage(BaseModel):
    sender: Literal["them", "me"]
    text: str


class Transcript(BaseModel):
    """What Claude reads off the screenshots (structured output schema)."""

    chat_name: str
    is_group: bool
    readable: bool
    messages: list[TranscribedMessage]


class ScreenshotError(RuntimeError):
    """The screenshots couldn't be turned into a one-to-one conversation."""


def transcribe(client: Any, model: str, images: list[ScreenshotImage]) -> tuple[str | None, list[Message]]:
    """Returns (the other person's name if shown, the messages). Raises ScreenshotError."""
    content: list[dict] = [
        {"type": "image", "source": {"type": "base64", "media_type": img.media_type, "data": img.data}}
        for img in images
    ]
    content.append({"type": "text", "text": "Transcribe this chat."})
    response = client.beta.messages.parse(
        model=model,
        max_tokens=16000,
        system=[{"type": "text", "text": TRANSCRIBE_PROMPT, "cache_control": {"type": "ephemeral"}}],
        messages=[{"role": "user", "content": content}],
        output_format=Transcript,
        output_config={"effort": "low"},
    )
    if response.stop_reason == "refusal":
        raise ScreenshotError("These screenshots couldn't be read.")
    if response.stop_reason == "max_tokens":
        raise ScreenshotError("Too much text on these screenshots. Try fewer.")
    t: Transcript | None = response.parsed_output
    if t is None or not t.readable:
        raise ScreenshotError("These don't look like screenshots of a chat.")
    if t.is_group:
        raise ScreenshotError("This looks like a group chat. Honey Translate reads one-to-one chats only.")
    messages = [
        Message(sender=m.sender, text=m.text.strip()[:20_000])
        for m in t.messages
        if m.text.strip()
    ][:200]
    if not any(m.sender == "them" for m in messages):
        raise ScreenshotError("No messages from the other person were found on these screenshots.")
    name = t.chat_name.strip()[:60] or None
    return name, messages
