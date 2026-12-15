"""Per-artist medians of the features that matter for lautar style, plus our takes, as markdown."""
import json
import sys
from collections import defaultdict

import numpy as np

feats = {r["file"]: r for r in json.load(open(sys.argv[1]))}
resolved = json.load(open(sys.argv[2]))
group = {r["file"]: r["group"] for r in resolved}
for f in feats:
    if f.startswith("french-song"):
        group[f] = "OURS " + f.replace("french-song-", "").rsplit(".", 1)[0]
KEYS = ["tempo_bpm", "onset_rate", "pulse_clarity", "tempo_drift", "lufs", "lra_lu", "crest_db", "spectral_centroid_hz",
        "rolloff_hz", "low_share", "bass_share", "side_mid_db", "stem_vocals", "stem_bass", "stem_drums", "stem_other",
        "stems_active_mean", "voiced_share", "pitch_range_st", "ornaments_per_s", "glide_share", "vibrato_share",
        "vibrato_rate_hz", "vibrato_extent_cents", "oriental_margin", "other_oriental_margin", "chroma_entropy",
        "dfa_env", "higuchi_env"]
by = defaultdict(list)
for f, r in feats.items():
    if "error" not in r and f in group:
        by[group[f]].append(r)
keys = [k for k in KEYS if any(k in r for rs in by.values() for r in rs)]
extra = sorted({k for rs in by.values() for r in rs for k, v in r.items() if isinstance(v, (int, float)) and k not in keys})
out = ["# Four lautari vs our French takes (30 s windows, medians)", "", "## Tracks", ""]
out += [f"- {r['group']}: {r['artist']} - {r['title']} ({r.get('year')})" for r in resolved]
names = sorted(by)
for ks, title in ((keys, "Key features"), (extra, "Other numeric features")):
    out += ["", f"## {title}", "", "| feature | " + " | ".join(f"{n} (n={len(by[n])})" for n in names) + " |",
            "|---|" + "---|" * len(names)]
    for k in ks:
        row = []
        for n in names:
            v = [r[k] for r in by[n] if isinstance(r.get(k), (int, float)) and np.isfinite(r[k])]
            row.append(f"{np.median(v):.3g}" if v else "-")
        out.append(f"| {k} | " + " | ".join(row) + " |")
out += ["", "## Modes (best scale per track)", ""]
for n in names:
    out.append(f"- {n}: " + ", ".join(f"{r.get('mode_best')}/{r.get('other_mode_best')}" for r in by[n]))
out += ["", "## Top sound tags (PANNs, mean over tracks)", ""]
for n in names:
    acc = defaultdict(list)
    for r in by[n]:
        for t, s in (r.get("tags") or {}).items():
            acc[t].append(s)
    top = sorted(((np.mean(v), t) for t, v in acc.items()), reverse=True)[:12]
    out.append(f"- {n}: " + ", ".join(f"{t} {s:.2f}" for s, t in top))
open(sys.argv[3], "w").write("\n".join(out) + "\n")
print("\n".join(out))
