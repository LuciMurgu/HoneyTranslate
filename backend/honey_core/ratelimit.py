"""In-memory sliding-window rate limits.

Good for one server instance (deploy with max-instances=1). For several
instances, move the counters to Redis or Memorystore; the interface stays the same.
"""

from __future__ import annotations

import threading
import time
from collections import defaultdict, deque


class SlidingWindowLimiter:
    def __init__(self, limit: int, window_seconds: float) -> None:
        self.limit = limit
        self.window = window_seconds
        self._hits: dict[str, deque[float]] = defaultdict(deque)
        self._lock = threading.Lock()

    def hit(self, key: str, now: float | None = None) -> float:
        """Counts one request. Returns 0 if allowed, else seconds until a slot frees up."""
        now = time.monotonic() if now is None else now
        with self._lock:
            q = self._hits[key]
            while q and now - q[0] >= self.window:
                q.popleft()
            if len(q) >= self.limit:
                return max(1.0, self.window - (now - q[0]))
            q.append(now)
            if len(self._hits) > 50_000:  # bound memory: drop idle keys
                for k in [k for k, v in self._hits.items() if not v]:
                    del self._hits[k]
            return 0.0

    def refund(self, key: str) -> None:
        """Takes back the latest hit, for work that failed without costing anything."""
        with self._lock:
            q = self._hits.get(key)
            if q:
                q.pop()

    def reset(self) -> None:
        with self._lock:
            self._hits.clear()
