"""From a message's emotional wave to a short instrumental: the recipe.

This is the one module to change when experimenting with how a message
*sounds*. It is pure Python (no network, no numpy) and has three steps:

    1. message_wave()   summary numbers  -> MessageWave (valence/arousal over time)
    2. make_recipe()    wave + choices   -> Recipe (tempo, mode, mood journey, style)
    3. Recipe.prompt()  recipe           -> the text the music model receives

Privacy rule: the prompt is built only from the fixed vocabulary in this file
(style names, mood words, tempo, key). No message text, no names, no summary
text and no artist names ever reach the music provider. The emotion words the
app sends are only looked up in EMOTION_POINTS to get two numbers; they are
never copied into the prompt.

The wave follows the iso principle from the design doc: the music starts
where the message is (the sender's feeling, or the vibe the reader chose),
peaks with the message's intensity, then lands where the listener wants to
land (their "after a hard message" answer, or their usual check-in state).

To try another mapping (for example a fractal one: 1/f tempo drift, or a DFA
exponent from a longer wave), write a function with the same signature as
make_recipe() and give it to SongComposer(recipe=...) in song_maker.py; see
tests/test_song_recipe.py. `python -m honey_core.song_recipe` prints prompts
for a few sample messages, without calling any provider.
"""

from __future__ import annotations

import hashlib
import math
from dataclasses import dataclass, field
from typing import Literal

from .music import VIBE_ANCHORS, vibe_profile
from .schema import AfterGoal, ReaderState, Vibe

# "any" = the app lets the message's mood pick (see style_for_mood). "synth" is
# shown as "Electronic" in the app; the key stays for older phones.
Style = Literal[
    "any", "piano", "acoustic", "pop", "rock", "synth", "lofi", "jazz", "blues",
    "orchestral", "ambient", "folk", "rnb", "hiphop", "latin", "balkan", "romanian",
    "lautareasca_rece", "lautareasca", "oriental", "doina", "hora",
]
Pace = Literal["slow", "medium", "fast"]
Voice = Literal["female", "male"]

STYLES: tuple[str, ...] = (
    "any", "piano", "acoustic", "pop", "rock", "synth", "lofi", "jazz", "blues",
    "orchestral", "ambient", "folk", "rnb", "hiphop", "latin", "balkan", "romanian",
    # Romanian styles (offered by the Romanian test app; Lucian asked for them, Dec 13).
    "lautareasca_rece", "lautareasca", "oriental", "doina", "hora",
)
PACES: tuple[str, ...] = ("any", "slow", "medium", "fast")
VOICES: tuple[str, ...] = ("any", "female", "male")
VIBES: tuple[str, ...] = ("love", "heat", "ache", "balance")

# --- 1. the message's wave ---------------------------------------------------

# Where common emotion words sit on the valence (-1 hurt .. 1 warm) and arousal
# (-1 still .. 1 intense) plane. Rough placements after Russell's circumplex.
# English and Romanian, since summaries come back in the message's language.
EMOTION_POINTS: dict[str, tuple[float, float]] = {
    # heated
    "angry": (-0.7, 0.8), "anger": (-0.7, 0.8), "furious": (-0.8, 0.95), "frustrated": (-0.6, 0.6),
    "frustration": (-0.6, 0.6), "irritated": (-0.5, 0.5), "annoyed": (-0.45, 0.45), "resentful": (-0.6, 0.4),
    "betrayed": (-0.8, 0.6), "jealous": (-0.6, 0.6), "defensive": (-0.4, 0.5), "upset": (-0.6, 0.5),
    "furios": (-0.8, 0.95), "furioasa": (-0.8, 0.95), "furioasă": (-0.8, 0.95), "nervos": (-0.6, 0.6),
    "nervoasa": (-0.6, 0.6), "nervoasă": (-0.6, 0.6), "frustrat": (-0.6, 0.6), "frustrata": (-0.6, 0.6),
    "frustrată": (-0.6, 0.6), "suparat": (-0.6, 0.5), "supărat": (-0.6, 0.5), "suparata": (-0.6, 0.5),
    "supărată": (-0.6, 0.5), "tradat": (-0.8, 0.6), "trădat": (-0.8, 0.6), "tradata": (-0.8, 0.6),
    "trădată": (-0.8, 0.6), "gelos": (-0.6, 0.6), "geloasa": (-0.6, 0.6), "geloasă": (-0.6, 0.6),
    # anxious
    "anxious": (-0.5, 0.7), "worried": (-0.45, 0.5), "scared": (-0.7, 0.75), "afraid": (-0.7, 0.7),
    "overwhelmed": (-0.6, 0.7), "stressed": (-0.5, 0.65), "panicked": (-0.7, 0.9), "insecure": (-0.5, 0.3),
    "anxios": (-0.5, 0.7), "anxioasa": (-0.5, 0.7), "anxioasă": (-0.5, 0.7), "ingrijorat": (-0.45, 0.5),
    "îngrijorat": (-0.45, 0.5), "ingrijorata": (-0.45, 0.5), "îngrijorată": (-0.45, 0.5),
    "speriat": (-0.7, 0.75), "speriata": (-0.7, 0.75), "speriată": (-0.7, 0.75), "coplesit": (-0.6, 0.7),
    "copleșit": (-0.6, 0.7), "coplesita": (-0.6, 0.7), "copleșită": (-0.6, 0.7),
    # hurt, low
    "hurt": (-0.7, 0.1), "sad": (-0.7, -0.4), "sadness": (-0.7, -0.4), "lonely": (-0.6, -0.4),
    "disappointed": (-0.6, -0.1), "rejected": (-0.7, 0.1), "neglected": (-0.6, -0.1), "unheard": (-0.55, 0.1),
    "ignored": (-0.55, 0.15), "unappreciated": (-0.5, 0.0), "tired": (-0.4, -0.7), "exhausted": (-0.5, -0.8),
    "drained": (-0.5, -0.8), "hopeless": (-0.8, -0.6), "resigned": (-0.5, -0.6), "numb": (-0.4, -0.8),
    "ashamed": (-0.6, 0.1), "guilty": (-0.55, 0.1), "confused": (-0.3, 0.3), "vulnerable": (-0.4, 0.1),
    "ranit": (-0.7, 0.1), "rănit": (-0.7, 0.1), "ranita": (-0.7, 0.1), "rănită": (-0.7, 0.1),
    "trist": (-0.7, -0.4), "trista": (-0.7, -0.4), "tristă": (-0.7, -0.4), "singur": (-0.6, -0.4),
    "singura": (-0.6, -0.4), "singură": (-0.6, -0.4), "dezamagit": (-0.6, -0.1), "dezamăgit": (-0.6, -0.1),
    "dezamagita": (-0.6, -0.1), "dezamăgită": (-0.6, -0.1), "obosit": (-0.4, -0.7), "obosita": (-0.4, -0.7),
    "obosită": (-0.4, -0.7), "ignorat": (-0.55, 0.15), "ignorata": (-0.55, 0.15), "ignorată": (-0.55, 0.15),
    "neinteles": (-0.55, 0.1), "neînțeles": (-0.55, 0.1), "neinteleasa": (-0.55, 0.1), "neînțeleasă": (-0.55, 0.1),
    "confuz": (-0.3, 0.3), "confuza": (-0.3, 0.3), "confuză": (-0.3, 0.3),
    # warm
    "loving": (0.8, 0.2), "love": (0.8, 0.2), "affectionate": (0.75, 0.1), "caring": (0.65, 0.0),
    "grateful": (0.7, 0.0), "hopeful": (0.5, 0.2), "happy": (0.8, 0.4), "excited": (0.7, 0.75),
    "relieved": (0.5, -0.4), "longing": (-0.2, -0.1), "nostalgic": (0.1, -0.4), "tender": (0.7, -0.2),
    "iubitor": (0.8, 0.2), "iubitoare": (0.8, 0.2), "recunoscator": (0.7, 0.0), "recunoscător": (0.7, 0.0),
    "recunoscatoare": (0.7, 0.0), "recunoscătoare": (0.7, 0.0), "fericit": (0.8, 0.4), "fericita": (0.8, 0.4),
    "fericită": (0.8, 0.4), "plin de speranta": (0.5, 0.2), "dor": (-0.2, -0.1), "nostalgic": (0.1, -0.4),
    # Romanian nouns: summaries written in Romanian usually name the emotion as a noun
    # ("tristețe", not "trist"). Same placements as the matching words above.
    "furie": (-0.7, 0.8), "nervozitate": (-0.6, 0.6), "frustrare": (-0.6, 0.6), "iritare": (-0.5, 0.5),
    "indignare": (-0.6, 0.55), "revoltă": (-0.65, 0.65), "revolta": (-0.65, 0.65), "resentiment": (-0.6, 0.4),
    "gelozie": (-0.6, 0.6), "supărare": (-0.6, 0.5), "suparare": (-0.6, 0.5), "trădare": (-0.8, 0.6),
    "tradare": (-0.8, 0.6), "exasperare": (-0.6, 0.65),
    "teamă": (-0.7, 0.7), "teama": (-0.7, 0.7), "frică": (-0.7, 0.7), "frica": (-0.7, 0.7),
    "îngrijorare": (-0.45, 0.5), "ingrijorare": (-0.45, 0.5), "anxietate": (-0.5, 0.7), "neliniște": (-0.45, 0.5),
    "neliniste": (-0.45, 0.5), "panică": (-0.7, 0.9), "panica": (-0.7, 0.9), "stres": (-0.5, 0.65),
    "tristețe": (-0.7, -0.4), "tristete": (-0.7, -0.4), "durere": (-0.7, 0.1), "suferință": (-0.7, 0.0),
    "suferinta": (-0.7, 0.0), "singurătate": (-0.6, -0.4), "singuratate": (-0.6, -0.4),
    "dezamăgire": (-0.6, -0.1), "dezamagire": (-0.6, -0.1), "oboseală": (-0.4, -0.7), "oboseala": (-0.4, -0.7),
    "epuizare": (-0.5, -0.8), "disperare": (-0.8, 0.3), "resemnare": (-0.5, -0.6), "rușine": (-0.6, 0.1),
    "rusine": (-0.6, 0.1), "vinovăție": (-0.55, 0.1), "vinovatie": (-0.55, 0.1), "confuzie": (-0.3, 0.3),
    "vulnerabilitate": (-0.4, 0.1), "respingere": (-0.7, 0.1), "neputință": (-0.6, -0.2), "neputinta": (-0.6, -0.2),
    "iubire": (0.8, 0.2), "dragoste": (0.8, 0.2), "afecțiune": (0.75, 0.1), "afectiune": (0.75, 0.1),
    "tandrețe": (0.7, -0.2), "tandrete": (0.7, -0.2), "grijă": (0.65, 0.0), "grija": (0.65, 0.0),
    "recunoștință": (0.7, 0.0), "recunostinta": (0.7, 0.0), "speranță": (0.5, 0.2), "speranta": (0.5, 0.2),
    "bucurie": (0.8, 0.4), "fericire": (0.8, 0.4), "entuziasm": (0.7, 0.75), "ușurare": (0.5, -0.4),
    "usurare": (0.5, -0.4), "nostalgie": (0.1, -0.4), "liniște": (0.4, -0.6), "liniste": (0.4, -0.6),
    "încredere": (0.5, 0.0), "incredere": (0.5, 0.0), "mândrie": (0.6, 0.4),
    "mandrie": (0.6, 0.4), "admirație": (0.7, 0.3), "admiratie": (0.7, 0.3),
    # calm
    "calm": (0.3, -0.6), "content": (0.6, -0.4), "peaceful": (0.5, -0.7), "neutral": (0.0, -0.3),
    "linistit": (0.4, -0.6), "liniștit": (0.4, -0.6), "linistita": (0.4, -0.6), "liniștită": (0.4, -0.6),
}

# Where the music should land, by the listener's "after a hard message" answer.
# Same numbers as the song picker (taste.GOAL_TARGETS), kept local so this file
# can be read and changed on its own.
LANDINGS: dict[str, tuple[float, float]] = {
    "calm": (0.2, -0.7),
    "lift": (0.55, 0.0),
    "feel": (-0.3, -0.4),
}
DEFAULT_LANDING = (0.2, -0.5)


@dataclass(frozen=True)
class WavePoint:
    t: float  # 0 start .. 1 end of the track
    valence: float
    arousal: float


@dataclass(frozen=True)
class MessageWave:
    """The emotional path the music follows, start to end. Numbers only."""

    points: tuple[WavePoint, ...]
    intensity: int

    @property
    def start(self) -> WavePoint:
        return self.points[0]

    @property
    def end(self) -> WavePoint:
        return self.points[-1]

    @property
    def peak(self) -> WavePoint:
        return max(self.points, key=lambda p: p.arousal)


def _clamp(x: float, lo: float = -1.0, hi: float = 1.0) -> float:
    return max(lo, min(hi, x))


def _lerp(a: tuple[float, float], b: tuple[float, float], w: float) -> tuple[float, float]:
    return a[0] + (b[0] - a[0]) * w, a[1] + (b[1] - a[1]) * w


def emotion_point(words: list[str]) -> tuple[float, float] | None:
    """Average plane position of the emotion words we know (first word counts double)."""
    total_w, sv, sa = 0.0, 0.0, 0.0
    for i, word in enumerate(words):
        key = " ".join(word.casefold().split())
        point = EMOTION_POINTS.get(key) or EMOTION_POINTS.get(key.rstrip("."))
        if point is None:
            continue
        w = 2.0 if i == 0 else 1.0
        total_w += w
        sv += w * point[0]
        sa += w * point[1]
    return (sv / total_w, sa / total_w) if total_w else None


def message_wave(
    intensity: int,
    emotions: list[str],
    *,
    vibe: str | None = None,
    after_goal: str | None = None,
    reader_state: ReaderState | None = None,
    song_point: tuple[float, float] | None = None,
    message_point: tuple[float, float] | None = None,
) -> MessageWave:
    """Builds the start -> peak -> landing path for one message.

    intensity   0..10 from the summary; scales how high the middle climbs.
    emotions    the summary's emotion words; placed with EMOTION_POINTS.
    vibe        the reader's choice; pulls the opening toward that vibe's anchor.
    after_goal  calm / lift / feel: where the ending lands.
    reader_state how this listener usually feels after messages this intense;
                when known, the landing sits halfway between it and the goal.
    song_point  valence/arousal of the "song in this message" pick, used when no
                emotion word is known.
    message_point the summary's own valence/arousal for the whole message. Read
                from the text itself, so it works in any language; when present it
                leads, and the emotion words are only a fallback.
    """
    intensity = int(_clamp(intensity, 0, 10))
    heat = intensity / 10.0
    start = message_point or emotion_point(emotions) or song_point or (-0.3, -0.6 + 1.2 * heat)
    if vibe in VIBE_ANCHORS:
        # The reader's choice leads, the message colours it.
        start = _lerp(start, VIBE_ANCHORS[vibe], 0.7)
    # Intensity lifts the energy of the opening a little, and the peak more.
    start = (_clamp(start[0]), _clamp(start[1] + 0.25 * (heat - 0.5)))
    peak = (_clamp(start[0] - 0.1 * heat), _clamp(start[1] + 0.15 + 0.45 * heat))

    landing = LANDINGS.get(after_goal or "", DEFAULT_LANDING)
    if reader_state is not None:
        landing = _lerp((reader_state.valence, reader_state.arousal), landing, 0.5)
    # Halfway point: meet the listener before moving them (iso principle).
    turn = _lerp(peak, landing, 0.5)
    return MessageWave(
        points=(
            WavePoint(0.0, *start),
            WavePoint(0.35, *peak),
            WavePoint(0.7, *turn),
            WavePoint(1.0, *landing),
        ),
        intensity=intensity,
    )


# --- 2. the recipe -------------------------------------------------------------

# Words for each vibe, and for the energy around it. Fixed vocabulary only.
MOOD_WORDS: dict[str, str] = {
    "love": "tender and warm",
    "heat": "restless and urgent",
    "ache": "melancholic and longing",
    "balance": "steady and calm",
}

STYLE_SOUND: dict[str, str] = {
    "piano": "solo felt piano, soft room reverb, intimate and close",
    "lofi": "lo-fi hip hop, dusty drums, warm Rhodes chords, vinyl crackle",
    "acoustic": "fingerpicked acoustic guitar, light percussion, warm and natural",
    "orchestral": "small string orchestra with piano, cinematic, expressive swells",
    "ambient": "ambient pads and soft textures, slow evolving drones, spacious",
    "synth": "analog synthesizers, pulsing arpeggios, gentle electronic beat",
    "jazz": "late-night jazz trio, brushed drums, upright bass, mellow piano",
    "pop": "modern pop, bright piano and guitars, punchy drums, catchy melodic hooks, polished production",
    "rock": "rock band, electric guitars, bass and live drums, driving and heartfelt",
    "blues": "slow blues, expressive electric guitar, Hammond organ, walking bass, soulful",
    "folk": "folk, acoustic guitar, violin and harmonica, earthy and storytelling",
    "rnb": "smooth R&B, soulful electric piano, deep bass, laid-back groove",
    "hiphop": "hip hop beat, boom bap drums, deep bass, soulful sampled chords",
    "latin": "latin, nylon-string guitar, congas and shakers, warm rhythmic groove",
    "balkan": "Balkan brass band, accordion and clarinet, lively dance rhythms",
    "romanian": "Romanian folk, pan flute, cimbalom, violin and accordion, doina-like melodies",
    "lautareasca_rece": (
        "old Bucharest mahala restaurant music by Romani lautari, a slow table song for listening, "
        "not dancing: the taraf keeps a strict, steady slow pulse, accordion and cimbalom playing "
        "the off-beat tiitura chords (light upright bass on the beat, low in the mix) in a lilting "
        "slow hora rhythm with long-short beats; only the voice and the lead violin are free over it; "
        "lead violin (primas) with wide vibrato and glissandi, ornaments on the long notes, short "
        "violin and cimbalom answers after each sung line; aching, nostalgic, deeply heartfelt; "
        "acoustic only, no drum kit, no synths, not modern pop"
    ),
    "lautareasca": (
        "Romani lautari wedding band playing fast sarba and hora: primas violin and clarinet trading "
        "virtuosic runs, cimbalom runs, accordion playing the off-beat tiitura chords over a "
        "light upright bass, the band speeding up and holding back, shouts from the band, festive and "
        "fiery; acoustic only, no drum kit, no synths, not modern pop"
    ),
    "oriental": (
        "Balkan oriental style, clarinet and violin with oriental ornaments, darbuka and tapan drums, "
        "warm keyboard pads, hijaz scale, swaying danceable groove"
    ),
    "doina": (
        "Romanian doina, free-rhythm lament, solo pan flute and shepherd's flute over a soft drone, "
        "long ornamented phrases, mournful and spacious"
    ),
    "hora": (
        "Romanian hora circle dance, violin, accordion, cobza and double bass, "
        "steady joyful dance rhythm, village celebration"
    ),
}

# Styles whose songs shouldn't be called "gentle" (their sung prompt drops the word).
LOUD_STYLES = frozenset({"pop", "rock", "synth", "hiphop", "latin", "balkan", "lautareasca", "oriental", "hora"})

# "Any" style: the message's opening mood picks one of these (stable per message).
MOOD_STYLES: dict[str, tuple[str, ...]] = {
    "ache": ("piano", "acoustic", "orchestral", "folk"),
    "heat": ("rock", "synth", "hiphop", "orchestral"),
    "love": ("acoustic", "rnb", "jazz", "pop"),
    "balance": ("ambient", "lofi", "piano", "acoustic"),
}

STYLE_NAMES: dict[str, str] = {
    "lofi": "lo-fi", "synth": "electronic", "rnb": "R&B", "hiphop": "hip-hop", "romanian": "Romanian folk", "balkan": "Balkan",
    "lautareasca_rece": "Romanian lautareasca la rece", "lautareasca": "Romanian lautareasca",
    "oriental": "Balkan oriental", "doina": "Romanian doina", "hora": "Romanian hora",
}

# How the app shows a style (describe()); the prompt keeps plain English/ASCII names.
STYLE_LABELS: dict[str, str] = {
    "lautareasca_rece": "lăutărească la rece", "lautareasca": "lăutărească", "oriental": "oriental",
    "doina": "doină", "hora": "horă",
}

# How the singer sings in each Romanian style: the old lautari school (Bucharest mahala
# table songs, 1960s-80s taraf records), in musical words only. Never singer names: the
# music provider gets no artist names, and we don't imitate any one person's voice.
# Per style: (male voice, female voice, which one when the listener picked "any").
STYLE_VOCAL: dict[str, tuple[str, str, str]] = {
    "lautareasca_rece": (
        "an old-school male Romani lautar voice: high, piercing, slightly nasal tenor with a raspy, "
        "worn edge, sung close to the microphone and from the chest, fast tight vibrato, long "
        "Oriental-style melismatic runs at the ends of phrases, sliding up into notes, sobbing breaks "
        "and sighs between phrases, half-spoken cries of 'of', the voice free and unhurried over the "
        "steady band, as if singing at the table late at night to people who understand",
        "an old-school female Romani lautar voice: deep, smoky, powerful alto with a dark chest voice, "
        "wide slow vibrato, dramatic ornamented runs, cries and sighs between phrases, worldly and "
        "proud yet heartbroken, the voice free and unhurried over the steady band, as if singing at "
        "the table late at night",
        "male",
    ),
    "lautareasca": (
        "a powerful male lautar tenor, bright and cutting, quick ornamented runs, bold slides, "
        "shouts and cries of joy and pain between lines, fiery and proud",
        "a strong, brassy female lautar voice, full chest voice, quick ornaments and bold slides, "
        "cheeky, fiery and proud",
        "male",
    ),
    "doina": (
        "a lone male voice singing a free-rhythm lament, long held notes bending into ornaments, "
        "raw and full of longing",
        "a lone female voice singing a free-rhythm lament, long held notes bending into ornaments, "
        "raw and full of longing",
        "female",
    ),
    "hora": ("a bright, joyful male village folk voice", "a bright, joyful female village folk voice", "female"),
    "oriental": (
        "a warm male voice with long Oriental melismas and a slight rasp",
        "a warm female voice with long Oriental melismas",
        "male",
    ),
    "romanian": (
        "a warm male Romanian folk voice with gentle ornaments",
        "a clear female Romanian folk voice with gentle ornaments",
        "female",
    ),
}

# The sound of the record for the lautari styles (makes the old voice believable).
TARAF_RECORD = (
    "Warm vintage 1970s taraf record sound: close, slightly saturated vocal, the band answering "
    "each sung line with a short violin or cimbalom phrase, a small room."
)
LAUTAR_STYLES = frozenset({"lautareasca_rece", "lautareasca"})


def style_vocal(style: str, voice: str | None, intensity: int = 5) -> str | None:
    """The singer for a Romanian style, adapted to the chosen voice and how strong the message is."""
    if style not in STYLE_VOCAL:
        return None
    male, female, default = STYLE_VOCAL[style]
    singer = male if (voice or default) == "male" else female
    if intensity >= 7:
        singer += ", the voice breaking into raw, crying intensity at the peak"
    elif intensity <= 3:
        singer += ", held back and tender, almost whispered at times"
    return singer


VOICE_WORDS: dict[str, str] = {"female": "warm female", "male": "warm male"}

# Tempo range per style (some styles sound wrong outside it).
STYLE_BPM: dict[str, tuple[int, int]] = {
    "piano": (56, 112),
    "lofi": (68, 90),
    "acoustic": (64, 118),
    "orchestral": (56, 120),
    "ambient": (56, 80),
    "synth": (80, 124),
    "jazz": (60, 116),
    "pop": (70, 128),
    "rock": (70, 140),
    "blues": (56, 100),
    "folk": (64, 120),
    "rnb": (60, 100),
    "hiphop": (70, 98),
    "latin": (80, 130),
    "balkan": (90, 150),
    "romanian": (60, 140),
    "lautareasca_rece": (50, 84),
    "lautareasca": (100, 160),
    "oriental": (80, 124),
    "doina": (48, 72),
    "hora": (100, 144),
}

ERA_FEEL: dict[str, str] = {
    "1960s": "warm vintage 1960s recording feel",
    "1970s": "warm analog 1970s recording feel",
    "1980s": "1980s production feel, gated reverb",
    "1990s": "1990s production feel",
    "2000s": "2000s production feel",
    "2010s": "modern clean production",
    "2020s": "modern clean production",
}

# Default style when the listener hasn't chosen one: from their era.
ERA_STYLE: dict[str, str] = {
    "1960s": "jazz",
    "1970s": "acoustic",
    "1980s": "synth",
    "1990s": "lofi",
    "2000s": "acoustic",
    "2010s": "piano",
    "2020s": "lofi",
}
DEFAULT_STYLE = "piano"

# Lautari modes (makam-like): the augmented second is the sound of this music.
# Named by their notes: measured classics sit close to Western pitches, and models know notes.
MAKAM_KEYS = (
    "D Phrygian dominant (D Eb F# G A Bb C)",
    "A Phrygian dominant (A Bb C# D E F G)",
    "E Phrygian dominant (E F G# A B C D)",
    "G minor with a raised fourth (G A Bb C# D Eb F#)",
)
MINOR_KEYS = ("A minor", "D minor", "E minor", "B minor", "F sharp minor", "C minor")
MAJOR_KEYS = ("C major", "G major", "D major", "F major", "B flat major", "E flat major")
MODAL_KEYS = ("D dorian", "A dorian", "E dorian", "G mixolydian")


def default_style(era: str | None, last_used: str | None = None) -> str:
    if last_used in STYLE_SOUND:
        return last_used
    return ERA_STYLE.get(era or "", DEFAULT_STYLE)


@dataclass(frozen=True)
class Recipe:
    """Everything the music model is told. Change make_recipe() to change the music."""

    style: str
    vibe: str  # the opening's vibe
    landing_vibe: str
    bpm: int
    key: str
    opening: str
    middle: str
    ending: str
    era_feel: str | None = None
    duration_s: int = 60
    extras: tuple[str, ...] = field(default_factory=tuple)
    voice: str | None = None  # female / male, for a song with words; None = any
    intensity: int = 5  # the message's intensity, 0..10 (shapes the singer)

    def prompt(self) -> str:
        return self.description(sung=False)

    def description(self, sung: bool = False) -> str:
        """The music in fixed words. sung=True describes a song with a soft lead
        vocal (the lyrics are added separately, see lyrics.py)."""
        if sung and self.style in STYLE_VOCAL:
            singer = style_vocal(self.style, self.voice, self.intensity)
            kind = f"{self.style_name[0].upper() + self.style_name[1:]} song sung by {singer}"
        elif sung:
            vocal = VOICE_WORDS.get(self.voice or "", "soft, warm")
            if self.style in LOUD_STYLES:
                vocal = VOICE_WORDS.get(self.voice or "", "warm")
                kind = f"{self.style_name[0].upper() + self.style_name[1:]} song with a {vocal} lead vocal"
            else:
                kind = f"Gentle {self.style_name} song with a {vocal} lead vocal"
        else:
            kind = f"Instrumental {self.style_name} piece"
        parts = [
            f"{kind}, {STYLE_SOUND[self.style]}.",
            f"{self.key}, {self.bpm} BPM.",
            f"Opens {self.opening}, {self.middle}, then {self.ending}.",
        ]
        if self.era_feel:
            parts.append(self.era_feel[0].upper() + self.era_feel[1:] + ".")
        parts.extend(self.extras)
        if sung and self.style in LAUTAR_STYLES:
            parts.append(TARAF_RECORD)
        if not sung:
            parts.append("No vocals, no lyrics.")
        return " ".join(parts)

    @property
    def style_name(self) -> str:
        return STYLE_NAMES.get(self.style, self.style)

    def describe(self) -> str:
        """Short line for the app, e.g. 'ache to balance, piano, 72 BPM'."""
        path = self.vibe if self.vibe == self.landing_vibe else f"{self.vibe} to {self.landing_vibe}"
        return f"{path.capitalize()} · {STYLE_LABELS.get(self.style, self.style_name)} · {self.bpm} BPM"


def _pick(options: tuple[str, ...], *numbers: float) -> str:
    """Stable choice from a list: the same numbers always give the same key."""
    digest = hashlib.sha256(",".join(f"{n:.2f}" for n in numbers).encode()).digest()
    return options[digest[0] % len(options)]


def _energy_words(arousal: float) -> str:
    if arousal > 0.6:
        return "with intense, surging energy"
    if arousal > 0.2:
        return "with building energy"
    if arousal > -0.3:
        return "at a gentle, flowing pace"
    return "slow and sparse"


def style_for_mood(wave: MessageWave) -> str:
    """The "Any" style: one that fits the message's opening mood, the same each time."""
    start = wave.start
    vibe, _ = vibe_profile(start.valence, start.arousal)
    return _pick(MOOD_STYLES.get(vibe, MOOD_STYLES["balance"]), start.valence, start.arousal, float(wave.intensity))


def _pace_range(lo: int, hi: int, pace: str | None) -> tuple[int, int]:
    """The listener's pace narrows the style's tempo range to its slow, middle or fast third."""
    third = (hi - lo) / 3
    if pace == "slow":
        return lo, round(lo + third)
    if pace == "medium":
        return round(lo + third), round(lo + 2 * third)
    if pace == "fast":
        return round(lo + 2 * third), hi
    return lo, hi


def make_recipe(
    wave: MessageWave,
    style: str,
    *,
    era: str | None = None,
    duration_s: int = 60,
    pace: str | None = None,
) -> Recipe:
    """The default mapping from a wave to music (replace freely; see module doc).

    tempo    the opening's arousal, mapped into the style's tempo range
             (narrowed to its slow, middle or fast third when a pace is chosen;
             style "any" picks one that fits the opening mood)
    key      valence: minor below -0.15, major above 0.25, a mode in between
    journey  opening mood -> peak energy -> landing mood, in words
    """
    if style == "any":
        style = style_for_mood(wave)
    if style not in STYLE_SOUND:
        style = DEFAULT_STYLE
    start, peak, end = wave.start, wave.peak, wave.end
    open_vibe, _ = vibe_profile(start.valence, start.arousal)
    land_vibe, _ = vibe_profile(end.valence, end.arousal)

    lo, hi = _pace_range(*STYLE_BPM[style], pace)
    bpm = round(lo + (hi - lo) * (start.arousal + 1) / 2)

    v = start.valence
    keys = MINOR_KEYS if v < -0.15 else MAJOR_KEYS if v > 0.25 else MODAL_KEYS
    if style in LAUTAR_STYLES or style == "doina":
        keys = MAKAM_KEYS
    key = _pick(keys, start.valence, start.arousal, float(wave.intensity))

    opening = f"{MOOD_WORDS[open_vibe]}, {_energy_words(start.arousal)}"
    rise = peak.arousal - start.arousal
    if wave.intensity >= 7:
        middle = "rises into a strong, emotional climax"
    elif rise > 0.2:
        middle = "swells gradually"
    else:
        middle = "holds its feeling"
    ending = f"resolves into a {MOOD_WORDS[land_vibe].replace(' and ', ', ')} ending, {_energy_words(end.arousal)}"
    if style == "lautareasca_rece":
        # A table song doesn't resolve into calm: it softens and ends on a long held, ornamented note.
        ending = "softens and ends on one long, ornamented held note, still aching"

    return Recipe(
        style=style,
        vibe=open_vibe,
        landing_vibe=land_vibe,
        bpm=bpm,
        key=key,
        opening=opening,
        middle=middle,
        ending=ending,
        # The lautari styles carry their own old-record sound (TARAF_RECORD).
        era_feel=None if style in LAUTAR_STYLES else ERA_FEEL.get(era or ""),
        duration_s=max(10, min(190, duration_s)),
        intensity=wave.intensity,
    )


if __name__ == "__main__":  # quick look at what the mapping produces
    samples = [
        (8, ["angry", "hurt"], None),
        (6, ["tired", "lonely"], None),
        (3, ["loving", "worried"], None),
        (7, ["frustrated"], "love"),
    ]
    for intensity, emotions, vibe in samples:
        for goal in ("calm", "lift"):
            w = message_wave(intensity, emotions, vibe=vibe, after_goal=goal)
            r = make_recipe(w, "piano")
            print(f"{intensity} {emotions} vibe={vibe} goal={goal}\n  {r.describe()}\n  {r.prompt()}\n")
