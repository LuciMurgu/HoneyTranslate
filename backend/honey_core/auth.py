"""Per-install tokens: each app install gets its own signed, anonymous ID.

No accounts and no personal data: the token is an HMAC-signed random ID, so the
server can rate-limit and block one install without storing anything about it.
"""

from __future__ import annotations

import base64
import hashlib
import hmac
import secrets
import time

_PREFIX = "hti1"


class InvalidToken(Exception):
    pass


class InstallTokens:
    def __init__(self, secret: str, max_age_days: int = 365) -> None:
        if len(secret) < 32:
            raise ValueError("HONEY_TOKEN_SECRET must be at least 32 characters")
        self._key = secret.encode()
        self._max_age = max_age_days * 86_400

    def issue(self, now: float | None = None) -> tuple[str, str]:
        """Returns (install_id, token)."""
        install_id = secrets.token_urlsafe(16)
        issued = int(now if now is not None else time.time())
        payload = f"{install_id}.{issued}"
        return install_id, f"{_PREFIX}.{payload}.{self._sign(payload)}"

    def verify(self, token: str, now: float | None = None) -> str:
        """Returns the install ID, or raises InvalidToken."""
        try:
            prefix, install_id, issued_s, sig = token.split(".")
            issued = int(issued_s)
        except ValueError as exc:
            raise InvalidToken("malformed") from exc
        if prefix != _PREFIX:
            raise InvalidToken("unknown version")
        if not hmac.compare_digest(sig, self._sign(f"{install_id}.{issued_s}")):
            raise InvalidToken("bad signature")
        if (now if now is not None else time.time()) - issued > self._max_age:
            raise InvalidToken("expired")
        return install_id

    def _sign(self, payload: str) -> str:
        mac = hmac.new(self._key, payload.encode(), hashlib.sha256).digest()
        return base64.urlsafe_b64encode(mac[:24]).decode().rstrip("=")
