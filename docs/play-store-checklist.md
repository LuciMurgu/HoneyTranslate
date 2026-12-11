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
- [ ] Signed release bundle: built by `.github/workflows/play-release.yml` (upload key kept
      encrypted in a private draft release, Play App Signing for the real key). Step-by-step
      for a phone: `play-release.md`. Store texts and graphics: `store-listing.md`.

### Server for testers

The free Render server works for a closed test, with limits: it sleeps after 15 idle minutes
and the first summary after that takes about a minute (the app waits up to 2 minutes), and the
whole server stops after `HONEY_GLOBAL_DAILY_LIMIT` = 100 summaries a day. With 12 to 20
testers that cap can run out on a busy day, and a cold first summary feels broken. For the
14-day closed test: switch the Render service to the $7/month instance (Render dashboard >
honey-translate > Settings > Instance type; it no longer sleeps) and raise
`HONEY_GLOBAL_DAILY_LIMIT` to 300 (Environment). The per-phone limits (20 an hour, 60 a day)
can stay. For production, move to Cloud Run (`deploy.md`), with Play Integrity.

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

**Health apps declaration:** for the first Play release, **No**: release builds drop the two
Health Connect permissions (`android/app/src/release/AndroidManifest.xml`), so Pulse is off in
Play builds and no health review is triggered. When Pulse ships, the answer becomes Yes, because of the optional Pulse feature (Health Connect). Pick the
wellness feature that matches best (in the 2026 Console list, the stress management / relaxation
wellbeing option). Don't pick anything medical. Still avoid "therapy", "diagnose" or "mental health"
in the listing: the app describes pulse, it doesn't interpret or treat anything.

**Health Connect data types** (same App content page, per data type; see section 5).

## 3. Data safety form

Data is encrypted in transit: **Yes.**
Users can request deletion: **Yes** (email in the privacy policy; on-device data can be deleted in Settings).

| Data type (Play's names) | Collected | Shared | Ephemeral | Required or optional | Purposes |
|---|---|---|---|---|---|
| Messages > Other in-app messages | Yes | No* | **Yes** | Required | App functionality |
| Photos and videos > Photos (chat screenshots the user shares) | Yes | No* | **Yes** | Optional | App functionality |
| Personal info > Name (the sender's display name in the messages) | Yes | No* | **Yes** | Required | App functionality |
| App activity > Other user-generated content (summary reports; music taste sent with requests) | Yes | No | No** | Optional | App functionality, Personalization |
| App activity > Other actions (up to 10 artist names learned from YouTube likes or music apps, sent with requests) | Yes | No | **Yes** | Optional | Personalization |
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

**Learn from your listening** (Connect YouTube, What you play). The full artist lists stay on the
phone, which Play doesn't count as collected. Only up to 10 artist names travel with a summary
request and are used in memory, so the "Other actions" row is ephemeral. If a reviewer prefers it,
listing them under "Other user-generated content" with music taste is also accurate. YouTube data
(liked videos, playlists) goes from YouTube straight to the phone and is not sent to our server
beyond those names; the access token never leaves the phone.

**Check-in averages** (two numbers per message-intensity band, sent with taste, in memory only) go
under the same "Other user-generated content" row as music taste. If a reviewer reads them as mood
data, the cautious alternative is adding "Health and fitness > Health info" as collected,
ephemeral, optional, for Personalization.

**Songs made from a message** ("Hear this message as music", optional, only after tapping Create):
the request carries the intensity, the summary's emotion words, the chosen vibe and style and, with
personalization on, the same taste answers as above. It is processed in memory only and the
generated audio is returned and saved on the phone, never on the server. Answer it under the same
"App activity > Other user-generated content" row (Optional; App functionality, Personalization);
no new row is needed. Stability AI receives only a fixed-word music description (style, key, tempo,
mood words), which is not user data, and is a service provider, so not "sharing". The songs are
AI-generated content: they're labelled in the app ("AI-made instrumental … not advice"), and the
"Report this summary" flow is on the same screen.

**Songs with words** (same feature; only after the reader taps "Sing it" in a one-time pop-up, and
switchable off in Settings): written from the AI summary kept on the phone. The summary, its key
points and a short description of how the sender writes (checked never to copy their words) go to
our server, then to Anthropic to write lyrics; the finished lyrics go to Google (Gemini API, Lyria)
to be sung. Nothing is stored server-side. Answer it under "App activity > Other user-generated
content" (the summary), ephemeral.

**"Use words from the message"** (off by default; opt-in through a just-in-time agreement: the
reader's choice, personal use only, what is kept and sent): up to two short, de-identified phrases
from the messages are kept on the phone with the summary (7 days) and sent for lyrics when a song is
made. Because they come from the messages, answer it under the existing **Messages > Other in-app
messages** row (collected, ephemeral, optional use). Turning it off deletes the kept phrases. Anthropic and Google act as service providers
processing on our behalf (Gemini API **paid tier** only: its terms say paid-tier data isn't used to
improve Google's products; never run this on a free-tier key), so this is still "not shared". The
consent pop-up names both companies, which also covers Play's prominent-disclosure expectation for
sending message-derived content to a new party. Songs with words are AI-generated content with a
label ("The words are an AI retelling … not advice"); Lyria also embeds Google's SynthID watermark.
Never offered when a safety concern is flagged.

**Song downloads ("Keep this song", $2.99, Play Billing)**: Google Play processes the payment.
In the test phase nothing about purchases reaches our server, so **Financial info > Purchase
history** is not collected by the app; once server-side purchase verification is added (see
docs/song-sales.md), declare it: collected, not shared, required for the purchase, purpose App
functionality and Fraud prevention. The listing shows "In-app purchases" automatically. The
downloaded file is AI-generated content and is labelled as such in its name and tags.

**Pulse (Health Connect)** is **not collected**: heart rate and HRV are read and kept on the phone and
never transmitted. Play's Data safety form only covers data that leaves the device, so don't list
"Health and fitness > Fitness info" or "Health info" for it. If pulse ever starts leaving the phone,
this answer, the privacy policy and the Health Connect declaration must all change first.

## 4. Notification access (automatic summaries)

Notification listener access isn't on Play's restricted-permission declaration list, but the
**User Data policy** applies, because the app reads personal messages from notifications:
- **Prominent disclosure** before access is requested. The welcome screen and the Automatic
  summaries card explain what is read, where it is sent, and that it's off by default.
- Use limited to the disclosed purpose: one-to-one chats in apps the user ticked, long bursts only.
- Reviewers can ask for a **video** of the disclosure and the permission flow. Record one on an
  emulator: Settings > Automatic summaries > grant access > a long message arrives > summary notification.

**"What you play" uses the same access** (`MediaSessionManager.getActiveSessions` only works for an
app with a granted notification listener). It has its own switch and its own disclosure in Settings >
Learn from your listening, which says that only the artist of songs in known music apps is used, that
Android may ask for notification access, and that messages are read only if Automatic summaries is
also on. Mention both uses in the Play listing's description and in the reviewer notes. Record a
second short video: Settings > What you play > explanation > Agree > notification access > a song
plays > the Settings line shows "1 artist so far".

If the review pushes back, ship the share-sheet version first, which needs no sensitive
permission, and add automatic summaries in an update.

## 5. Health Connect (Pulse)

Requirements checked against Google's docs in December 2026:
[Publish your health app](https://developer.android.com/health-and-fitness/health-connect/publish),
[Health permissions guidance](https://support.google.com/googleplay/android-developer/answer/12991134),
[Get started](https://developer.android.com/health-and-fitness/health-connect/get-started).

- [ ] **Declaration form** (App content > Health apps): declare exactly two read permissions with these
      justifications. Request nothing else; adding a type later means a new declaration.
  - `READ_HEART_RATE`: "Optional, user-enabled feature. While the app is open, shows the user their own
    heart rate from 10 minutes before to 20 minutes after a message arrived and while they listen to a
    suggested calming song, compared with their 3-day average. Data stays on the device, is shown only to
    the user and is deleted after 7 days."
  - `READ_HEART_RATE_VARIABILITY`: "Same optional feature: shows the user's own HRV (RMSSD) around the
    message time as a second, slower measure of how activated they were. On-device only, deleted after 7 days."
- [ ] **Privacy policy** link on the store listing must be the same page Health Connect opens. The
      in-app rationale screen (`PulsePrivacyActivity`, opened by Health Connect on every Android
      version) links to `honey.privacyPolicyUrl`, so set that property for release builds.
- [ ] **Limited Use:** the privacy policy carries the Health Connect Limited Use statement. Keep it.
- [ ] **Prominent disclosure:** Settings > Pulse shows the full explanation before Health Connect's
      permission screen. Record a short video of: Settings > Pulse switch > explanation > Continue >
      Health Connect permissions > a summary showing the Pulse lines.
- [ ] **Security:** app-private storage (encrypted by Android), backups off, nothing sent over the network.
- No background reading, no history permission, no writing, so none of those extra declarations apply.

**Launch fallback.** Health declarations add review time. If they hold up the first release, ship
without Pulse: remove the two `android.permission.health.*` lines from `AndroidManifest.xml` (turning Pulse on then
only reports that access wasn't given) and add them back in an update.

## 6. Connect YouTube (Google OAuth verification)

`youtube.readonly` is a **sensitive** scope. Until Google verifies the app's OAuth consent screen,
at most 100 Google accounts in total can connect, and each sees an "unverified app" warning (or,
while the consent screen is in Testing, only listed test users can connect). Developers have also
reported in late 2026 that new YouTube grants can be blocked while verification is pending. Setup
and verification steps are in `youtube-connect.md`. Before verification:

- [ ] Release builds hide the option unless built with `honey.youtubeConnect=true`.
- [ ] Privacy policy (on a domain you own and verify in Search Console) has the Google API
      Services User Data Policy / Limited Use statement. It does.
- [ ] Record the verification video: Settings > Connect YouTube > explanation > Google's consent
      screen (showing the scope and the OAuth client ID in the URL) > the Settings line with the
      number of songs and artists found.

## 7. Store listing

- Short description (80 chars), for example: "Calm, AI-made summaries of long, emotional messages. No advice."
- Full description: say clearly that it's an AI summary, not advice or therapy, and how data is handled.
- Screenshots: home, a result, settings. Use made-up conversations only, never real people's messages.
- Category: Communication (or Productivity).
