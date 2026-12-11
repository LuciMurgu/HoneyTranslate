import numpy as np
import pytest

from honey_core.song_waves import analyze, dfa_alpha, higuchi_fd

SR = 8000


def _clicks(bpm, seconds=20):
    """A 440 Hz tone that pulses on every beat."""
    t = np.arange(int(SR * seconds)) / SR
    beat = (t * bpm / 60) % 1.0
    return np.sin(2 * np.pi * 440 * t) * np.exp(-beat * 12)


def test_tempo_and_pulse_band_from_beats():
    w = analyze(_clicks(120), SR)
    assert w.tempo_bpm == pytest.approx(120, abs=4)
    assert abs(sum(w.rhythm_bands.values()) - 1) < 0.01
    assert len(w.energy_curve) == pytest.approx(40, abs=1)  # 2 points per second


def test_pulse_band_from_a_2hz_throb():
    t = np.arange(SR * 20) / SR
    y = np.sin(2 * np.pi * 330 * t) * (0.5 + 0.5 * np.cos(2 * np.pi * 2 * t))
    w = analyze(y, SR)
    assert max(w.rhythm_bands, key=w.rhythm_bands.get) == "pulse"


def test_slow_swell_dominates_a_slow_fade():
    t = np.arange(SR * 30) / SR
    y = np.sin(2 * np.pi * 220 * t) * (0.6 + 0.4 * np.sin(2 * np.pi * 0.2 * t))
    w = analyze(y, SR)
    assert max(w.rhythm_bands, key=w.rhythm_bands.get) == "swell"


def test_tonal_bands_follow_pitch():
    t = np.arange(SR * 5) / SR
    low = analyze(np.sin(2 * np.pi * 100 * t), SR)
    high = analyze(np.sin(2 * np.pi * 3000 * t), SR)
    assert low.tonal_bands["bass"] > 0.9
    assert high.tonal_bands["mids"] > 0.9


def test_fractal_measures_separate_noise_from_drift():
    rng = np.random.default_rng(0)
    white = rng.standard_normal(4000)
    walk = np.cumsum(white)
    assert dfa_alpha(white) == pytest.approx(0.5, abs=0.15)
    assert dfa_alpha(walk) == pytest.approx(1.5, abs=0.15)
    assert higuchi_fd(white) == pytest.approx(2.0, abs=0.15)
    assert higuchi_fd(walk) == pytest.approx(1.5, abs=0.15)
    assert dfa_alpha(white[:20]) is None  # too short to mean anything


def test_stereo_and_silence_do_not_crash():
    stereo = np.stack([_clicks(90, 6), _clicks(90, 6)], axis=1)
    assert analyze(stereo, SR).duration_s == 6
    silent = analyze(np.zeros(SR * 3), SR)
    assert silent.tempo_bpm is None and set(silent.energy_curve) == {0.0}
