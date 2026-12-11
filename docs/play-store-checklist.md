# Google Play launch checklist

What Play Console will ask for, with the answers that match how the app actually works.
Recheck these whenever the app's data handling changes.

## 1. Before you start

- [ ] Google Play developer account (one-time $25). New personal accounts must run a **closed test
      with at least 12 testers for 14 days** before they can publish to production.
- [ ] Backend deployed (see `deploy.md`), with a release build that points at it.
- [ ] Privacy policy hosted at a public URL. Fill in the placeholders in `privacy-policy.md`.
      GitHub Pages (from a public repo), Google Sites or Notion all work. Set
      `honey.privacyPolicyUrl` so the link appears in the app's Settings too.
- [ ] Signed release bundle: `./gradlew :app:bundleRelease`, using Play App Signing.

## 2. App content (Policy > App content)

**Privacy policy:** the URL from above.

**Ads:** No.

**App access:** all features work without login. Tell reviewers: "Share any text to Honey Translate,
or paste a conversation on the Paste screen."

**Target audience and content:** 18+ only. The app summarizes possibly upsetting adult conversations.

**Content rating questionnaire:** category "Utility, Productivity, Communication or Other". It has
user-generated content (the user's own messages) but no sharing between users, no violence or
sexual content created by the app, and no gambling.

**AI-generated content policy:** the app generates text with AI. To comply:
- Every result says it's an AI summary that may be wrong and isn't advice.
- "Report this summary" in the result screen sends a report to `/v1/report`. Read them
  in Cloud Logging (`summary_report`).
- The prompt forbids advice, labels and diagnoses. A filter strips advice that slips through, and
  self-harm mentions show a crisis-line note.

**Health apps declaration:** No. It's not a health or mental-health app. Avoid words like
"therapy", "diagnose" or "mental health" in the listing.

## 3. Data safety form

Data is encrypted in transit: **Yes.**
Users can request deletion: **Yes** (email in the privacy policy; on-device data can be deleted in Settings).

| Data type (Play's names) | Collected | Shared | Ephemeral | Required or optional | Purposes |
|---|---|---|---|---|---|
| Messages > Other in-app messages | Yes | No* | **Yes** | Required | App functionality |
| Personal info > Name (the sender's display name in the messages) | Yes | No* | **Yes** | Required | App functionality |
| App activity > Other user-generated content (summary reports; music taste sent with requests) | Yes | No | No** | Optional | App functionality, Personalization |
| Device or other IDs (anonymous install token) | Yes | No | No | Required | Fraud prevention, security and compliance |
| App activity > App interactions (YouTube embedded player, only after tapping Play) | Yes | No** | No | Optional | App functionality, Analytics, Advertising or marketing |
| Device or other IDs (YouTube embedded player, only after tapping Play) | Yes | No** | No | Optional | App functionality, Analytics, Advertising or marketing |

\* Sending data to a service provider that processes it on your behalf (Anthropic, Google Cloud) is
not "sharing" under Play's definitions, as long as those providers only process it for you.

\*\* Music taste (era, up to 15 artist names, after-message preference, a few learned numbers) is
sent with each summary request and processed only in memory, so on its own it would be ephemeral.
Summary reports share this Play data type and are stored, so the type as a whole is answered
"not ephemeral".

Summaries saved on the phone don't count as "collected", because they never leave the device. The
full music-taste profile (all thumbs and learned beliefs) also stays on the phone.

\*\* In-app playback uses YouTube's embedded player (IFrame API in a WebView). Play counts data
collected by third-party code inside your app, so the two YouTube rows above are the cautious answer:
the player sees the IP address, device details and playback interactions, and may serve YouTube ads.
It's optional (only after the user taps Play) and not "shared" because the user starts it. The
song title and artist the server sends to the YouTube Data API are not user data. Message text and
summaries never go to YouTube.

YouTube API Services rules that the app already follows (keep them when changing the player):
- Player at least 200x200 px, fully visible while playing, nothing drawn over it, not restyled.
- No background play: it pauses when the app leaves the screen or the player scrolls off screen.
- Starts only after the user taps Play; one player at a time.
- The app's About section links YouTube's Terms of Service and Google's Privacy Policy, and the
  privacy policy says the app uses YouTube API Services.
- Never charge for playback or block YouTube's ads.
- Quota: each lookup costs 100 of 10,000 free daily units (about 90 lookups/day after the cache).
  For more, apply through YouTube's API Compliance Audit (free) before launch.

## 4. Notification access (automatic summaries)

Notification listener access isn't on Play's restricted-permission declaration list, but the
**User Data policy** applies, because the app reads personal messages from notifications:
- **Prominent disclosure** before access is requested. The welcome screen and the Automatic
  summaries card explain what is read, where it is sent, and that it's off by default.
- Use limited to the disclosed purpose: one-to-one chats in apps the user ticked, long bursts only.
- Reviewers can ask for a **video** of the disclosure and the permission flow. Record one on an
  emulator: Settings > Automatic summaries > grant access > a long message arrives > summary notification.

If the review pushes back, ship the share-sheet version first, which needs no sensitive
permission, and add automatic summaries in an update.

## 5. Store listing

- Short description (80 chars), for example: "Calm, AI-made summaries of long, emotional messages. No advice."
- Full description: say clearly that it's an AI summary, not advice or therapy, and how data is handled.
- Screenshots: home, a result, settings. Use made-up conversations only, never real people's messages.
- Category: Communication (or Productivity).
