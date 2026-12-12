import base64
from types import SimpleNamespace

from fastapi.testclient import TestClient

from app.main import app, get_summarizer
from honey_core import Summarizer
from honey_core.screenshots import Transcript, TranscribedMessage
from tests.fakes import make_output
from tests.test_api import auth, fresh_server  # noqa: F401  (fixture)

IMG = {"media_type": "image/jpeg", "data": base64.b64encode(b"\xff\xd8" + b"x" * 300).decode()}


class TwoStepClient:
    """Answers the transcription call with [transcript] and the summary call with a summary."""

    def __init__(self, transcript):
        self.calls = []
        self.transcript = transcript
        self.beta = SimpleNamespace(messages=SimpleNamespace(parse=self._parse))

    def _parse(self, **kw):
        self.calls.append(kw)
        out = self.transcript if kw["output_format"] is Transcript else make_output()
        return SimpleNamespace(stop_reason="end_turn", parsed_output=out, model="claude-opus-5-5")


_before = app.dependency_overrides.get(get_summarizer)


def restore():
    if _before is None:
        app.dependency_overrides.pop(get_summarizer, None)
    else:
        app.dependency_overrides[get_summarizer] = _before


def use(transcript):
    fake = TwoStepClient(transcript)
    app.dependency_overrides[get_summarizer] = lambda: Summarizer(client=fake)
    return fake


def chat(**kw):
    base = dict(chat_name="Ana", is_group=False, readable=True, messages=[
        TranscribedMessage(sender="them", text="You forgot again."),
        TranscribedMessage(sender="me", text="Sorry"),
        TranscribedMessage(sender="them", text="It's always like this."),
    ])
    base.update(kw)
    return Transcript(**base)


def test_screenshots_are_read_then_summarized(monkeypatch):
    fake = use(chat())
    try:
        r = TestClient(app).post("/v1/summarize/screenshots", json={"images": [IMG, IMG]}, headers=auth(monkeypatch))
        assert r.status_code == 200, r.text
        body = r.json()
        assert body["sender_name"] == "Ana"
        assert body["message_count"] == 3
        assert "summary" in body["result"]
        assert "You forgot" not in r.text  # the transcript is never sent back
        first = fake.calls[0]["messages"][0]["content"]
        assert [c["type"] for c in first] == ["image", "image", "text"]
        # The summary call got the transcribed conversation, not the images.
        assert "You forgot again." in fake.calls[1]["messages"][0]["content"]
    finally:
        restore()


def test_media_type_defaults_to_jpeg(monkeypatch):
    # App builds up to 0.1.4 left media_type out of the JSON; those requests must still work.
    fake = use(chat())
    try:
        r = TestClient(app).post(
            "/v1/summarize/screenshots", json={"images": [{"data": IMG["data"]}]}, headers=auth(monkeypatch)
        )
        assert r.status_code == 200, r.text
        assert fake.calls[0]["messages"][0]["content"][0]["source"]["media_type"] == "image/jpeg"
    finally:
        restore()


def test_group_and_unreadable_are_refused(monkeypatch):
    h = auth(monkeypatch)
    for t in (chat(is_group=True), chat(readable=False), chat(messages=[TranscribedMessage(sender="me", text="hi")])):
        use(t)
        try:
            r = TestClient(app).post("/v1/summarize/screenshots", json={"images": [IMG]}, headers=h)
            assert r.status_code == 422
        finally:
            restore()


def test_image_limits(monkeypatch):
    h = auth(monkeypatch)
    use(chat())
    try:
        c = TestClient(app)
        assert c.post("/v1/summarize/screenshots", json={"images": []}, headers=h).status_code == 422
        assert c.post("/v1/summarize/screenshots", json={"images": [IMG] * 9}, headers=h).status_code == 422
        bad = {"media_type": "image/gif", "data": IMG["data"]}
        assert c.post("/v1/summarize/screenshots", json={"images": [bad]}, headers=h).status_code == 422
    finally:
        restore()
