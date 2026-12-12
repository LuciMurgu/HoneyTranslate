import httpx
import pytest
from fastapi.testclient import TestClient

from app.main import app, get_limits, get_tokens, get_video_finder
from honey_core.player import QuotaExhausted, VideoMatch, YouTubeFinder

SECRET = "s" * 40


def item(vid, title, channel):
    return {"id": {"videoId": vid}, "snippet": {"title": title, "channelTitle": channel}}


def finder_with(items, status=200, calls=None, videos=None, videos_status=200, **kw):
    """videos: id -> /videos item; default = every found video plays fine."""

    def handler(request: httpx.Request) -> httpx.Response:
        if request.url.path.endswith("/videos"):
            ids = request.url.params["id"].split(",")
            if videos is None:
                found = [{"id": i, "status": {"embeddable": True, "privacyStatus": "public", "uploadStatus": "processed"}} for i in ids]
            else:
                found = [videos[i] for i in ids if i in videos]
            return httpx.Response(videos_status, json={"items": found})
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
    assert (m.video_id, m.channel) == ("topic000001", "Sinéad O'Connor - Topic")
    assert m.backups == ("live0000001",)  # a live take still beats silence


def ok(vid, **extra):
    item = {"id": vid, "status": {"embeddable": True, "privacyStatus": "public", "uploadStatus": "processed"}, "contentDetails": {}}
    for k, v in extra.items():
        item[k].update(v) if k in item else item.update({k: v})
    return item


def test_skips_videos_that_cannot_play_here_and_keeps_backups():
    found = [
        item("topic000001", "Hurt", "Johnny Cash - Topic"),
        item("vevo0000001", "Johnny Cash - Hurt (Official Video)", "JohnnyCashVEVO"),
        item("chan0000001", "Johnny Cash - Hurt", "Johnny Cash"),
        item("age00000001", "Johnny Cash - Hurt (Official)", "Johnny Cash"),
    ]
    videos = {
        "topic000001": ok("topic000001", contentDetails={"regionRestriction": {"blocked": ["RO"]}}),
        "vevo0000001": ok("vevo0000001"),
        "chan0000001": ok("chan0000001", contentDetails={"regionRestriction": {"allowed": ["RO", "DE"]}}),
        "age00000001": ok("age00000001", contentDetails={"contentRating": {"ytRating": "ytAgeRestricted"}}),
    }
    calls = []
    f = finder_with(found, videos=videos, calls=calls)
    m = f.find("Hurt", "Johnny Cash", region="RO")
    assert m.video_id == "vevo0000001"
    assert m.backups == ("chan0000001",)
    assert calls[0].url.params["regionCode"] == "RO"
    # Another country gets its own lookup.
    assert f.find("Hurt", "Johnny Cash", region="DE").video_id == "topic000001"


def test_not_embeddable_or_private_dropped():
    found = [item("aaaaaaaaaaa", "Johnny Cash - Hurt", "Johnny Cash"), item("bbbbbbbbbbb", "Johnny Cash - Hurt", "Johnny Cash")]
    videos = {"aaaaaaaaaaa": ok("aaaaaaaaaaa", status={"embeddable": False}), "bbbbbbbbbbb": ok("bbbbbbbbbbb", status={"privacyStatus": "unlisted"})}
    assert finder_with(found, videos=videos).find("Hurt", "Johnny Cash") is None


def test_video_check_failure_keeps_search_order():
    found = [item("aaaaaaaaaaa", "Johnny Cash - Hurt", "Johnny Cash")]
    m = finder_with(found, videos={}, videos_status=500).find("Hurt", "Johnny Cash")
    assert m.video_id == "aaaaaaaaaaa"


def test_bad_region_ignored():
    calls = []
    f = finder_with([item("aaaaaaaaaaa", "Johnny Cash - Hurt", "Johnny Cash")], calls=calls)
    assert f.find("Hurt", "Johnny Cash", region="ro; drop") is not None
    assert "regionCode" not in calls[0].url.params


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

    def find(self, title, artist, region=None):
        self.seen.append((title, artist) if region is None else (title, artist, region))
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
    assert r.json() == {"provider": "youtube", "video_id": "abcdefghijk", "backup_ids": [], "reason": "found"}
    assert fake.seen == [("Hurt", "Johnny Cash")]


def test_play_passes_region_and_backups(headers):
    fake = FakeFinder(VideoMatch("abcdefghijk", "Johnny Cash", ("bbbbbbbbbbb",)))
    app.dependency_overrides[get_video_finder] = lambda: fake
    r = client.post("/v1/play", json={**SONG, "region": "RO"}, headers=headers).json()
    assert r["video_id"] == "abcdefghijk" and r["backup_ids"] == ["bbbbbbbbbbb"]
    assert fake.seen == [("Hurt", "Johnny Cash", "RO")]
    assert client.post("/v1/play", json={**SONG, "region": "romania"}, headers=headers).status_code == 422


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


def test_refused_videos_are_not_offered_again():
    found = [item("aaaaaaaaaaa", "Johnny Cash - Hurt", "Johnny Cash"), item("bbbbbbbbbbb", "Johnny Cash - Hurt (Official)", "Johnny Cash")]
    calls = []
    f = finder_with(found, calls=calls)
    first = f.find("Hurt", "Johnny Cash")
    assert first.backups
    f.refused(first.video_id)
    second = f.find("Hurt", "Johnny Cash")
    assert second.video_id == first.backups[0] and first.video_id not in second.backups
    f.refused(second.video_id)
    assert f.find("Hurt", "Johnny Cash") is None
    assert len(calls) == 1  # still from the cache
    f.refused("not an id")  # ignored


def test_play_refused_endpoint(headers):
    class Rec(FakeFinder):
        def __init__(self):
            super().__init__()
            self.bad = []

        def refused(self, vid):
            self.bad.append(vid)

    rec = Rec()
    app.dependency_overrides[get_video_finder] = lambda: rec
    r = client.post("/v1/play/refused", json={"video_ids": ["abcdefghijk"], "error": 150}, headers=headers)
    assert r.status_code == 204 and rec.bad == ["abcdefghijk"]
    assert client.post("/v1/play/refused", json={"video_ids": []}, headers=headers).status_code == 422
    assert client.post("/v1/play/refused", json={"video_ids": ["abcdefghijk"]}, headers={"X-Honey-Key": "secret"}).status_code == 401
