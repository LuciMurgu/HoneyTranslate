# Songs made from a message ("Hear this message as music")

Under a summary, the reader can tap **Create** to hear a short AI-made instrumental (60 seconds by
default) in the mood of the message. It starts where the message is, peaks with its intensity, and
lands where the reader likes to land after a hard message (calm, lift or feel). The vibe (Love,
Heat, Ache, Balance, or "From the message") and the style (piano, lo-fi, acoustic, orchestral,
ambient, synth, jazz) are pre-filled, so one tap is enough; "Change" opens the choices.

## What is sent where

| Step | Gets | Never gets |
|---|---|---|
| Phone → our server | intensity 0-10, the summary's emotion words, vibe, style, and (with "Songs that fit you" on) era, after-message goal, check-in average | messages, names, summary text, artist names |
| Our server → Stability AI | a prompt made only of fixed words, e.g. *"Instrumental piano piece, solo felt piano, soft room reverb, intimate and close. D minor, 68 BPM. Opens melancholic and longing, slow and sparse, swells gradually, then resolves into a steady, calm ending, slow and sparse. No vocals, no lyrics."* | anything the person wrote, and the emotion words themselves (they're only looked up in a table) |
| Storage | the song is saved on the phone next to its summary and deleted with it (7 days) | nothing is stored on the server |

The result is labelled in the app: "AI-made instrumental… An interpretation, not advice." No song
is offered when the summary flagged a safety concern.

## Turn it on (about 5 minutes)

1. Create an account at https://platform.stability.ai (Google sign-in works).
2. Buy credits under **Billing** (1 credit = $0.01; a song costs 8 credits, so $10 = 125 songs).
   New accounts usually get a few free credits to try it.
3. Open **API keys**, create a key and copy it (it starts with `sk-`).
4. Add it to the server as `HONEY_STABILITY_API_KEY`:
   - Render test server: dashboard → honey-translate → **Environment** → Add variable → Save.
   - Cloud Run: see [deploy.md](deploy.md#optional-songs-made-from-a-message).
5. Open a summary in the app: the "Hear this message as music" row appears under the songs.

Never paste the key in chat or commit it.

## Settings (environment variables)

| Variable | Default | What it does |
|---|---|---|
| `HONEY_STABILITY_API_KEY` | unset (feature hidden) | Stability AI key |
| `HONEY_SONGS_PER_DAY` | 3 | songs per phone per day |
| `HONEY_SONGS_GLOBAL_DAILY` | 30 (Render: 10) | songs per day for the whole server, the cost ceiling ($2.40/day at 30) |
| `HONEY_SONG_SECONDS` | 60 | length, 10-190 (the price is the same per song) |
| `HONEY_SONG_MODEL` | `stable-audio-2.5` | Stability model name |

## Experimenting with the mapping (Python)

All of the "message → music" logic is in `backend/honey_core/song_recipe.py`, pure Python with no
network calls:

1. `message_wave()` turns intensity, emotion words, vibe and the reader's landing into a
   valence/arousal path (start, peak, turn, landing).
2. `make_recipe()` turns the path into tempo, key, and a mood journey in words.
3. `Recipe.prompt()` writes the text the model receives.

`python -m honey_core.song_recipe` prints the prompts for a few sample messages without calling
any service. To try a different mapping (say, a 1/f tempo drift or a DFA exponent from a longer
wave), write a function with the same signature as `make_recipe()` and pass it to
`SongComposer(provider, recipe=your_function)` in `song_maker.py`; `tests/test_song_recipe.py`
shows an example. Keep the rule: prompts use fixed vocabulary only, never text from the user.

## Why Stable Audio 2.5 (checked December 2026)

- Official REST API (`POST /v2beta/audio/stable-audio-2/text-to-audio`), 8 credits ($0.08) per
  song since the October 2026 price cut; failed or moderated songs aren't charged.
- Trained on licensed music (AudioSparx) and Creative Commons audio, so it's the safest choice for
  a commercial app. Outputs can be used commercially under Stability's terms (free for companies
  under $1M a year in revenue, Enterprise license above that).
- English prompts only, which suits the fixed-vocabulary design.
- Stable Audio 3.0 (May 2026, open weights, up to 6 minutes) isn't listed in the hosted API docs
  yet; it could later be self-hosted. Google's Lyria 3 Pro ($0.08, up to ~3 minutes, with vocals
  and lyrics, SynthID watermark, preview) is the candidate for the optional lyrics version. Suno and
  Udio still have no official public API.

## Not built yet: lyrics

Lyrics would need a short description of what the message is about to leave the phone, so this
version is instrumental only. If added, it should be off by default, use a derived non-identifying
description (no names, places or quotes), be labelled as an AI interpretation, and the privacy
policy and Data safety answers must change first.
