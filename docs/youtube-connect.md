# Connect YouTube: one-time setup

"Connect YouTube" (Settings > Learn from your listening) reads a listener's liked videos and own
playlists, keeps only the music, and saves the artists' names on the phone to seed their taste.
The phone talks to YouTube directly with the listener's own access token. Our server is not
involved and never sees the token.

It only works once an OAuth client exists for the app in Google Cloud. Until then the button
shows "YouTube connection isn't set up in this version of the app yet." and nothing else breaks.
Release builds hide the option entirely unless built with `honey.youtubeConnect=true`.

What YouTube does and doesn't give apps (checked December 2026):
- Liked videos (`videos.list?myRating=like`) and the user's own playlists: yes.
- **Watch history: no.** YouTube removed it from the API years ago.
- YouTube Music likes show up as YouTube likes when the account is the same.
- Cost: about 20 of the project's 10,000 free daily quota units per import (1 unit per call).

## 1. Google Cloud project

Use the same project as the YouTube Data API key for in-app playback (`HONEY_YOUTUBE_API_KEY`).

1. [console.cloud.google.com](https://console.cloud.google.com) > pick the project.
2. **APIs & Services > Library > YouTube Data API v3 > Enable** (already on if playback works).
3. **Google Auth Platform > Branding**: app name "Honey Translate", support email, logo optional,
   app home page and **privacy policy URL** (the hosted `privacy-policy.md`), authorized domain
   (the privacy policy's domain).
4. **Audience**: User type **External**. Leave it in **Testing** for now and add the Google
   accounts that should be able to connect (your own, testers) under **Test users**.
5. **Data Access > Add or remove scopes**: add
   `https://www.googleapis.com/auth/youtube.readonly` ("View your YouTube account"). It is listed
   as a sensitive scope.

## 2. Android OAuth client

**Clients > Create client > Android**, once per signing key:

| Build | Package name | SHA-1 |
|---|---|---|
| Debug (your phone, CI APKs) | `com.honeytranslate.app` | `keytool -list -v -alias androiddebugkey -keystore ~/.android/debug.keystore -storepass android` (the debug key of the computer that built the APK) |
| Play release | `com.honeytranslate.app` | Play Console > Test and release > App integrity > **App signing key certificate** SHA-1 |
| Upload key (optional, for sideloaded release builds) | `com.honeytranslate.app` | SHA-1 of your upload keystore |

No client ID goes into the app: Google matches the app by package name and signing key.

Note: APKs built by GitHub Actions are signed with that runner's throwaway debug key, which changes
per run. To test Connect YouTube on a phone, build the debug APK on your own computer (or register
the SHA-1 printed by `./gradlew :app:signingReport` on the machine that built it).

## 3. Try it

Install a debug build, open Settings > Learn from your listening > **Connect YouTube** > Agree.
Pick a Google account that is listed as a test user. Google shows its consent screen (with an
"unverified app" notice while in Testing). The card then shows how many songs and artists it found.

Common errors:
- "isn't set up in this version" = no Android client matches the package name + SHA-1 of this APK.
- "Access blocked" / "app is blocked" on Google's screen = the account isn't a test user, or the
  scope isn't on the Data Access page.
- "YouTube is busy for this app today" = the project's daily quota ran out.

## 4. Before a public launch: verification

While unverified, at most **100 Google accounts in total** can ever connect, and each sees a
warning. To lift that:

1. Move **Audience > Publishing status** to **In production**.
2. **Verification Center > Prepare for verification**: Google asks for the privacy policy (on a
   verified domain, with the Limited Use statement, already in `privacy-policy.md`), a scope
   justification and a YouTube demo video (unlisted is fine).
3. Scope justification to paste: "Optional, user-started feature. The Android app reads the
   user's liked videos and their own playlists once, on the device, to find the artists of music
   they like, so the songs the app suggests fit their taste. Only artist names are kept, on the
   device; up to 10 names are sent with the user's own requests and not stored. The user can
   disconnect at any time, which deletes the names and revokes access."
4. Demo video: Settings > Connect YouTube > the app's explanation > Google's consent screen (show
   the browser URL with the client ID, or the account picker) > the result line in Settings >
   Disconnect.

Sensitive-scope reviews typically take a few weeks. Until then keep the option hidden in release
builds (don't set `honey.youtubeConnect`), and everything else in the app works without it.

If verification is refused, the fallback is already there: onboarding artists, thumbs, and
"What you play" (which needs no Google account) teach the same taste.
