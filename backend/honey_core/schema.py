"""Data shapes shared by the summarizer, the API and the Android app."""

from __future__ import annotations

import re
from typing import Literal

from pydantic import BaseModel, Field, field_validator, model_validator

# Caps the cost of one request (roughly 15k tokens of chat text).
MAX_TOTAL_CHARS = 60_000


class Message(BaseModel):
    """One chat message as the app captured it."""

    sender: Literal["them", "me"] = "them"
    text: str = Field(min_length=1, max_length=20_000)
    sent_at: str | None = Field(default=None, max_length=40, description="ISO-8601 time, if known")


Era = Literal["1960s", "1970s", "1980s", "1990s", "2000s", "2010s", "2020s"]
AfterGoal = Literal["calm", "lift", "feel"]
Vibe = Literal["love", "heat", "ache", "balance"]
# Message intensity bands: low 0-3, mid 4-6, high 7-10.
Band = Literal["low", "mid", "high"]

# Artist names are user-typed: letters, digits, spaces and common punctuation only,
# so nothing that looks like markup or a prompt can ride along.
_ARTIST = r"^[\w][\w .,'&!?+/\-$]{0,59}$"


class ReaderState(BaseModel):
    """How the listener usually feels after reading a message of one intensity band.

    Averaged on the phone from the optional one-tap check-in ("How did this land?").
    Never includes pulse or any other health data: that stays on the phone.
    """

    valence: float = Field(description="-1 (hurt, low) to 1 (fine, warm)")
    arousal: float = Field(description="-1 (flat, drained) to 1 (wound up, overwhelmed)")

    @field_validator("valence", "arousal")
    @classmethod
    def _clamp(cls, v: float) -> float:
        return max(-1.0, min(1.0, float(v)))


class Taste(BaseModel):
    """The listener's music taste, as the phone sends it with a request.

    Built and kept on the phone (onboarding answers plus a small learner fed by
    thumbs). The server uses it in memory to pick songs and never stores or logs it.
    """

    era: Era | None = Field(default=None, description="Music era that feels like theirs")
    # Extra names are dropped rather than rejected: taste must never break a summary.
    artists: list[str] = Field(default_factory=list, max_length=50, description="Artists they love (first 5 used)")
    avoid_artists: list[str] = Field(
        default_factory=list, max_length=50, description="Artists they keep turning down (first 10 used)"
    )
    listens_to: list[str] = Field(
        default_factory=list,
        max_length=50,
        description="Artists they often listen to, from optional YouTube likes or music apps (first 10 used)",
    )
    after_goal: AfterGoal | None = Field(
        default=None, description="What music should do after a hard message: calm, lift or feel"
    )
    message_vibes: dict[Vibe, float] = Field(
        default_factory=dict, description="Learned weight per vibe for the message song, 0..2 (1 = neutral)"
    )
    after_vibes: dict[Vibe, float] = Field(
        default_factory=dict, description="Learned weight per vibe for the afterwards song, 0..2"
    )
    mirror_floor: float | None = Field(
        default=None, description="Darkest valence the listener accepts for the message song, -1..0"
    )
    reader_states: dict[Band, ReaderState] = Field(
        default_factory=dict,
        description="How the listener usually feels after reading low / mid / high intensity messages",
    )

    @field_validator("artists", "avoid_artists", "listens_to")
    @classmethod
    def _clean_artists(cls, names: list[str], info) -> list[str]:
        keep = 5 if info.field_name == "artists" else 10
        out: list[str] = []
        for name in names:
            name = " ".join(name.split())
            if re.match(_ARTIST, name) and name.casefold() not in {n.casefold() for n in out}:
                out.append(name)
        return out[:keep]

    @field_validator("message_vibes", "after_vibes")
    @classmethod
    def _clamp_weights(cls, weights: dict[str, float]) -> dict[str, float]:
        return {k: max(0.0, min(2.0, float(v))) for k, v in weights.items()}

    @field_validator("mirror_floor")
    @classmethod
    def _clamp_floor(cls, v: float | None) -> float | None:
        return None if v is None else max(-1.0, min(0.0, float(v)))

    @property
    def is_empty(self) -> bool:
        return not (
            self.era or self.artists or self.avoid_artists or self.listens_to or self.after_goal
            or self.message_vibes or self.after_vibes or self.mirror_floor is not None
            or self.reader_states
        )


class SummaryRequest(BaseModel):
    messages: list[Message] = Field(min_length=1, max_length=200)
    sender_name: str | None = Field(default=None, max_length=60)
    output_language: str | None = Field(
        default=None,
        pattern=r"^[A-Za-z]{2,3}(?:-[A-Za-z0-9]{2,8})?$",
        description="e.g. 'en' or 'ro'. Default: the language the messages are written in.",
    )
    include_music: bool = Field(
        default=True, description="Add two verified song picks to the result"
    )
    taste: Taste | None = Field(
        default=None, description="Optional on-device music taste, used in memory to pick songs"
    )
    whose: Literal["theirs", "mine"] = Field(
        default="theirs",
        description=(
            "'mine' = the reader pasted a message they wrote themself, to see how it reads. "
            "It is sent as a 'them' message; the result describes it, never suggests changes."
        ),
    )
    song_words: bool = Field(
        default=False,
        description=(
            "The reader turned on 'Use words from the message' (personal-use agreement): also "
            "return up to 2 short de-identified phrases for their made songs"
        ),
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
    # Where the message sits on the plane the songs use. Read from the whole text, so
    # it works in every language (the emotion-word table is only a fallback).
    valence: float | None = Field(
        default=None, description="How the message feels, -1 hurt/hostile to 1 warm/loving, 0 neutral"
    )
    arousal: float | None = Field(
        default=None, description="Its energy, -1 drained/still to 1 heated/agitated, 0 even"
    )

    @field_validator("valence", "arousal")
    @classmethod
    def _clamp_point(cls, v: float | None) -> float | None:
        return None if v is None else max(-1.0, min(1.0, float(v)))


class ArcPoint(BaseModel):
    """One moment in a song's estimated emotional arc."""

    part: str = Field(description="Section name, e.g. intro, verse, chorus, bridge, outro")
    energy: float = Field(description="-1 still to 1 intense, at this point of the song")
    warmth: float = Field(description="-1 dark/hurt to 1 warm/loving, at this point of the song")

    @field_validator("energy", "warmth")
    @classmethod
    def _clamp_unit(cls, v: float) -> float:
        return max(-1.0, min(1.0, float(v)))


class SongIdea(BaseModel):
    """A song Claude proposes. Unverified until the music catalog confirms it exists."""

    title: str = Field(description="Exact song title as released")
    artist: str = Field(description="Primary artist as credited")
    why: str = Field(
        description="One neutral sentence on the song's mood or theme and how it connects. No lyrics, no advice."
    )
    translation: str = Field(
        description="What the song's lyrics are about, in your own words, one short line (max ~15 words). Never quote lyrics."
    )
    valence: float = Field(description="The song's overall feeling, -1 (dark, hurt) to 1 (warm, loving)")
    arousal: float = Field(description="The song's energy, -1 (still, quiet) to 1 (intense, heated)")
    arc: list[ArcPoint] = Field(
        description="4-8 points in order from start to end: how energy and warmth move through the recording"
    )

    @field_validator("valence", "arousal")
    @classmethod
    def _clamp_unit(cls, v: float) -> float:
        return max(-1.0, min(1.0, float(v)))


class MusicIdeas(BaseModel):
    message_song: list[SongIdea] = Field(
        description="3-4 real songs whose theme matches what the sender is trying to say, best first"
    )
    gentle_song: list[SongIdea] = Field(
        default_factory=list,
        description="2-3 real songs that say the same thing as the message, warmer and gently hopeful, best first",
    )
    after_song: list[SongIdea] = Field(
        description="2-3 real calm, contemplative songs for the reader to listen to afterwards, best first"
    )


class SummaryFields(BaseModel):
    """Fields shared by Claude's output and the API result."""

    summary: str = Field(description="Neutral summary of what the sender is saying, 2-5 sentences")
    key_points: list[str] = Field(description="The main points or requests, 1-6 short bullets")
    intensity: int = Field(description="Emotional intensity from 0 (calm) to 10 (extreme)")
    intensity_reason: str = Field(description="One sentence citing what in the text signals the intensity")
    emotional_state: EmotionalState
    mentions_safety_concern: bool = Field(
        description="True only if the text mentions self-harm, harm to others or danger"
    )
    language: str = Field(description="ISO 639-1 code of the language used in this output")
    sender_voice: str = Field(
        default="",
        description="How the sender writes (rhythm, tone), max 12 words. Describes, never quotes.",
    )
    song_phrases: list[str] = Field(
        default_factory=list,
        description=(
            "Only when the request asks for song phrases: at most 2 short phrases from the [them] "
            "messages. No names, places, dates, numbers or anything identifying. Otherwise empty."
        ),
    )

    @field_validator("intensity")
    @classmethod
    def _clamp_intensity(cls, v: int) -> int:
        return max(0, min(10, v))


class ModelOutput(SummaryFields):
    """Exactly what Claude must return (structured output schema)."""

    music_ideas: MusicIdeas


class SongPick(BaseModel):
    """A song confirmed to exist in the music catalog, with links to play it."""

    title: str
    artist: str
    year: str | None = None
    why: str
    spotify_url: str = Field(description="Spotify search link for this exact song")
    youtube_music_url: str = Field(description="YouTube Music search link for this exact song")
    source_url: str = Field(description="Catalog page that verified the song")
    recording_id: str | None = Field(default=None, description="MusicBrainz recording id")
    popularity: int | None = Field(default=None, description="How much listeners play it (Deezer rank, 0-1,000,000)")
    translation: str = Field(default="", description="What the song is about, in plain words; never lyrics")
    vibe: Vibe = Field(default="balance", description="The vibe the song peaks in")
    vibe_mix: dict[Vibe, float] = Field(
        default_factory=dict, description="Share of each vibe, summing to 1, from the song's valence and arousal"
    )
    valence: float = Field(default=0.0, description="-1 dark to 1 warm")
    arousal: float = Field(default=0.0, description="-1 still to 1 intense")
    arc: list[ArcPoint] = Field(default_factory=list, description="Estimated emotional arc, start to end")
    arc_source: Literal["estimated", "measured"] = Field(
        default="estimated", description="estimated = AI's reading of the recording; measured = audio analysis"
    )


class MusicPicks(BaseModel):
    message_song: SongPick | None = Field(
        default=None, description="A song close to what the message is trying to say"
    )
    after_song: SongPick | None = Field(
        default=None, description="A contemplative song for after reading"
    )
    message_songs: list[SongPick] = Field(
        default_factory=list,
        description='"As it is": up to 3 known songs that say what the message says; the first is message_song',
    )
    gentle_songs: list[SongPick] = Field(
        default_factory=list, description='"Lift me": up to 2 known songs, the same feeling said warmer and gently hopeful'
    )
    calm_songs: list[SongPick] = Field(
        default_factory=list, description='"Calm me": up to 2 calm songs; the first is after_song'
    )
    note: str = Field(description="Fixed label: AI-picked mood music, not advice")


class SummaryResult(SummaryFields):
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
    music: MusicPicks | None = Field(
        default=None,
        description="Song picks; null when music is off, a safety concern is flagged, or no song could be verified",
    )
