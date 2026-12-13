"""Compare our songs' features with their reference group.

Usage: python compare.py refs.json features_refs.json refs_resolved.json features_ours.json OUT_DIR
Writes OUT_DIR/compare.json (per song: robust z-scores vs its group, nearest group) and
OUT_DIR/compare.md (human summary).
"""
import json
import sys
from pathlib import Path

import numpy as np

SCALARS = [
    # loudness / dynamics
    "lufs", "lra_lu", "crest_db", "plr_db", "env_db_std",
    # spectrum
    "band_sub", "band_bass", "band_lowmid", "band_presence", "band_air", "slope_db_oct",
    "centroid_hz", "flatness", "contrast_mean",  # hf_cutoff_hz left out: set by the mp3/aac codec
    # stereo
    "side_mid_db", "lr_corr",
    # rhythm / timing
    "tempo_bpm", "onset_rate", "beat_cv", "local_tempo_cv", "pulse_clarity", "microtiming_std", "ioi_cv",
    # fractal
    "dfa_env", "higuchi_env", "dfa_ioi", "dfa_f0_diff",
    # harmony / melody
    "chroma_entropy", "mix_oriental_margin", "other_oriental_margin", "f0_oriental_margin",
    "voiced_share", "ornaments_per_s", "glide_share", "vibrato_share", "vibrato_rate_hz",
    "vibrato_extent_cents", "pitch_range_st",  # intonation_dev_cents: too coarse at pYIN 10-cent bins
    # arrangement
    "stem_vocals", "stem_drums", "stem_bass", "stem_other", "stems_active_mean",
]

# feature subset that describes STYLE rather than mixing/mastering, used for nearest group
STYLE = [
    "lra_lu", "env_db_std", "band_bass", "band_lowmid", "band_presence", "slope_db_oct",
    "onset_rate", "beat_cv", "local_tempo_cv", "pulse_clarity", "microtiming_std", "ioi_cv",
    "dfa_env", "dfa_ioi", "mix_oriental_margin", "f0_oriental_margin", "ornaments_per_s",
    "glide_share", "vibrato_extent_cents", "stem_drums", "stem_bass", "stem_other", "stem_vocals",
]


def val(d, k):
    v = d.get(k)
    return float(v) if isinstance(v, (int, float)) and np.isfinite(v) else np.nan


def robust(col):
    col = np.asarray(col, float)
    col = col[np.isfinite(col)]
    if len(col) < 3:
        return np.nan, np.nan
    med = np.median(col)
    mad = 1.4826 * np.median(np.abs(col - med))
    sd = np.std(col)
    return med, max(mad, 0.5 * sd, 0.05 * abs(med), 1e-9)


def main(cfg_p, fr_p, res_p, fo_p, out_dir):
    cfg = json.loads(Path(cfg_p).read_text())
    refs = {r["file"]: r for r in json.loads(Path(fr_p).read_text()) if "error" not in r}
    meta = {r["file"]: r for r in json.loads(Path(res_p).read_text())}
    ours = {r["file"]: r for r in json.loads(Path(fo_p).read_text()) if "error" not in r}
    groups = {}
    for f, r in refs.items():
        g = meta.get(f, {}).get("group")
        if g:
            groups.setdefault(g, []).append(r)
    # global scale for STYLE distance (all refs pooled)
    pooled = {k: robust([val(r, k) for r in refs.values()]) for k in STYLE}
    cent = {g: {k: np.nanmedian([val(r, k) for r in rs]) for k in STYLE} for g, rs in groups.items()}

    def style_dist(d, g):
        z = [(val(d, k) - cent[g][k]) / pooled[k][1] for k in STYLE if np.isfinite(val(d, k)) and np.isfinite(cent[g][k])]
        return float(np.sqrt(np.mean(np.square(z)))) if z else np.nan

    report = {"groups": {g: len(rs) for g, rs in groups.items()}, "songs": {}}
    # also: how well does nearest-centroid recover the refs' own groups (leave-one-out)?
    hits = 0
    for f, r in refs.items():
        g0 = meta[f]["group"]
        best = min(groups, key=lambda g: style_dist(r, g))
        hits += best == g0
    report["ref_nearest_group_accuracy"] = hits / max(1, len(refs))
    for f, spec in cfg["ours"].items():
        if f not in ours:
            continue
        d, g = ours[f], spec["group"]
        rs = groups.get(g, [])
        zs = {}
        for k in SCALARS:
            med, sc = robust([val(r, k) for r in rs])
            x = val(d, k)
            if np.isfinite(x) and np.isfinite(med):
                zs[k] = {"ours": round(x, 4), "ref_median": round(float(med), 4), "z": round(float((x - med) / sc), 2)}
        dists = {gg: round(style_dist(d, gg), 3) for gg in groups}
        report["songs"][f] = {"label": spec["label"], "group": g, "z": zs, "style_distance": dists,
                              "nearest_group": min(dists, key=dists.get)}
    # "how lautar" score: features that separate classic lautari from modern acoustic pop
    # (|Cohen d| >= 0.8). Each feature maps the song onto the pop->lautar axis (0 = pop
    # median, 1 = lautar median); the score is the median over those features.
    la = groups.get("lautar_classic", [])
    pop = groups.get("acoustic_sung_en", []) + groups.get("acoustic_sung_ro", [])
    axis = {}
    for k in SCALARS:
        a = np.array([val(r, k) for r in la]); b = np.array([val(r, k) for r in pop])
        a, b = a[np.isfinite(a)], b[np.isfinite(b)]
        if len(a) < 5 or len(b) < 5:
            continue
        sp = np.sqrt((a.var(ddof=1) + b.var(ddof=1)) / 2) + 1e-12
        d = (np.median(a) - np.median(b)) / sp
        if abs(d) >= 0.8:
            axis[k] = {"lautar": float(np.median(a)), "pop": float(np.median(b)), "d": round(float(d), 2)}
    report["lautar_axis"] = axis

    def lautar_score(dd):
        t = [(val(dd, k) - v["pop"]) / (v["lautar"] - v["pop"]) for k, v in axis.items() if np.isfinite(val(dd, k))]
        return round(float(np.median(np.clip(t, -1, 2))), 2) if t else None

    report["lautar_score"] = {
        "ours": {f: lautar_score(ours[f]) for f in cfg["ours"] if f in ours},
        "refs": {g: [lautar_score(r) for r in rs] for g, rs in groups.items()},
    }
    out = Path(out_dir)
    out.mkdir(parents=True, exist_ok=True)
    (out / "compare.json").write_text(json.dumps(report, indent=1))
    lines = [f"# Our songs vs reference groups\n", f"Reference groups: {report['groups']}",
             f"Nearest-group check on the references themselves: {report['ref_nearest_group_accuracy']:.0%}\n"]
    for f, s in report["songs"].items():
        lines.append(f"## {s['label']}  (vs {s['group']}, nearest: {s['nearest_group']})")
        big = sorted(s["z"].items(), key=lambda kv: -abs(kv[1]["z"]))[:10]
        for k, v in big:
            lines.append(f"- {k}: ours {v['ours']:.3g} vs ref median {v['ref_median']:.3g} (z {v['z']:+.1f})")
        lines.append("")
    lines.append("## How-lautar score (0 = modern acoustic pop, 1 = classic lautari)")
    lines.append("Axis features: " + ", ".join(f"{k} (d {v['d']:+.1f})" for k, v in sorted(axis.items(), key=lambda kv: -abs(kv[1]['d']))))
    for f, v in report["lautar_score"]["ours"].items():
        lines.append(f"- {cfg['ours'][f]['label']}: {v}")
    for g, v in report["lautar_score"]["refs"].items():
        lines.append(f"- refs {g}: {v}")
    (out / "compare.md").write_text("\n".join(lines))
    print("\n".join(lines))


if __name__ == "__main__":
    main(*sys.argv[1:6])
