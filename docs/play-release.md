# Getting Honey Translate onto Google Play (phone only, no laptop)

Everything below works in Chrome on a phone. Where a page looks cut down, open Chrome's ⋮ menu
and tick **Desktop site**. GitHub builds and signs the app; you never handle a key file.

## Waiting times Google imposes (checked December 2026)

| Step | Who | Typical wait |
|---|---|---|
| Internal testing (you + up to 100 people) | Google | none: installable within minutes, no review |
| First closed-test release review | Google | a few hours to a few days (up to about 7) |
| **12 testers opted in for 14 days in a row** (personal accounts created after 13 Nov 2023) | testers | **14 days**, fixed |
| "Apply for production" review | Google | usually 7 days or less |
| First production release review | Google | usually hours to a few days |

So from the day the closed test goes live, production is about **3 to 4 weeks** away.
Testers who leave before day 14 don't count, and an opt-out and back in restarts their 14 days.
Invite 15 to 20 people so a few drop-outs don't reset the clock.

Sources: [App testing requirements for new personal developer accounts](https://support.google.com/googleplay/android-developer/answer/14151465),
[Target API level requirements](https://support.google.com/googleplay/android-developer/answer/11926878)
(new apps must target Android 16 / API 36; the app does).

## Part 1. GitHub: three secrets and the privacy page (about 5 minutes)

Secrets are typed into GitHub once and are never shown again, not even to you.

1. Open **https://github.com/LuciMurgu/HoneyTranslate/settings/secrets/actions/new**
2. *Name*: `HONEY_SERVER_URL`. *Secret*: `https://honey-translate.onrender.com` Tap **Add secret**.
3. Open the same link again. *Name*: `HONEY_APP_KEY`. *Secret*: Render dashboard >
   honey-translate > **Environment** > the value of `HONEY_APP_KEY` (tap the eye, then copy).
   Tap **Add secret**.
4. Open the same link again. *Name*: `HONEY_UPLOAD_KEY_PASSWORD`. *Secret*: a long password
   you make up (for example five random words). Save it in your password manager too.
   Tap **Add secret**.
5. Check: **https://github.com/LuciMurgu/HoneyTranslate/settings/secrets/actions** must list
   all three names (plus any others). Names must match exactly, capital letters included.
6. Privacy page: open **https://github.com/LuciMurgu/HoneyTranslate/settings/pages**.
   Under *Build and deployment*: Source **Deploy from a branch**, Branch
   **claude/project-thread-kw14gj**, folder **/docs**, **Save**. After about two minutes
   https://lucimurgu.github.io/HoneyTranslate/privacy-policy.html opens.
   (After the code is merged, switch the branch here to `main`.)

Then tell Claude "secrets added". Claude starts the build; the signed bundle appears as a
private draft release named **Play bundle 0.2.N** on
https://github.com/LuciMurgu/HoneyTranslate/releases (only you can see drafts).

**What the upload-key password does.** Google Play signs the app that reaches phones with its
own key (Play App Signing, mandatory for new apps). GitHub only needs an *upload key* to prove
uploads come from you. The first build creates that key, encrypts it with your password and
keeps it in a private draft release called **upload-key**. Never delete that release. If it or
the password is ever lost, nothing breaks for users: Play support resets the upload key in a
couple of days.

## Part 2. Play Console: create the app and the first test (about 30 to 45 minutes)

Open **https://play.google.com/console** (Desktop site on).

### 2a. Create the app
**Home > Create app**: App name `Honey Translate` · Default language **English (United
States)** · **App** · **Free** · tick both declarations · **Create app**.
(Free still allows the optional song purchase.)

### 2b. App content (Dashboard > "Set up your app", or Policy > App content)
Answers that match the app (details in `play-store-checklist.md`):
- **Privacy policy**: `https://lucimurgu.github.io/HoneyTranslate/privacy-policy.html`
- **App access**: All functionality is available without special access.
- **Ads**: No.
- **Content rating**: start the questionnaire, category **Utility, Productivity,
  Communication or Other**. Violence, sexuality, language, drugs, gambling: No. Users
  interact or share content with each other: No. Shares location: No. Digital purchases:
  **Yes**. If asked about AI-generated content: **Yes**.
- **Target audience**: **18 and over** only.
- **News app**: No. **Government app**: No. **Financial features**: none.
- **Health apps**: none of the health features. (Pulse is left out of Play builds for now, so
  no Health Connect declaration is needed.)
- **Advertising ID**: No.
- **Data safety**: answer from the table in `play-store-checklist.md`, section 3. Short form:
  data encrypted in transit Yes; deletion possible Yes; collected: Messages (ephemeral,
  required, App functionality), Name of the sender (ephemeral), Photos (shared chat
  screenshots: ephemeral, optional, App functionality), Other user-generated content
  (optional, App functionality and Personalization), Device or other IDs (install token,
  Fraud prevention and security). Nothing is shared or sold.

### 2c. Store listing
**Grow users > Store presence > Main store listing**. Paste the texts from
`store-listing.md` and upload the images (project files folder **play-store**, or
`docs/play-listing/` in the repo): icon, feature graphic, the 4 phone screenshots.
**Store settings**: category **Communication**, contact email (shown publicly). **Save**.

### 2d. Internal testing (your own phone first)
1. On your phone, open https://github.com/LuciMurgu/HoneyTranslate/releases, open the draft
   **Play bundle …**, tap the `.aab` file to download it.
2. Play Console > **Test and release > Testing > Internal testing > Create new release**.
   If asked about app signing, keep **Google-generated key** (Play App Signing).
3. **Upload** the `.aab` from Downloads. Release notes: from `store-listing.md`. **Next >
   Save and publish**.
4. **Testers** tab > **Create email list** "Honey testers", add your Gmail address and
   the testers' addresses (one per line) > **Save**. Copy the **join on the web** link.
5. On the Pixel: open the link, **Accept**, then **Download it on Google Play**.

### 2e. Closed test (starts the 14 days)
1. **Test and release > Testing > Closed testing > Alpha > Create release > Add from
   library**, pick the same bundle > **Next > Save**.
2. **Countries / regions**: add Romania and the countries your testers are in.
   **Testers**: tick the "Honey testers" list. Add a feedback email.
3. **Publishing overview > Send changes for review**.
4. After approval, send the closed-test **join link** to every tester, with the
   note for testers from `store-listing.md`. Each one must tap
   **Become a tester** and install. The 14 days start once 12 are opted in.

Ask testers to really use it a few times (share a long message, open a summary, report one
that seems off). "Apply for production" asks how testers used it and what you changed.

## Part 3. Automatic uploads from GitHub (about 10 minutes, any time after 2d)

After this, every new version goes to Play without downloads or uploads by hand.

1. Open **https://shell.cloud.google.com** (same Google account as Play Console; accept the
   terms the first time).
2. Paste this one line and press Enter:
   ```
   bash <(curl -fsSL https://raw.githubusercontent.com/LuciMurgu/HoneyTranslate/claude/project-thread-kw14gj/tools/play/setup-cloud.sh)
   ```
   If it asks to authorize Cloud Shell, tap **Authorize**.
3. It ends with two lines starting `PLAY_WIF_PROVIDER=` and `PLAY_SERVICE_ACCOUNT=`. Copy
   them and paste them to Claude (they are not secret).
4. Play Console > **Users and permissions > Invite new users**: the e-mail address it printed
   (`play-uploader@…`). **App permissions > Add app > Honey Translate**, tick **Release apps
   to testing tracks** and **Manage testing tracks and edit tester lists** > **Invite user**.

How it works: there is no key file. GitHub proves to Google that the request comes from a
workflow in this repository (Workload Identity Federation), and only that repository is
accepted.

## Part 4. Production

When the closed test has had 12+ testers for 14 days: **Dashboard > Apply for production**,
answer the three sections, **Apply**. After approval, create the production release from the
same bundle.

## Later, before production
- Replace the free Render server (see "Server for testers" in `play-store-checklist.md`).
- Song downloads: payments profile and the `song_download` product (`song-sales.md`). Add
  testers under **Settings > License testing** so their test purchases are free.
- Trader status: personal accounts that declared themselves traders have their address and
  phone shown on the store listing from 1 March 2027
  ([Google](https://support.google.com/googleplay/android-developer/answer/17594752)).
