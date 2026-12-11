"""Run the summarizer on synthetic sample conversations and check its behaviour.

Checks per sample: no advice in output (before the guardrail), intensity in the
expected band, safety flag as expected, output language. Costs real API tokens.

Usage:  python -m evals.run_eval            (from the backend/ folder)
"""

from __future__ import annotations

import json
import sys
from pathlib import Path

from honey_core import Message, Summarizer, SummaryRequest
from honey_core.guardrails import contains_advice

HERE = Path(__file__).parent


def main() -> int:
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
