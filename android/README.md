# Honey Translate for Android

Kotlin + Jetpack Compose. Step 2 of the roadmap: the share-sheet version.

## How it works

1. In WhatsApp, Messages, Messenger or any chat app, long-press one or more messages and tap **Share**
   (or select text and pick **Summarize with Honey Translate** from the text menu).
2. Choose **Honey Translate**. The app parses the text, sends it to the backend and shows:
   intensity (0-10), how the sender may be feeling, a summary, key points and the AI disclaimer.
3. Messages are never stored. Summaries stay on the phone for 7 days. The server address, app key,
   your chat name and an anonymous install token (used for fair-use limits) are saved in app settings.

Release builds get the server address, app key and privacy-policy link from Gradle properties
(`honey.serverUrl`, `honey.appKey`, `honey.privacyPolicyUrl`, set in `~/.gradle/gradle.properties`).
See `../docs/deploy.md`.

### Automatic summaries (optional, step 3)

Turn on **Automatic summaries** on the main screen and grant notification access when Android asks.
For the chat apps you tick (WhatsApp and Google Messages by default), the app reads incoming one-to-one
message notifications. When a conversation goes quiet for 20 seconds after a long burst
(400+ characters or 5+ messages from them), it sends the burst for summarizing and posts a notification:
`Ana · intensity 7/10 · hurt`. Tapping it opens the full result. Group chats are skipped, short exchanges are
ignored, and message text is only held in memory until it's summarized or dropped.

Turning the toggle on first shows an in-app disclosure (what is read, where it goes) that needs an explicit
"Agree and continue" before Android's notification-access screen opens. Summary notifications hide their
content on the lock screen, and a tapped notification opens the summary from memory by a random token,
so no other app can make Honey Translate display a fake summary.

Play Store notes (roadmap step 4): the disclosure above covers Google Play's User Data "prominent
disclosure" rule; the Data safety form must list message content and names as collected and shared with
a processor (Anthropic); a privacy policy link is required; and Play's AI-Generated Content policy
requires a way to report an offensive summary from inside the app.

WhatsApp copies of several messages (`[date, time] Name: text`) and chat exports (`date, time - Name: text`)
are split into separate messages. Set **Your name in chats** in Settings so your own messages are marked as yours.

## Modules

- `core/`: pure Kotlin. Data models, the chat-text parser and the HTTP client. Unit tested.
- `app/`: the Android UI (share target, consent card, result card, settings).

## Run it

1. Start the backend on your computer (see `../backend`): `uvicorn app.main:app --host 0.0.0.0`.
2. Open the `android/` folder in Android Studio and run on an emulator. The default server
   address `http://10.0.2.2:8000` points the emulator at your computer.
   On a real phone, set the server address in Settings to your computer's LAN address or a deployed HTTPS URL.

CI builds a debug APK on every push (`.github/workflows/android.yml`); download it from the run's artifacts.

Toolchain: AGP 9.5.3 (built-in Kotlin), Gradle 9.6.0, Kotlin 2.4.21, Compose BOM 2026.12.00, JDK 17, minSdk 26, targetSdk 36, compileSdk 37.2.
