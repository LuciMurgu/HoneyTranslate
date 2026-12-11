from fastapi.testclient import TestClient

from app.main import app, get_summarizer
from honey_core import Summarizer
from tests.fakes import FakeClient

app.dependency_overrides[get_summarizer] = lambda: Summarizer(client=FakeClient())
client = TestClient(app)
BODY = {"messages": [{"sender": "them", "text": "Why didn't you call me back?!"}]}


def test_health():
    assert client.get("/health").json() == {"status": "ok"}


def test_summarize_ok(monkeypatch):
    monkeypatch.delenv("HONEY_APP_KEY", raising=False)
    r = client.post("/v1/summarize", json=BODY)
    assert r.status_code == 200
    data = r.json()
    assert data["is_ai_generated"] is True and "not advice" in data["disclaimer"]


def test_app_key_required_when_configured(monkeypatch):
    monkeypatch.setenv("HONEY_APP_KEY", "secret")
    assert client.post("/v1/summarize", json=BODY).status_code == 401
    ok = client.post("/v1/summarize", json=BODY, headers={"X-Honey-Key": "secret"})
    assert ok.status_code == 200


def test_rejects_empty_conversation(monkeypatch):
    monkeypatch.delenv("HONEY_APP_KEY", raising=False)
    assert client.post("/v1/summarize", json={"messages": []}).status_code == 422
