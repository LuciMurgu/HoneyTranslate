import base64
from types import SimpleNamespace

import httpx
import pytest

from honey_core.lyrics import LyricsError, LyricsOutput, LyricSection, LyricsWriter, check_lyrics, clean_phrases
from honey_core.song_maker import Lyria, SongComposer, SongRefused, sung_prompt, GeneratedAudio
from honey_core.song_recipe import make_recipe, message_wave


def test_phrases_drop_names_numbers_contacts_and_advice():
    got = clean_phrases(
        [
            "I'm just tired",
            "Ana waited all night",
            "call me at 0722 123 456",
            "write to me@x.com",
            "you should call more",
            "I'm just tired",
            "it felt like I was alone",
            "x" * 80,
        ],
        ["Ana Pop"],
    )
    assert got == ["I'm just tired", "it felt like I was alone"]


def out(*sections, lang="en"):
    return LyricsOutput(sections=[LyricSection(part=p, lines=l) for p, l in sections], language=lang)


def test_check_lyrics_removes_bad_lines():
    lyr = check_lyrics(
        out(
            ("verse", ["I waited by the door", "Ana never came", "the clock said 9", "I'm just tired"]),
            ("chorus", ["you should say sorry", "I want to matter", "I want to be seen", "[spoken] softly"]),
        ),
        ["Ana"],
    )
    text = lyr.plain()
    assert "Ana" not in text and "9" not in text and "should" not in text
    assert "(spoken) softly" in text
    assert lyr.tagged().startswith("[Verse]\n")


def test_too_little_left_fails():
    with pytest.raises(LyricsError):
        check_lyrics(out(("verse", ["Ana", "you should go"])), ["Ana"])


class FakeClaude:
    def __init__(self, output, stop="end_turn"):
        self.calls = []
        self.beta = SimpleNamespace(messages=SimpleNamespace(parse=self._parse))
        self._out, self._stop = output, stop

    def _parse(self, **kw):
        self.calls.append(kw)
        return SimpleNamespace(stop_reason=self._stop, parsed_output=self._out)


GOOD = out(("verse", ["I waited by the door", "the night went slow"]), ("chorus", ["I want to matter", "I want to be seen"]))


def test_writer_sends_summary_not_names():
    c = FakeClaude(GOOD)
    lyr = LyricsWriter(client=c).write(
        summary="She feels forgotten after tonight's plans were missed.",
        key_points=["Plans were missed"],
        phrases=["I'm just tired", "Ana says hi"],
        feelings=["hurt"],
        language="en",
        mood="Ache to balance · piano · 68 BPM",
        names=["Ana"],
    )
    user = c.calls[0]["messages"][0]["content"]
    assert "Ana" not in user and "I'm just tired" in user
    assert lyr.language == "en"


def test_writer_refusal_is_error():
    with pytest.raises(LyricsError):
        LyricsWriter(client=FakeClaude(None, stop="refusal")).write(
            summary="x", key_points=[], phrases=[], feelings=[], language="en", mood="", names=[]
        )


def lyria(status, body, calls=None):
    def handler(request):
        if calls is not None:
            calls.append(request)
        return httpx.Response(status, json=body)

    return Lyria("g-key", client=httpx.Client(transport=httpx.MockTransport(handler)))


def test_lyria_request_and_audio():
    calls = []
    body = {"steps": [{"type": "model_output", "content": [
        {"type": "text", "text": "[Verse] ..."},
        {"type": "audio", "data": base64.b64encode(b"ID3sung").decode(), "mime_type": "audio/mpeg"},
    ]}]}
    got = lyria(200, body, calls).generate("prompt here", 60)
    assert got.audio == b"ID3sung" and got.model == "lyria-3.5"
    req = calls[0]
    assert req.headers["x-goog-api-key"] == "g-key" and "Api-Revision" in req.headers
    assert b'"model":"lyria-3.5"' in req.content.replace(b" ", b"")


def test_lyria_no_audio_is_refusal():
    with pytest.raises(SongRefused):
        lyria(200, {"steps": [{"type": "model_output", "content": [{"type": "text", "text": "blocked"}]}]}).generate("p", 60)


def test_sung_prompt_has_lyrics_and_no_instrumental_words():
    lyr = check_lyrics(GOOD, [])
    p = sung_prompt(make_recipe(message_wave(6, ["hurt"]), "acoustic"), lyr)
    assert "No vocals" not in p and "Sing only the lyrics" in p and "[Chorus]" in p and "English" in p


def test_romanian_named():
    lyr = check_lyrics(out(("verse", ["Am așteptat la ușă", "noaptea a trecut încet", "vreau să contez", "vreau să fiu văzută"]), lang="ro"), [])
    assert "Romanian" in sung_prompt(make_recipe(message_wave(6, ["tristă"]), "piano"), lyr)


from honey_core.lyrics import clean_voice  # noqa: E402
from honey_core.prompt import render_conversation  # noqa: E402
from honey_core.schema import Message  # noqa: E402


def test_voice_describes_never_quotes():
    src = "I told you three times this week that tonight mattered to me"
    assert clean_voice("short, tired sentences; repeats one worry", src) == "short, tired sentences; repeats one worry"
    assert clean_voice("says tonight mattered to me a lot", src) == ""  # 3-word run copied
    assert clean_voice('quotes "tonight"', src) == ""
    assert clean_voice("writes like Ana", src, ["Ana"]) == ""


def test_phrases_requested_only_with_opt_in():
    msgs = [Message(sender="them", text="hi")]
    assert "Song phrases: not wanted" in render_conversation(msgs, None, None)
    assert "Song phrases: wanted" in render_conversation(msgs, None, None, song_words=True)


def test_writer_gets_voice_and_landing_and_caps_phrases():
    c = FakeClaude(GOOD)
    LyricsWriter(client=c).write(
        summary="s", key_points=[], phrases=["one two", "three four", "five six"], feelings=[],
        language="en", mood="m", names=[], voice="plain, short lines", landing="lift",
    )
    user = c.calls[0]["messages"][0]["content"]
    assert "plain, short lines" in user and "hopeful" in user and "five six" not in user
