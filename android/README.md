# Honey Translate for Android

Kotlin + Jetpack Compose. Step 2 of the roadmap: the share-sheet version.

## How it works

1. In WhatsApp, Messages, Messenger or any chat app, long-press one or more messages and tap **Share**
   (or select text and pick **Summarize with Honey Translate** from the text menu).
2. Choose **Honey Translate**. The app parses the text, sends it to the backend and shows:
   intensity (0-10), how the sender may be feeling, a summary, key points and the AI disclaimer.
3. Nothing is stored. Only the server address, optional app key and your chat name are saved.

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
