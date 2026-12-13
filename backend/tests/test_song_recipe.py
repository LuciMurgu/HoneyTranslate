import base64

import httpx
import pytest

from honey_core.schema import ReaderState
from honey_core.song_maker import GeneratedAudio, SongComposer, SongRefused, SongUnavailable, StableAudio
from honey_core.song_recipe import (
    EMOTION_POINTS,
    MOOD_WORDS,
    STYLE_SOUND,
    STYLE_BPM,
    default_style,
    emotion_point,
    make_recipe,
    message_wave,
)


def test_angry_message_starts_hot_and_lands_calm():
    w = message_wave(9, ["angry", "hurt"], after_goal="calm")
    assert w.start.arousal > 0.5 and w.start.valence < 0
    assert w.peak.arousal >= w.start.arousal
    assert w.end.arousal < 0  # lands settled
    r = make_recipe(w, "piano")
    assert r.vibe == "heat" and r.landing_vibe == "balance"
    assert "minor" in r.key


def test_vibe_choice_leads():
    w = message_wave(5, ["frustrated"], vibe="love")
    assert make_recipe(w, "acoustic").vibe == "love"


def test_reader_state_moves_landing_halfway():
    plain = message_wave(5, ["sad"], after_goal="calm")
    tense = message_wave(5, ["sad"], after_goal="calm", reader_state=ReaderState(valence=-0.6, arousal=0.8))
    assert tense.end.arousal > plain.end.arousal


def test_unknown_words_fall_back_to_numbers():
    assert emotion_point(["zzz"]) is None
    w = message_wave(2, ["zzz"], song_point=(0.6, 0.1))
    assert w.start.valence > 0.3


def test_romanian_words_known():
    assert emotion_point(["supărată"]) == EMOTION_POINTS["supărată"]


def test_prompt_uses_fixed_words_only():
    w = message_wave(7, ["betrayed", "Ana said I'm a liar"], vibe="ache", after_goal="lift")
    p = make_recipe(w, "lofi", era="1990s").prompt()
    assert "Ana" not in p and "liar" not in p and "betrayed" not in p
    assert "No vocals" in p and "lo-fi" in p and "BPM" in p


def test_tempo_stays_in_style_range():
    for style in STYLE_SOUND:
        for intensity in (0, 10):
            r = make_recipe(message_wave(intensity, ["furious"]), style)
            lo, hi = STYLE_BPM[style]
            assert 45 <= lo <= r.bpm <= hi <= 160


def test_unknown_style_falls_back():
    assert make_recipe(message_wave(3, []), "polka").style == "piano"


def test_default_style_from_era_or_last_choice():
    assert default_style("1980s") == "synth"
    assert default_style("1980s", last_used="jazz") == "jazz"
    assert default_style(None) == "piano"


def test_same_numbers_same_key():
    a = make_recipe(message_wave(6, ["hurt"]), "piano")
    b = make_recipe(message_wave(6, ["hurt"]), "piano")
    assert a.key == b.key


def test_custom_recipe_function_plugs_in():
    seen = {}

    class Fake:
        def generate(self, prompt, duration_s):
            seen["prompt"] = prompt
            return GeneratedAudio(b"ID3", "audio/mpeg", 1, "fake")

    def my_recipe(wave, style, *, era=None, duration_s=60):
        r = make_recipe(wave, style, era=era, duration_s=duration_s)
        return r.__class__(**{**r.__dict__, "extras": ("Gentle 1/f tempo drift.",)})

    song = SongComposer(Fake(), recipe=my_recipe, duration_s=30).compose(message_wave(4, ["calm"]), "ambient")
    assert "1/f" in seen["prompt"] and song.recipe.duration_s == 30
    assert base64.b64decode(song.audio_b64) == b"ID3"


def stable(status, content=b"ID3mp3", headers=None, calls=None):
    def handler(request: httpx.Request) -> httpx.Response:
        if calls is not None:
            calls.append(request)
        return httpx.Response(status, content=content, headers=headers or {"content-type": "audio/mpeg", "seed": "42"})

    return StableAudio("sk-test", client=httpx.Client(transport=httpx.MockTransport(handler)))


def test_stable_audio_request_shape():
    calls = []
    out = stable(200, calls=calls).generate("Instrumental piano piece.", 60)
    assert out.audio == b"ID3mp3" and out.seed == 42 and out.mime == "audio/mpeg"
    req = calls[0]
    assert req.headers["authorization"] == "Bearer sk-test"
    assert req.headers["content-type"].startswith("multipart/form-data")
    body = req.content.decode(errors="ignore")
    assert "stable-audio-2.5" in body and "Instrumental piano piece." in body and 'name="duration"' in body


def test_stable_audio_errors():
    with pytest.raises(SongRefused):
        stable(403, content=b'{"name":"content_moderation"}').generate("x", 10)
    with pytest.raises(SongUnavailable):
        stable(500, content=b"{}").generate("x", 10)


def test_the_summarys_own_reading_leads_the_wave():
    from honey_core.song_recipe import message_wave

    # The message's own valence/arousal wins over the emotion words and the song.
    w = message_wave(5, ["angry"], song_point=(0.6, 0.1), message_point=(-0.6, -0.2))
    assert w.start.valence == -0.6
    # Without it, the words lead as before.
    assert message_wave(5, ["angry"], song_point=(0.6, 0.1)).start.valence == -0.7


def test_romanian_emotion_nouns_are_placed_like_their_adjectives():
    from honey_core.song_recipe import emotion_point

    for noun, adjective in [("tristețe", "tristă"), ("furie", "furios"), ("teamă", "speriat"),
                            ("bucurie", "fericit"), ("îngrijorare", "îngrijorat"), ("singurătate", "singur")]:
        n, a = emotion_point([noun]), emotion_point([adjective])
        assert n is not None and abs(n[0] - a[0]) < 0.15 and abs(n[1] - a[1]) < 0.15, noun


def test_any_style_follows_the_mood_and_is_stable():
    from honey_core.song_recipe import MOOD_STYLES

    hot = message_wave(9, ["furious"])
    r = make_recipe(hot, "any")
    assert r.style in MOOD_STYLES["heat"]
    assert make_recipe(hot, "any").style == r.style
    sad = message_wave(4, ["sad", "lonely"])
    assert make_recipe(sad, "any").style in MOOD_STYLES["ache"]


def test_every_style_has_sound_and_tempo():
    from honey_core.song_recipe import STYLE_BPM, STYLES

    for style in STYLES:
        if style == "any":
            continue
        assert style in STYLE_SOUND and style in STYLE_BPM
        r = make_recipe(message_wave(5, []), style)
        assert r.style == style and "No vocals" in r.prompt()


def test_pace_narrows_tempo():
    w = message_wave(5, ["hurt"])
    slow = make_recipe(w, "rock", pace="slow").bpm
    medium = make_recipe(w, "rock", pace="medium").bpm
    fast = make_recipe(w, "rock", pace="fast").bpm
    assert slow < medium < fast
    for intensity in (0, 10):
        assert make_recipe(message_wave(intensity, ["furious"]), "rock", pace="slow").bpm <= 94


def test_voice_in_sung_description():
    from dataclasses import replace

    r = make_recipe(message_wave(5, []), "rock")
    assert "warm male lead vocal" in replace(r, voice="male").description(sung=True)
    assert not replace(r, voice="male").description(sung=True).startswith("Gentle")
    p = make_recipe(message_wave(5, []), "piano")
    assert "warm female lead vocal" in replace(p, voice="female").description(sung=True)
    assert "soft, warm lead vocal" in p.description(sung=True)
    assert make_recipe(message_wave(5, []), "romanian").describe().endswith("BPM")
    assert "Romanian folk" in make_recipe(message_wave(5, []), "romanian").describe()


def test_romanian_styles():
    from dataclasses import replace

    r = make_recipe(message_wave(6, ["hurt"]), "lautareasca_rece")
    assert "lăutărească la rece" in r.describe() and 50 <= r.bpm <= 84
    assert "slow table song" in r.prompt() and "No vocals" in r.prompt()
    sung = replace(r, voice="male").description(sung=True)
    assert sung.startswith("Romanian lautareasca la rece song sung by an old-school male Romani lautar voice")
    # "Any" voice: la rece defaults to the man's voice; a woman's when chosen.
    assert "old-school male Romani lautar voice" in r.description(sung=True)
    assert "smoky, powerful alto" in replace(r, voice="female").description(sung=True)
    assert "taraf record" in sung and "taraf record" not in r.prompt()
    assert "crying intensity" in make_recipe(message_wave(9, ["hurt"]), "lautareasca_rece").description(sung=True)
    # No artist names ever: only musical words.
    assert sung.isascii()
    assert make_recipe(message_wave(6, []), "oriental").description(sung=True).startswith("Balkan oriental song sung by")
    # The prompt itself stays plain ASCII (Stable Audio takes English prompts).
    for style in ("lautareasca_rece", "lautareasca", "oriental", "doina", "hora"):
        assert make_recipe(message_wave(5, []), style).prompt().isascii()


def test_lautareasca_uses_makam_and_taraf_words():
    r = make_recipe(message_wave(6, ["hurt"], after_goal="calm"), "lautareasca_rece")
    assert "Phrygian dominant" in r.key or "raised fourth" in r.key
    assert "strict, steady slow pulse" in r.prompt() and "taqsim" not in r.prompt()
    assert "tiitura" in r.prompt() and "no synths" in r.prompt()
    assert "long, ornamented held note" in r.prompt()
