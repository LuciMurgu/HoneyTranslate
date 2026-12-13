# Music compare

Measures songs our server makes against reference recordings, with numbers only (nobody here
can listen). Report: https://claude.ai/artifact/4CsNKW4ZJwB948FK2vGC56

- `refs.json` - reference groups (Deezer / Apple 30 s previews) and our songs with their group.
- `fetch_refs.py` - downloads the previews (CI only; previews are deleted after measuring).
- `features.py` - loudness, spectrum, stereo, rhythm, DFA/Higuchi, vibrato, ornaments, modes
  (hijaz, nikriz, double harmonic), Demucs stems, PANNs AudioSet tags. 30 s window per song.
- `compare.py` - robust z-scores of each of our songs vs its group, nearest group, and the
  two "how lautar" scores (performance, sound; 0 = modern acoustic pop, 1 = classic lautari).
- `.github/workflows/music-compare.yml` - measures the references, publishes
  `features.json`, `refs_resolved.json`, `models.tar` (Demucs htdemucs + PANNs Cnn14 weights)
  to the private draft release `music-compare`.

## Scoring a new provider's songs (ElevenLabs, Mureka, ACE-Step LoRA ...)

```
# once: python 3.11, torch 2.5.1 cpu, demucs==4.0.1, panns_inference, librosa==0.11, pyloudnorm
tar -C $HOME -xf models.tar                                   # from the music-compare release
python features.py ours.json new-songs/*.mp3                  # appends; skips files already measured
# add each file to "ours" in refs.json with its group, then:
python compare.py refs.json features.json refs_resolved.json ours.json out/
```

Targets for lautareasca (classic refs, median and 10-90 % range) are in the report; the
quickest single check is the performance score (classic lautari ~1.0, pop ~0).
