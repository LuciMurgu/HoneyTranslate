# Google Play store listing (drafts)

Copy these into Play Console > Grow users > Store presence > Main store listing.
Rules kept in every line: the app gives **no advice**, summaries are **clearly AI-made and may
be wrong**, and there are **no health claims** (no "therapy", "anxiety", "mental health",
"stress relief", "diagnose").

## App name (max 30)

```
Honey Translate
```

## Short description (max 80)

```
Understand a long, emotional message calmly before replying. AI-made, no advice
```
(79 characters. Alternative: `Calm AI summaries of long, emotional messages. No advice, just clarity.`)

## Full description (max 4000)

```
Someone you care about sent a long wall of messages. Before you reply, Honey Translate helps you understand it calmly.

WHAT IT DOES
• A short summary of what was said, written by AI
• An estimate of how intense the messages feel and the emotional state the sender may be in
• The original messages are always one tap away, so you can read the full picture yourself

WHAT IT DOES NOT DO
• It never tells you what to do or what to reply. There is no advice.
• It is not a judgement of anyone. Every summary is labelled as AI-generated: it can be wrong or miss context.

HOW MESSAGES GET IN
• Share: select text in WhatsApp, Messages or any app and share it to Honey Translate.
• Automatic summaries (optional, off by default): if you turn them on and give Android's notification access, the app reads long bursts of one-to-one messages from the people and apps you choose. Group chats are always skipped.

MUSIC FOR AFTERWARDS
Pick what you need right now (Calm me, Feel it or Lift me) and get two or three songs that fit the message. You can also have a short song made from the message by AI. Listening is free; keeping a made song as a download is an optional in-app purchase.

PRIVACY
• Messages are sent securely to our server and to Anthropic's Claude AI only to write the summary. We don't store your messages.
• Summaries stay on your phone and are deleted after 7 days. You can delete them sooner.
• No ads. No account needed.

Honey Translate is an AI tool for reading, not a counselling or medical service. If you or someone else is in danger, contact local emergency services.
```

## What's new (first test release)

```
First test version. Thank you for trying Honey Translate! Use "Report" on any summary that looks wrong.
```

## Note for testers (send with the join link)

```
Thanks for testing Honey Translate! Please use it a few times over the next two weeks and stay
opted in for at least 14 days (Google requires it before the app can go public).
Good to know in this test version:
- The test server sleeps when nobody uses it, so the first summary after a quiet spell can take
  about a minute.
- Android cuts a single very long notification message at about 1,000 characters. The app marks
  those and offers one tap to share the full text instead.
- Messages from muted chats aren't seen by automatic summaries. Share them instead.
- Summaries are AI-made and can be wrong: tap Report on any that look off.
```

## Category and details

- App category: **Communication** (alternative: Productivity)
- Tags (pick up to 5 that Play offers): Messaging, Productivity, AI
- Contact email: the same address as in the privacy policy (shown publicly)
- Website: optional, `https://lucimurgu.github.io/HoneyTranslate/`
- Privacy policy: `https://lucimurgu.github.io/HoneyTranslate/privacy-policy.html`

## Graphics (in `docs/play-listing/`, also in the project files `play-store/`)

| File | Play field | Spec |
|---|---|---|
| `icon-512.png` | App icon | 512 x 512 PNG |
| `feature-graphic.png` | Feature graphic | 1024 x 500 PNG, no transparency |
| `screenshot-1.png` … `screenshot-4.png` | Phone screenshots | 1080 x 1920 (9:16) PNG |

The screenshots use the made-up sample conversations from the preview, never real people's
messages. Retake them from the app once the final version is on a phone if anything looks
different.

The store icon is a honey speech bubble with a wave on the app's warm-night background. The
launcher icon in the app is still the older placeholder; Play doesn't require them to be
identical, but they should look alike before production.
