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
| `HONEY_GEMINI_API_KEY` | unset (no words) | Gemini API key (paid tier) for songs with words |
| `HONEY_LYRICS_MODEL` | `lyria-3.5` | Lyria model for songs with words |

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

## Songs with words

Words are the default once the reader agrees in a one-time pop-up ("Sing it with words?"). "No
words" there, Instrumental under **Change**, or the switch in Settings > Your music keeps songs
instrumental. Nothing is ever made without a tap.

How it works:

Songs are made **from the summary**, which the phone keeps; the messages themselves aren't needed,
so a song can be made for any row in the list at any time.

1. When summarizing, Claude also writes `sender_voice`, up to 12 words on *how* the sender writes
   ("short, tired sentences; asks the same question twice"). The server drops it if it shares any
   3-word run with the messages, has quotes, names or numbers, so it describes and never quotes.
2. When the reader asks for a song with words, the phone sends the AI summary, key points, feelings,
   the voice note and their "after a hard message" choice (plus sender and reader names, only so
   they can be removed).
3. `backend/honey_core/lyrics.py` asks Claude for 2-4 short sections in the summary's language,
   sung as the sender's side in the voice the note describes, faithful to the summary, ending
   toward the reader's calm / lift / feel landing, no advice, no blame, no names. Code then drops any line with a name, number, contact or advice.
4. `song_maker.Lyria` sends Google's Lyria 3.5 only the fixed-word music description and the
   finished lyrics (`[Verse]`/`[Chorus]` tags, "sing only these lyrics").
5. The phone stores the song and its words with the summary (7 days). The app shows the words
   under the player with the label "AI-made song. The words are an AI retelling…".

**Opt-in: "Use words from the message"** (off by default; a switch in the song's Change sheet and
in Settings > Your music, turned on through a short agreement: the reader's choice, personal use
only, what is kept and sent). While it's on, each new summary request asks Claude for up to two
short phrases from the [them] messages (`song_phrases`, no names, places, numbers, contacts,
insults or danger; the server re-checks). They're kept with the summary on the phone for its 7
days, sent with the summary when a song is made, and Claude may weave them in. Such songs carry
"for personal use only" in their label, purchase text and file name. Turning it off deletes every
kept phrase. Older summaries made while it was off have no phrases.

### Turn it on (about 5 minutes)

1. Go to https://aistudio.google.com, sign in with a Google account, and click **Get API key**.
2. Create a key in a Google Cloud project and **turn on billing** for it (Lyria has no free tier,
   and the paid tier is also what keeps Google from using the requests to improve its products).
   A song costs $0.08.
3. Add it to the server as `HONEY_GEMINI_API_KEY` (Render: Environment; Cloud Run: a secret, like
   the Stability key).
4. Optional: `HONEY_LYRICS_MODEL` (default `lyria-3.5`; `lyria-3-pro-preview` also works).

With only the Gemini key (no Stability key) every song has words. With both, the reader can choose.

Languages: the lyrics follow the summary's language, and Lyria sings in the language of the
prompt. English is well tested; **Romanian is not documented by Google**, so listen to the first
few Romanian songs before relying on it.

Why Lyria 3.5 (checked December 2026): official API, supplied lyrics with section tags, $0.08 a
song, SynthID watermark, paid-tier data not used for training. ElevenLabs Music (licensed
catalogue deals, about $0.15 a minute) is the fallback if Lyria's preview terms change. Suno and
Udio still have no official API.
