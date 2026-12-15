"""Signal-level features for comparing AI-made songs with reference recordings.

Every track is cut to a 30 s window (Deezer previews are 30 s; for our longer songs the
middle 30 s) so both sides are measured on equal footing. Output: one JSON dict per track,
numbers only, no audio.

Groups of features
  loudness   integrated LUFS, short-term loudness range, crest factor, peak-to-loudness
  spectrum   centroid, rolloff, flatness, band energy shares, LTAS (1/3 octave), HF cutoff
  stereo     mid/side ratio, L/R correlation
  rhythm     tempo, beat-interval CV, onset rate, local-tempo CV (rubato), micro-timing
  fractal    DFA alpha of the loudness envelope, of inter-onset intervals, of the vocal f0
             contour; Higuchi fractal dimension of the loudness envelope
  melody     (vocal stem) vibrato rate / extent, ornament density, glide share,
             pitch-class histogram -> best mode incl. hijaz / nikriz / double harmonic
  stems      (Demucs, optional) energy share of vocals / drums / bass / other
  tags       (PANNs AudioSet, optional) mean class probabilities for 527 classes

Optional parts load only if their package is importable, so the core runs anywhere.
"""
from __future__ import annotations

import json
import math
import sys
from pathlib import Path

import librosa
import numpy as np
import pyloudnorm as pyln
import scipy.signal as sps

SR = 44100
WIN_S = 30.0


# ---------------------------------------------------------------- fractal helpers
def dfa_alpha(x: np.ndarray, min_box: int = 4, max_frac: float = 0.25, n_scales: int = 16):
    """Detrended fluctuation analysis exponent (order 1). alpha ~0.5 white, ~1 pink (1/f),
    ~1.5 brown. Returns (alpha, r2) or (nan, nan) if the series is too short."""
    x = np.asarray(x, float)
    x = x[np.isfinite(x)]
    n = len(x)
    if n < 32:
        return float("nan"), float("nan")
    y = np.cumsum(x - x.mean())
    max_box = max(min_box * 2, int(n * max_frac))
    scales = np.unique(np.floor(np.logspace(np.log10(min_box), np.log10(max_box), n_scales)).astype(int))
    flucts = []
    for s in scales:
        m = n // s
        if m < 2:
            continue
        segs = y[: m * s].reshape(m, s)
        t = np.arange(s)
        # linear detrend each box
        A = np.vstack([t, np.ones(s)]).T
        coef, *_ = np.linalg.lstsq(A, segs.T, rcond=None)
        resid = segs.T - A @ coef
        flucts.append((s, np.sqrt(np.mean(resid ** 2))))
    if len(flucts) < 4:
        return float("nan"), float("nan")
    s, f = np.array(flucts).T
    ok = f > 0
    ls, lf = np.log(s[ok]), np.log(f[ok])
    a, b = np.polyfit(ls, lf, 1)
    r2 = 1 - np.sum((lf - (a * ls + b)) ** 2) / max(np.sum((lf - lf.mean()) ** 2), 1e-12)
    return float(a), float(r2)


def higuchi_fd(x: np.ndarray, kmax: int = 32) -> float:
    x = np.asarray(x, float)
    n = len(x)
    if n < kmax * 4:
        return float("nan")
    lk = []
    ks = np.arange(1, kmax + 1)
    for k in ks:
        lm = []
        for m in range(k):
            idx = np.arange(m, n, k)
            if len(idx) < 2:
                continue
            length = np.sum(np.abs(np.diff(x[idx]))) * (n - 1) / ((len(idx) - 1) * k)
            lm.append(length / k)
        lk.append(np.mean(lm))
    a, _ = np.polyfit(np.log(1.0 / ks), np.log(lk), 1)
    return float(a)


# ---------------------------------------------------------------- loading
def load_window(path: Path, center: bool = True):
    y, sr = librosa.load(str(path), sr=SR, mono=False)
    if y.ndim == 1:
        y = np.vstack([y, y])
    n = y.shape[1]
    w = int(WIN_S * SR)
    if n > w:
        start = (n - w) // 2 if center else 0
        y = y[:, start : start + w]
    return y.astype(np.float32)


# ---------------------------------------------------------------- feature groups
def loudness_feats(st: np.ndarray) -> dict:
    meter = pyln.Meter(SR)
    lufs = meter.integrated_loudness(st.T)
    mono = st.mean(0)
    # short-term loudness (3 s windows, 1 s hop) -> loudness range proxy
    stl = []
    for i in range(0, len(mono) - 3 * SR + 1, SR):
        seg = st[:, i : i + 3 * SR].T
        try:
            v = meter.integrated_loudness(seg)
        except Exception:
            v = -np.inf
        if np.isfinite(v):
            stl.append(v)
    stl = np.array(stl) if stl else np.array([np.nan])
    peak = float(np.max(np.abs(st)) + 1e-12)
    rms = float(np.sqrt(np.mean(mono ** 2)) + 1e-12)
    # loudness envelope (RMS, 10 ms hop) for dynamics + fractal measures
    env = librosa.feature.rms(y=mono, frame_length=2048, hop_length=441)[0]
    env_db = 20 * np.log10(env + 1e-6)
    alpha, r2 = dfa_alpha(env_db)
    return {
        "lufs": float(lufs),
        "lra_lu": float(np.nanpercentile(stl, 95) - np.nanpercentile(stl, 10)),
        "crest_db": float(20 * np.log10(peak / rms)),
        "plr_db": float(20 * np.log10(peak) - lufs),
        "env_db_std": float(np.std(env_db[env_db > env_db.max() - 60])),
        "dfa_env": alpha,
        "dfa_env_r2": r2,
        "higuchi_env": higuchi_fd(env_db[::2]),
    }


BANDS = [("sub", 20, 60), ("bass", 60, 250), ("lowmid", 250, 2000), ("presence", 2000, 6000), ("air", 6000, 16000)]


def spectrum_feats(mono: np.ndarray) -> dict:
    S = np.abs(librosa.stft(mono, n_fft=4096, hop_length=1024)) ** 2
    freqs = librosa.fft_frequencies(sr=SR, n_fft=4096)
    ltas = S.mean(1)
    total = ltas[(freqs >= 20) & (freqs <= 16000)].sum() + 1e-20
    out = {}
    for name, lo, hi in BANDS:
        out[f"band_{name}"] = float(ltas[(freqs >= lo) & (freqs < hi)].sum() / total)
    # HF cutoff: highest freq whose LTAS is within 40 dB of the 1-4 kHz mean
    ref = 10 * np.log10(ltas[(freqs >= 1000) & (freqs <= 4000)].mean() + 1e-20)
    ldb = 10 * np.log10(ltas + 1e-20)
    above = np.where((ldb > ref - 40) & (freqs > 4000))[0]
    out["hf_cutoff_hz"] = float(freqs[above.max()]) if len(above) else float("nan")
    # spectral slope (dB/octave) 100 Hz - 10 kHz
    sel = (freqs >= 100) & (freqs <= 10000)
    out["slope_db_oct"] = float(np.polyfit(np.log2(freqs[sel]), ldb[sel], 1)[0])
    out["centroid_hz"] = float(np.median(librosa.feature.spectral_centroid(S=np.sqrt(S), sr=SR)))
    out["rolloff85_hz"] = float(np.median(librosa.feature.spectral_rolloff(S=np.sqrt(S), sr=SR)))
    out["flatness"] = float(np.median(librosa.feature.spectral_flatness(S=np.sqrt(S))))
    out["contrast_mean"] = float(np.mean(librosa.feature.spectral_contrast(S=np.sqrt(S), sr=SR)))
    # 1/3-octave LTAS normalised to its own 1 kHz band, for overlay plots
    centers = 1000 * 2 ** (np.arange(-15, 13) / 3)  # ~31 Hz .. 16 kHz
    third = []
    for c in centers:
        lo, hi = c / 2 ** (1 / 6), c * 2 ** (1 / 6)
        m = (freqs >= lo) & (freqs < hi)
        third.append(10 * np.log10(ltas[m].mean() + 1e-20) if m.any() else float("nan"))
    third = np.array(third)
    third -= third[15]
    out["ltas_third_oct_db"] = [round(float(v), 2) for v in third]
    out["ltas_centers_hz"] = [round(float(c), 1) for c in centers]
    return out


def stereo_feats(st: np.ndarray) -> dict:
    l, r = st[0], st[1]
    mid, side = (l + r) / 2, (l - r) / 2
    ms = float(10 * np.log10((np.mean(side ** 2) + 1e-12) / (np.mean(mid ** 2) + 1e-12)))
    corr = float(np.corrcoef(l, r)[0, 1]) if np.std(l) > 0 and np.std(r) > 0 else 1.0
    return {"side_mid_db": ms, "lr_corr": corr}


def rhythm_feats(mono: np.ndarray) -> dict:
    hop = 512
    oenv = librosa.onset.onset_strength(y=mono, sr=SR, hop_length=hop)
    tempo, beats = librosa.beat.beat_track(onset_envelope=oenv, sr=SR, hop_length=hop, units="time")
    tempo = float(np.atleast_1d(tempo)[0])
    onsets = librosa.onset.onset_detect(onset_envelope=oenv, sr=SR, hop_length=hop, units="time", backtrack=False)
    out = {"tempo_bpm": tempo, "onset_rate": float(len(onsets) / WIN_S)}
    ibi = np.diff(beats)
    out["beat_cv"] = float(np.std(ibi) / np.mean(ibi)) if len(ibi) > 3 else float("nan")
    # local tempo every ~3 s from the tempogram -> rubato
    tg = librosa.feature.tempogram(onset_envelope=oenv, sr=SR, hop_length=hop)
    bpms = librosa.tempo_frequencies(tg.shape[0], sr=SR, hop_length=hop)
    valid = (bpms > 40) & (bpms < 240)
    step = int(3 * SR / hop)
    loc = []
    for i in range(0, tg.shape[1] - step, step // 2):
        col = tg[valid, i : i + step].mean(1)
        loc.append(bpms[valid][np.argmax(col)])
    loc = np.array(loc)
    # fold octave errors toward the global tempo before measuring spread
    if len(loc) and tempo > 0:
        loc = loc * 2.0 ** np.round(np.log2(tempo / loc))
        out["local_tempo_cv"] = float(np.std(loc) / np.mean(loc))
    else:
        out["local_tempo_cv"] = float("nan")
    # pulse clarity: max normalised autocorrelation of onset envelope in 0.25-2 s lags
    ac = librosa.autocorrelate(oenv - oenv.mean())
    ac /= ac[0] + 1e-12
    lo, hi = int(0.25 * SR / hop), int(2.0 * SR / hop)
    out["pulse_clarity"] = float(ac[lo:hi].max()) if hi < len(ac) else float("nan")
    # micro-timing: onset deviation from nearest 8th-note grid point, in fractions of a beat
    if len(beats) > 4 and len(onsets) > 8:
        grid = []
        for a, b in zip(beats[:-1], beats[1:]):
            grid += [a, (a + b) / 2]
        grid = np.array(grid + [beats[-1]])
        inside = onsets[(onsets > beats[0]) & (onsets < beats[-1])]
        idx = np.searchsorted(grid, inside).clip(1, len(grid) - 1)
        near = np.where(np.abs(inside - grid[idx - 1]) < np.abs(inside - grid[idx]), grid[idx - 1], grid[idx])
        dev = (inside - near) / np.median(ibi)
        out["microtiming_std"] = float(np.std(dev))
    else:
        out["microtiming_std"] = float("nan")
    ioi = np.diff(onsets)
    a, r2 = dfa_alpha(ioi, min_box=4, max_frac=0.3, n_scales=10)
    out["dfa_ioi"], out["dfa_ioi_r2"], out["n_onsets"] = a, r2, int(len(onsets))
    out["ioi_cv"] = float(np.std(ioi) / np.mean(ioi)) if len(ioi) > 3 else float("nan")
    return out


# scale templates (semitones above tonic)
MODES = {
    "major": [0, 2, 4, 5, 7, 9, 11],
    "minor": [0, 2, 3, 5, 7, 8, 10],
    "harmonic_minor": [0, 2, 3, 5, 7, 8, 11],
    "hijaz": [0, 1, 4, 5, 7, 8, 10],          # phrygian dominant
    "double_harmonic": [0, 1, 4, 5, 7, 8, 11],
    "nikriz": [0, 2, 3, 6, 7, 9, 10],          # ukrainian dorian / misheberak
}
ORIENTAL = {"harmonic_minor", "hijaz", "double_harmonic", "nikriz"}


def mode_scores(pc_hist: np.ndarray) -> dict:
    h = pc_hist / (pc_hist.sum() + 1e-12)
    best = {}
    for name, steps in MODES.items():
        tpl = np.zeros(12)
        tpl[steps] = 1
        tpl[0] = 1.5  # tonic weight
        sc = max(np.corrcoef(np.roll(tpl, k), h)[0, 1] for k in range(12))
        best[name] = float(sc)
    western = max(best["major"], best["minor"])
    oriental = max(best[m] for m in ORIENTAL)
    top = max(best, key=best.get)
    # augmented second presence: share of mass on scale steps 3 semitones apart (b2-3, b6-7)
    return {"mode_best": top, "mode_scores": best, "oriental_margin": float(oriental - western)}


def harmony_feats(mono: np.ndarray) -> dict:
    C = librosa.feature.chroma_cqt(y=mono, sr=SR, hop_length=2048)
    pc = C.mean(1)
    p = pc / pc.sum()
    out = {"chroma_entropy": float(-(p * np.log2(p + 1e-12)).sum())}
    out.update({"mix_" + k: v for k, v in mode_scores(pc).items()})
    return out


def melody_feats(voc: np.ndarray, sr: int = SR) -> dict:
    """voc: mono vocal (or lead) signal. pYIN f0 at 10 ms -> ornament + vibrato measures."""
    y = librosa.resample(voc, orig_sr=sr, target_sr=22050)
    f0, vflag, vprob = librosa.pyin(y, fmin=70, fmax=1000, sr=22050, frame_length=2048, hop_length=220)
    voiced = vflag & np.isfinite(f0)
    out = {"voiced_share": float(voiced.mean())}
    if voiced.sum() < 100:
        return out
    cents = 1200 * np.log2(f0 / 440.0)
    # contiguous voiced runs >= 0.3 s
    runs, start = [], None
    for i, v in enumerate(voiced):
        if v and start is None:
            start = i
        if (not v or i == len(voiced) - 1) and start is not None:
            end = i if not v else i + 1
            if end - start >= 30:
                runs.append((start, end))
            start = None
    fps = 22050 / 220
    vib_rates, vib_ext, orn, glide, long_runs = [], [], 0, 0, []
    for a, b in runs:
        c = cents[a:b]
        long_runs.append(c - np.mean(c))
        d = np.diff(c) * fps  # cents / s
        glide += np.sum(np.abs(d) > 300)  # fast pitch motion frames
        # ornaments: quick excursions (>60 cents) away and back within 150 ms
        smooth = sps.medfilt(c, 5)
        pk, _ = sps.find_peaks(np.abs(smooth - sps.medfilt(c, 31)), height=60, distance=3)
        orn += len(pk)
        if b - a >= 50:  # vibrato on runs >= 0.5 s
            det = c - sps.savgol_filter(c, min(len(c) // 2 * 2 - 1, 31), 2)
            f, P = sps.periodogram(det, fs=fps)
            band = (f >= 3.5) & (f <= 9)
            if band.any() and P[band].max() > 0:
                share = P[band].sum() / (P[(f > 0.5)].sum() + 1e-12)
                if share > 0.35:
                    vib_rates.append(f[band][np.argmax(P[band])])
                    vib_ext.append(2 * math.sqrt(2) * np.std(det))
    vsec = voiced.sum() / fps
    out.update({
        "ornaments_per_s": float(orn / vsec),
        "glide_share": float(glide / voiced.sum()),
        "vibrato_share": float(len(vib_rates) / max(1, sum(1 for a, b in runs if b - a >= 50))),
        "vibrato_rate_hz": float(np.median(vib_rates)) if vib_rates else float("nan"),
        "vibrato_extent_cents": float(np.median(vib_ext)) if vib_ext else float("nan"),
        "pitch_range_st": float((np.percentile(cents[voiced], 95) - np.percentile(cents[voiced], 5)) / 100),
    })
    concat = np.concatenate(long_runs) if long_runs else np.array([])
    a, r2 = dfa_alpha(np.diff(concat), min_box=4, max_frac=0.2) if len(concat) > 200 else (float("nan"), float("nan"))
    out["dfa_f0_diff"], out["dfa_f0_r2"] = a, r2
    # pitch-class histogram from f0 (weighted by voicing prob), 12 bins centred on ET
    pcs = np.mod(np.round(cents[voiced] / 100.0), 12).astype(int)
    hist = np.bincount(pcs, weights=vprob[voiced], minlength=12)
    out.update({"f0_" + k: v for k, v in mode_scores(hist).items()})
    # intonation spread: deviation of f0 from nearest semitone on held notes (cents)
    held = []
    for a, b in runs:
        c = sps.medfilt(cents[a:b], 9)
        held.append(c - 100 * np.round(c / 100))
    out["intonation_dev_cents"] = float(np.median(np.abs(np.concatenate(held)))) if held else float("nan")
    return out


# ---------------------------------------------------------------- optional deep parts
_demucs = None


def demucs_stems(st: np.ndarray) -> dict | None:
    global _demucs
    try:
        import torch
        from demucs.apply import apply_model
        from demucs.pretrained import get_model
    except Exception:
        return None
    if _demucs is None:
        _demucs = get_model("htdemucs")
        _demucs.eval()
    wav = torch.from_numpy(st.copy())
    ref = wav.mean(0)
    wav = (wav - ref.mean()) / (ref.std() + 1e-8)
    with torch.no_grad():
        src = apply_model(_demucs, wav[None], device="cpu", split=True, overlap=0.25, progress=False)[0]
    src = src * (ref.std() + 1e-8) + ref.mean()
    stems = {name: src[i].numpy() for i, name in enumerate(_demucs.sources)}
    return stems


_panns = None


def panns_tags(mono: np.ndarray) -> dict | None:
    global _panns
    try:
        from panns_inference import AudioTagging, labels
    except Exception:
        return None
    if _panns is None:
        _panns = AudioTagging(checkpoint_path=None, device="cpu")
    y = librosa.resample(mono, orig_sr=SR, target_sr=32000)
    probs = []
    for i in range(0, len(y) - 32000 * 10 + 1, 32000 * 5):  # 10 s windows, 5 s hop
        clip, _ = _panns.inference(y[None, i : i + 32000 * 10])
        probs.append(clip[0])
    p = np.mean(probs, 0)
    return {lab: round(float(v), 5) for lab, v in zip(labels, p)}


# ---------------------------------------------------------------- main
def analyse(path: Path) -> dict:
    st = load_window(path)
    mono = st.mean(0)
    feats = {"file": path.name, "seconds": round(st.shape[1] / SR, 2)}
    feats.update(loudness_feats(st))
    feats.update(spectrum_feats(mono))
    feats.update(stereo_feats(st))
    feats.update(rhythm_feats(mono))
    feats.update(harmony_feats(mono))
    stems = demucs_stems(st)
    lead = mono
    if stems is not None:
        e = {k: float(np.mean(v ** 2)) for k, v in stems.items()}
        tot = sum(e.values()) + 1e-12
        feats.update({f"stem_{k}": v / tot for k, v in e.items()})
        # instruments active at once: stems whose 1 s RMS is within 25 dB of the loudest stem
        frames = {k: librosa.feature.rms(y=v.mean(0), frame_length=SR, hop_length=SR // 2)[0] for k, v in stems.items()}
        mat = 20 * np.log10(np.vstack(list(frames.values())) + 1e-6)
        feats["stems_active_mean"] = float(np.mean((mat > mat.max(0) - 25).sum(0)))
        voc = stems["vocals"].mean(0)
        if feats["stem_vocals"] > 0.03:
            lead = voc
        else:  # instrumental: lead line is in "other" (violin, cimbalom, piano)
            lead = stems["other"].mean(0)
        feats["melody_source"] = "vocals" if lead is voc else "other"
        feats.update(harmony_feats_named("other", stems["other"].mean(0)))
    else:
        feats["melody_source"] = "mix"
    feats.update(melody_feats(lead))
    tags = panns_tags(mono)
    if tags is not None:
        feats["tags"] = tags
    return feats


def harmony_feats_named(prefix: str, sig: np.ndarray) -> dict:
    C = librosa.feature.chroma_cqt(y=sig, sr=SR, hop_length=2048)
    return {f"{prefix}_" + k: v for k, v in mode_scores(C.mean(1)).items()}


def main(argv):
    out_path = Path(argv[1])
    results = []
    if out_path.exists():
        results = json.loads(out_path.read_text())
    done = {r["file"] for r in results}
    for p in argv[2:]:
        p = Path(p)
        if p.name in done:
            continue
        r = None
        for attempt in range(2):
            try:
                r = analyse(p)
                break
            except Exception as exc:  # keep going; report the failure
                import traceback
                traceback.print_exc()
                r = {"file": p.name, "error": repr(exc)}
        print(p.name, "ok" if "error" not in r else r["error"], flush=True)
        results.append(r)
        out_path.write_text(json.dumps(results, indent=1, default=float))


if __name__ == "__main__":
    main(sys.argv)
