import pytest

from honey_core.auth import InstallTokens, InvalidToken
from honey_core.ratelimit import SlidingWindowLimiter

SECRET = "x" * 40


def test_token_roundtrip():
    tokens = InstallTokens(SECRET)
    install_id, token = tokens.issue()
    assert tokens.verify(token) == install_id


def test_tampered_or_foreign_tokens_rejected():
    tokens = InstallTokens(SECRET)
    install_id, token = tokens.issue()
    with pytest.raises(InvalidToken):
        tokens.verify(token.replace(install_id, "someone-else"))
    with pytest.raises(InvalidToken):
        InstallTokens("y" * 40).verify(token)
    with pytest.raises(InvalidToken):
        tokens.verify("garbage")


def test_expired_token_rejected():
    tokens = InstallTokens(SECRET, max_age_days=1)
    _, token = tokens.issue(now=0)
    with pytest.raises(InvalidToken):
        tokens.verify(token, now=2 * 86_400)


def test_short_secret_refused():
    with pytest.raises(ValueError):
        InstallTokens("short")


def test_sliding_window():
    lim = SlidingWindowLimiter(limit=2, window_seconds=10)
    assert lim.hit("a", now=0) == 0
    assert lim.hit("a", now=1) == 0
    wait = lim.hit("a", now=2)
    assert 7 <= wait <= 8
    assert lim.hit("b", now=2) == 0  # other installs unaffected
    assert lim.hit("a", now=10.5) == 0  # first hit has expired
