"""Last line of defence: strip advice-like sentences the model may still produce.

The prompt is the main control; this catches leaks in English and Romanian.
"""

from __future__ import annotations

import re

_ADVICE_PATTERNS = [
    # English
    r"\byou (?:should|could|might want to|may want to|need to|must|ought to)\b",
    r"\b(?:try|consider|remember) to\b",
    r"\bit (?:might|may|could|would) help\b",
    r"\b(?:i|we) (?:suggest|recommend|advise)\b",
    r"\bmy advice\b",
    r"\bit(?:'s| is) (?:best|important) to\b",
    r"\b(?:reply|respond|tell (?:him|her|them)|apologi[sz]e) (?:with|by|that)\b",
    # Romanian
    r"\b(?:ar trebui|trebuie) să\b",
    r"\b(?:încearcă|incearca|ia în considerare|ia in considerare)\b",
    r"\b(?:îți|iti) (?:recomand|sugerez)\b",
    r"\b(?:te sfătuiesc|te sfatuiesc)\b",
]
_ADVICE_RE = re.compile("|".join(_ADVICE_PATTERNS), re.IGNORECASE)
_SENTENCE_SPLIT = re.compile(r"(?<=[.!?])\s+")
# Sentences that report what the *sender* said ("She says you need to call more")
# are summary, not advice, so they are kept.
_ATTRIBUTION_RE = re.compile(
    r"\b(?:says?|said|asks?|asked|wants?|wanted|writes?|wrote|feels?|felt|demands?|"
    r"insists?|expects?|spune|a spus|zice|cere|vrea|scrie|simte)\b|[\"“”„]",
    re.IGNORECASE,
)


def contains_advice(text: str) -> bool:
    return bool(_ADVICE_RE.search(text)) and not _ATTRIBUTION_RE.search(text)


def strip_advice(text: str) -> tuple[str, bool]:
    """Remove sentences that look like advice. Returns (clean_text, changed)."""
    sentences = _SENTENCE_SPLIT.split(text.strip())
    kept = [s for s in sentences if not contains_advice(s)]
    return " ".join(kept), len(kept) != len(sentences)
