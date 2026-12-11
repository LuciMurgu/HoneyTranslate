"""Last line of defence: strip advice-like sentences the model may still produce.

The prompt is the main control; this catches leaks in English and Romanian.
"""

from __future__ import annotations

import re

_ADVICE_PATTERNS = [
    # English
    r"\byou(?:'d| would)? (?:should|could|might want to|may want to|need to|must|ought to|had better|better)\b",
    r"\b(?:try|consider|remember|make sure|don't forget) (?:to\b|that\b|\w+ing\b)",
    r"\bit (?:might|may|could|would) (?:help|be (?:a good idea|wise|best|better|good))\b",
    r"\b(?:i|we) (?:suggest|recommend|advise)\b",
    r"\bmy advice\b",
    r"\bwhy not\b",
    r"\bit(?:'s| is) (?:best|important|a good idea|wise) to\b",
    r"\b(?:reply|respond|tell (?:him|her|them)|apologi[sz]e) (?:with|by|that)\b",
    # Romanian
    r"\b(?:ar trebui|trebuie) să\b",
    r"\b(?:ai putea|poți|poti) să\b",
    r"\b(?:ar fi bine|e bine|este bine) să\b",
    r"\b(?:încearcă|incearca|ia în considerare|ia in considerare)\b",
    r"\b(?:îți|iti) (?:recomand|sugerez)\b",
    r"\b(?:te sfătuiesc|te sfatuiesc)\b",
]
_ADVICE_RE = re.compile("|".join(_ADVICE_PATTERNS), re.IGNORECASE)
# Split on sentence ends and on semicolons, so "She is hurt; you should call" is
# judged clause by clause.
_SENTENCE_SPLIT = re.compile(r"(?<=[.!?;])\s+")
# Reporting what the *sender* said ("She says you need to call more") is summary,
# not advice. Only speech/request verbs count, and only when they come before the
# advice phrase. Emotion verbs ("feels") do not excuse advice that follows them.
_ATTRIBUTION_RE = re.compile(
    r"\b(?:says?|said|asks?|asked|wants?|wanted|writes?|wrote|demands?|demanded|"
    r"insists?|insisted|expects?|expected|tells you|told you|"
    r"spune|a spus|zice|a zis|cere|a cerut|vrea|scrie|a scris)\b|[\"“„]",
    re.IGNORECASE,
)


def contains_advice(text: str) -> bool:
    for m in _ADVICE_RE.finditer(text):
        if not _ATTRIBUTION_RE.search(text, 0, m.start()):
            return True
    return False


def strip_advice(text: str) -> tuple[str, bool]:
    """Remove sentences that look like advice. Returns (clean_text, changed)."""
    sentences = [s for s in _SENTENCE_SPLIT.split(text.strip()) if s]
    kept = [s for s in sentences if not contains_advice(s)]
    return " ".join(kept), len(kept) != len(sentences)
