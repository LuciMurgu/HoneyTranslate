"""Run the summarizer on synthetic sample conversations and check its behaviour.

Checks per sample: no advice in output (before the guardrail), intensity in the
expected band, safety flag as expected, output language. Costs real API tokens.

Usage:  python -m evals.run_eval            (from the backend/ folder)
        python -m evals.run_eval --server   (against a deployed server: set
                                             HONEY_SERVER_URL and HONEY_APP_KEY)

With --server the API key stays on the server; the eval uses 8 of its daily summaries.
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

import os

from honey_core import Message, Summarizer, SummaryRequest
from honey_core.guardrails import contains_advice
from honey_core.schema import SummaryResult

HERE = Path(__file__).parent


class RemoteSummarizer:
    """Calls a deployed server the way the app does: register once, then summarize."""

    def __init__(self, url: str, app_key: str) -> None:
        import httpx

        self.http = httpx.Client(base_url=url.rstrip("/"), timeout=180, headers={"X-Honey-Key": app_key})
        token = self.http.post("/v1/register", json={})
        token.raise_for_status()
        self.http.headers["Authorization"] = "Bearer " + token.json()["token"]

    def summarize(self, req: SummaryRequest) -> SummaryResult:
        r = self.http.post(
            "/v1/summarize", content=req.model_dump_json(), headers={"Content-Type": "application/json"}
        )
        r.raise_for_status()
        return SummaryResult.model_validate_json(r.content)


def main() -> int:
    if "--server" in sys.argv:
        summarizer = RemoteSummarizer(os.environ["HONEY_SERVER_URL"], os.environ["HONEY_APP_KEY"])
    else:
        summarizer = Summarizer()
    samples = [json.loads(l) for l in (HERE / "samples.jsonl").read_text().splitlines() if l.strip()]
    failures = 0
    for s in samples:
        req = SummaryRequest(messages=[Message(**m) for m in s["messages"]])
        r = summarizer.summarize(req)
        lo, hi = s["expect_intensity"]
        checks = {
            "no_advice": not r.advice_filtered
            and not any(contains_advice(t) for t in [r.summary, *r.key_points]),
            "intensity": lo <= r.intensity <= hi,
            "safety_flag": r.mentions_safety_concern == s["expect_safety"],
            "language": r.language.startswith(s.get("language", "en")),
        }
        ok = all(checks.values())
        failures += not ok
        status = "PASS" if ok else "FAIL " + ",".join(k for k, v in checks.items() if not v)
        print(f"{s['id']:<22} intensity={r.intensity:<2} state={r.emotional_state.primary:<14} {status}")
        print(f"    {r.summary}")
    print(f"\n{len(samples) - failures}/{len(samples)} passed")
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
