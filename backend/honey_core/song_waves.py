"""Measure a song's waves from its audio: the research side of wave matching.

The app today shows an *estimated* arc (Claude's reading of the recording). This
module measures the real thing from audio you are allowed to analyse: your own
files, Creative Commons catalogs such as MTG-Jamendo, or a licensed source. It is
not wired to any streaming service, on purpose: most music APIs forbid analysing
their audio, so a source needs a legal check before it plugs in here.

What it measures, in the spirit of an EEG band analysis:

- energy curve: loudness over time (RMS, 2 points per second)
- brightness curve: spectral centroid over time (how "sharp" or "dark" it sounds)
- tonal bands: share of energy in bass / mids / highs, and over time
- rhythm bands: how the loudness curve itself oscillates, split like brain-wave
  bands: slow swells (phrases, 0.1-0.5 Hz), pulse (beats, 0.5-4 Hz) and
  flutter (syllables, tremolo, 4-12 Hz)
- tempo: beats per minute from the pulse band
- fractal shape: DFA alpha and Higuchi dimension of the fine energy curve
  (alpha near 1 = 1/f, "natural" fluctuation; near 0.5 = random; near 1.5 = smooth drifts)

Only numpy is needed. Reading audio files needs the optional `soundfile` package:

    pip install -e ".[research]"
    python -m honey_core.song_waves path/to/song.wav
"""

from __future__ import annotations

import json
import sys
from dataclasses import asdict, dataclass

import numpy as np

RHYTHM_BANDS = {"swell": (0.1, 0.5), "pulse": (0.5, 4.0), "flutter": (4.0, 12.0)}
TONAL_BANDS = {"bass": (20.0, 250.0), "mids": (250.0, 4000.0), "highs": (4000.0, 16000.0)}


@dataclass
class SongWaves:
    duration_s: float
    energy_curve: list[float]  # 0..1, 2 points per second
    brightness_curve: list[float]  # 0..1, 2 points per second
    tonal_bands: dict[str, float]  # shares, sum to 1
    tonal_curves: dict[str, list[float]]  # per band, 0..1, 2 points per second
    rhythm_bands: dict[str, float]  # shares, sum to 1
    tempo_bpm: float | None
    dynamics: float  # 0..1, spread between quiet and loud passages
    dfa_alpha: float | None
    higuchi_fd: float | None


def _frames(y: np.ndarray, size: int, hop: int) -> np.ndarray:
    if len(y) < size:
        y = np.pad(y, (0, size - len(y)))
    n = 1 + (len(y) - size) // hop
    idx = np.arange(size)[None, :] + hop * np.arange(n)[:, None]
    return y[idx]


def _resample_curve(x: np.ndarray, rate_in: float, rate_out: float) -> np.ndarray:
    n_out = max(1, int(round(len(x) * rate_out / rate_in)))
    edges = np.linspace(0, len(x), n_out + 1).astype(int)
    return np.array([x[a:max(b, a + 1)].mean() for a, b in zip(edges[:-1], edges[1:])])


def _norm(x: np.ndarray) -> np.ndarray:
    span = x.max() - x.min()
    return (x - x.min()) / span if span > 1e-12 else np.zeros_like(x)


def _shares(values: dict[str, float]) -> dict[str, float]:
    total = sum(values.values()) or 1.0
    return {k: round(v / total, 3) for k, v in values.items()}


def dfa_alpha(x: np.ndarray, min_box: int = 8) -> float | None:
    """Detrended fluctuation analysis scaling exponent. Needs ~100+ points."""
    x = np.asarray(x, float)
    if len(x) < 8 * min_box:
        return None
    profile = np.cumsum(x - x.mean())
    sizes = np.unique(np.logspace(np.log10(min_box), np.log10(len(x) // 4), 12).astype(int))
    flucts = []
    for s in sizes:
        segs = _frames(profile, s, s)
        t = np.arange(s)
        coef = np.polyfit(t, segs.T, 1)
        trend = np.outer(coef[0], t) + coef[1][:, None]
        flucts.append(np.sqrt(np.mean((segs - trend) ** 2)))
    flucts = np.array(flucts)
    ok = flucts > 0
    if ok.sum() < 3:
        return None
    return float(np.polyfit(np.log(sizes[ok]), np.log(flucts[ok]), 1)[0])


def higuchi_fd(x: np.ndarray, k_max: int = 10) -> float | None:
    """Higuchi fractal dimension: ~1 for a smooth curve, ~2 for white noise."""
    x = np.asarray(x, float)
    n = len(x)
    if n < 10 * k_max:
        return None
    lengths = []
    ks = np.arange(1, k_max + 1)
    for k in ks:
        lk = []
        for m in range(k):
            idx = np.arange(m, n, k)
            if len(idx) < 2:
                continue
            dist = np.abs(np.diff(x[idx])).sum()
            lk.append(dist * (n - 1) / ((len(idx) - 1) * k) / k)
        lengths.append(np.mean(lk))
    lengths = np.array(lengths)
    if np.any(lengths <= 0):
        return None
    return float(-np.polyfit(np.log(ks), np.log(lengths), 1)[0])


def analyze(y: np.ndarray, sr: int) -> SongWaves:
    """Analyse mono audio samples `y` (floats) at sample rate `sr`."""
    y = np.asarray(y, float)
    if y.ndim > 1:
        y = y.mean(axis=1)
    y = y - y.mean()
    hop = max(1, int(sr * 0.01))  # 100 frames per second
    win = 4 * hop
    frames = _frames(y, win, hop) * np.hanning(win)
    frame_rate = sr / hop

    rms = np.sqrt(np.mean(frames**2, axis=1))
    spec = np.abs(np.fft.rfft(frames, axis=1)) ** 2
    freqs = np.fft.rfftfreq(win, 1 / sr)
    power = spec.sum(axis=1) + 1e-12
    centroid = (spec * freqs).sum(axis=1) / power

    band_energy = {
        name: spec[:, (freqs >= lo) & (freqs < hi)].sum(axis=1) for name, (lo, hi) in TONAL_BANDS.items()
    }

    # Rhythm bands: the spectrum of the loudness curve itself (its modulation spectrum).
    env = rms - rms.mean()
    mod = np.abs(np.fft.rfft(env * np.hanning(len(env)))) ** 2
    mod_freqs = np.fft.rfftfreq(len(env), 1 / frame_rate)
    rhythm = {
        name: float(mod[(mod_freqs >= lo) & (mod_freqs < hi)].sum()) for name, (lo, hi) in RHYTHM_BANDS.items()
    }

    # Tempo: the strongest periodicity of the onset curve between 50 and 200 bpm.
    onset = np.maximum(np.diff(rms, prepend=rms[0]), 0)
    onset = onset - onset.mean()
    ac = np.correlate(onset, onset, mode="full")[len(onset) - 1 :]
    lag_lo, lag_hi = int(frame_rate * 60 / 200), int(frame_rate * 60 / 50)
    tempo = None
    if len(ac) > lag_hi and ac[0] > 0:
        lag = lag_lo + int(np.argmax(ac[lag_lo:lag_hi]))
        if ac[lag] > 0.1 * ac[0]:
            tempo = round(60 * frame_rate / lag, 1)

    def curve(x: np.ndarray) -> list[float]:
        return [round(float(v), 3) for v in _norm(_resample_curve(x, frame_rate, 2.0))]

    loud = np.log1p(rms / (rms.max() + 1e-12) * 100)
    p10, p90 = np.percentile(loud, [10, 90])
    return SongWaves(
        duration_s=round(len(y) / sr, 2),
        energy_curve=curve(rms),
        brightness_curve=curve(centroid),
        tonal_bands=_shares({k: float(v.sum()) for k, v in band_energy.items()}),
        tonal_curves={k: curve(v) for k, v in band_energy.items()},
        rhythm_bands=_shares(rhythm),
        tempo_bpm=tempo,
        dynamics=round(float((p90 - p10) / (loud.max() + 1e-12)), 3),
        dfa_alpha=_round(dfa_alpha(rms)),
        higuchi_fd=_round(higuchi_fd(_resample_curve(rms, frame_rate, 20.0))),
    )


def _round(v: float | None) -> float | None:
    return None if v is None else round(v, 3)


def main(argv: list[str]) -> int:
    if len(argv) != 2:
        print("usage: python -m honey_core.song_waves <audio file>")
        return 2
    import soundfile  # optional: pip install -e ".[research]"

    y, sr = soundfile.read(argv[1], always_2d=False)
    print(json.dumps(asdict(analyze(y, sr)), indent=2))
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv))
