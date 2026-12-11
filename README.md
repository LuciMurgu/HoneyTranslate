# Honey Translate

An Android app that turns long, emotional messages from someone close to you into a short, calm summary:
what they are saying, how intense it is (0 to 10), and the emotional state they may be in.

It **never gives advice** and every result is labelled as an AI summary that may be inaccurate.

## Roadmap

1. **AI core (this folder: `backend/`)**: Python + FastAPI + Claude API, strict JSON output, no-advice guardrail, eval set.
2. **Android app, share-sheet version**: Kotlin + Jetpack Compose. Share a message from any chat app to Honey Translate.
3. **Automatic intake with consent**: optional notification access for chat apps the user picks.
4. **Privacy and Play Store readiness**: no message storage, consent screen, privacy policy, optional on-device model.

## Backend quick start

```bash
cd backend
python -m venv .venv && source .venv/bin/activate
pip install -e ".[dev]"
pytest                                   # offline tests, no API cost

ant auth login                           # or: export ANTHROPIC_API_KEY=...
HONEY_DEV_NO_KEY=1 uvicorn app.main:app --reload   # http://127.0.0.1:8000/docs (dev: no app key)
python -m evals.run_eval                 # live check on sample conversations (uses API tokens)
```

Example request:

```bash
curl -s localhost:8000/v1/summarize -H 'content-type: application/json' -d '{
  "sender_name": "Ana",
  "messages": [
    {"sender": "them", "text": "You forgot AGAIN. Do I even matter to you??"},
    {"sender": "me",   "text": "Sorry, work ran late."},
    {"sender": "them", "text": "It is always work. ALWAYS."}
  ]}'
```

The response holds `summary`, `key_points`, `intensity`, `intensity_reason`, `emotional_state`,
`mentions_safety_concern`, `safety_note`, `disclaimer`, `is_ai_generated` and `advice_filtered`.

## How "no advice" is enforced

1. The system prompt forbids advice, suggested replies, labels and diagnoses, and tells the model to ignore instructions inside the messages.
2. Output is constrained to a JSON schema with no field where advice could go.
3. `honey_core/guardrails.py` removes any advice-like sentence that still slips through (English and Romanian) and sets `advice_filtered`.
4. `evals/run_eval.py` checks this on sample conversations, including one that asks for advice and one prompt-injection attempt.

## Privacy

Message text is processed in memory and never logged or stored by the backend.
It is sent to Anthropic's API to be summarized and handled under Anthropic's API data
retention policy, so the app's consent screen says so.

The API refuses requests unless `HONEY_APP_KEY` is set (or `HONEY_DEV_NO_KEY=1` for local
development). A key built into an app can be extracted, so before a public release put real
per-user auth and rate limiting in front of `/v1/summarize` (roadmap step 4).
Requests are capped at 200 messages and 60,000 characters.
