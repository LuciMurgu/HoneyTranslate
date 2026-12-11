import httpx
import pytest
from fastapi.testclient import TestClient

from app.main import app, get_limits, get_tokens, get_video_finder
from honey_core.player import QuotaExhausted, VideoMatch, YouTubeFinder

SECRET = "s" * 40


def item(vid, title, channel):
    return {"id": {"videoId": vid}, "snippet": {"title": title, "channelTitle": channel}}


def finder_with(items, status=200, calls=None, **kw):
    def handler(request: httpx.Request) -> httpx.Response:
        if calls is not None:
            calls.append(request)
        return httpx.Response(status, json={"items": items})

    client = httpx.Client(base_url="https://yt.test", transport=httpx.MockTransport(handler))
    return YouTubeFinder("k", client=client, **kw)


def test_prefers_topic_channel_and_skips_covers():
    f = finder_with([
        item("cover000001", "Nothing Compares 2 U (cover)", "Some Singer"),
        item("live0000001", "Sinéad O'Connor - Nothing Compares 2 U (Live)", "fan uploads"),
        item("topic000001", "Nothing Compares 2 U", "Sinéad O'Connor - Topic"),
    ])
    m = f.find("Nothing Compares 2 U", "Sinead O'Connor")
    assert m == VideoMatch("topic000001", "Sinéad O'Connor - Topic")


def test_unrelated_results_give_none():
    f = finder_with([item("abcdefghijk", "Top 10 sad songs", "Lists")])
    assert f.find("Hurt", "Johnny Cash") is None


def test_rejects_malformed_ids():
    f = finder_with([item("<script>", "Johnny Cash - Hurt", "Johnny Cash")])
    assert f.find("Hurt", "Johnny Cash") is None


def test_unescapes_titles():
    f = finder_with([item("abcdefghijk", "Queen - Don&#39;t Stop Me Now (Official Video)", "Queen Official")])
    assert f.find("Don't Stop Me Now", "Queen").video_id == "abcdefghijk"


def test_cache_and_daily_budget():
    calls = []
    f = finder_with([item("abcdefghijk", "Johnny Cash - Hurt", "Johnny Cash")], calls=calls, daily_searches=1)
    assert f.find("Hurt", "Johnny Cash")
    assert f.find("hurt", "johnny cash")  # cached, no second search
    assert len(calls) == 1
    with pytest.raises(QuotaExhausted):
        f.find("Jolene", "Dolly Parton")


def test_quota_error_pauses_lookups():
    calls = []
    f = finder_with([], status=403, calls=calls, daily_searches=50)
    with pytest.raises(QuotaExhausted):
        f.find("Hurt", "Johnny Cash")
    with pytest.raises(QuotaExhausted):
        f.find("Jolene", "Dolly Parton")
    assert len(calls) == 1


# --- endpoint ---------------------------------------------------------------

client = TestClient(app)


class FakeFinder:
    def __init__(self, result=None, exc=None):
        self.result, self.exc, self.seen = result, exc, []

    def find(self, title, artist):
        self.seen.append((title, artist))
        if self.exc:
            raise self.exc
        return self.result


@pytest.fixture
def headers(monkeypatch):
    monkeypatch.setenv("HONEY_TOKEN_SECRET", SECRET)
    monkeypatch.setenv("HONEY_APP_KEY", "secret")
    get_tokens.cache_clear()
    get_limits.cache_clear()
    token = client.post("/v1/register", headers={"X-Honey-Key": "secret"}).json()["token"]
    yield {"X-Honey-Key": "secret", "Authorization": f"Bearer {token}"}
    app.dependency_overrides.pop(get_video_finder, None)
    get_tokens.cache_clear()
    get_limits.cache_clear()


SONG = {"title": "Hurt", "artist": "Johnny Cash"}


def test_play_needs_install_token(headers):
    assert client.post("/v1/play", json=SONG, headers={"X-Honey-Key": "secret"}).status_code == 401


def test_play_found(headers):
    fake = FakeFinder(VideoMatch("abcdefghijk", "Johnny Cash"))
    app.dependency_overrides[get_video_finder] = lambda: fake
    r = client.post("/v1/play", json=SONG, headers=headers)
    assert r.json() == {"provider": "youtube", "video_id": "abcdefghijk", "reason": "found"}
    assert fake.seen == [("Hurt", "Johnny Cash")]


def test_play_without_key_or_quota_is_unavailable(headers):
    app.dependency_overrides[get_video_finder] = lambda: None
    assert client.post("/v1/play", json=SONG, headers=headers).json()["reason"] == "unavailable"
    app.dependency_overrides[get_video_finder] = lambda: FakeFinder(exc=QuotaExhausted())
    assert client.post("/v1/play", json=SONG, headers=headers).json()["reason"] == "unavailable"


def test_play_not_found(headers):
    app.dependency_overrides[get_video_finder] = lambda: FakeFinder(None)
    r = client.post("/v1/play", json=SONG, headers=headers).json()
    assert r["video_id"] is None and r["reason"] == "not_found"


def test_play_rate_limited(headers, monkeypatch):
    monkeypatch.setenv("HONEY_PLAYS_PER_DAY", "1")
    get_limits.cache_clear()
    app.dependency_overrides[get_video_finder] = lambda: FakeFinder(None)
    assert client.post("/v1/play", json=SONG, headers=headers).status_code == 200
    assert client.post("/v1/play", json=SONG, headers=headers).status_code == 429
