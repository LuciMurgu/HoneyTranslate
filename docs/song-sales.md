# Selling made songs ("Keep this song", $2.99)

Listening to a made song inside the app is free (within the daily song caps). Under the player,
**Keep this song · $2.99** saves the MP3 to the phone's Music/Honey Translate folder, where it stays
after the 7-day summary is deleted, and can be shared. Each download is one purchase.

## How it's built

- Google Play Billing (Play requires it for digital goods sold in an Android app). One
  **consumable one-time product**, id `song_download`, bought once per download. The song's
  history id rides along as the purchase's obfuscated profile id.
- After Play says "purchased", the app saves the file, then consumes the purchase. If saving fails,
  the purchase stays open and the app retries on the next launch; a purchase that is never
  consumed or acknowledged is **refunded automatically by Play after 3 days**.
- Test builds (the phone-test APK) use a no-charge stand-in labelled "(test, no charge)", so the
  whole flow can be tried now. Release builds use Play. `-Phoney.playBilling=true` makes a debug
  build use real Play Billing (for license testers).
- Server switches in `/v1/song/options`: `HONEY_SELL_INSTRUMENTAL` (default on) and
  `HONEY_SELL_SUNG` (default **off**, see terms below).
- The file name and media tags say it's AI-made ("… (AI song) …", artist "Honey Translate
  (AI-generated)").

## Terms checked (December 2026)

- **Stability AI (instrumentals):** its Terms of Service assign the output rights to the
  customer, outputs aren't restricted from resale, and it forbids presenting output as
  human-made and removing AI watermarks or content credentials. Free under its Community licence
  until $1M a year in revenue, then an Enterprise licence. OK to sell, with the AI label.
- **Google Lyria (songs with words):** Google doesn't claim ownership of Gemini API output, but the
  Google APIs Terms (section 5e) restrict selling or distributing content returned by an API unless
  authorized, and Google hasn't publicly clarified this for Lyria (developer forum questions from
  Oct-Nov 2026 are unanswered). Lyria 3.5 is also a preview model. So sung songs are **not for sale
  by default**; turn on `HONEY_SELL_SUNG=1` only after Google confirms in writing (ask through
  Google Cloud / AI Studio support). Lyria files also carry Google's SynthID watermark.
- **Google Play:** digital goods must use Play Billing; Google's service fee is 15% on the first
  $1M of earnings each year (30% above), so a $2.99 sale nets about $2.54 before VAT, which Google
  collects and remits in most countries (so the net in the EU is lower: about $2.10 at 19% VAT).

## Privacy

- Nothing about the purchase is sent to our server in the test phase (Play checks it on the
  phone). Google Play processes the payment; we see orders in the Play Console.
- By default a song's words are the AI's retelling of the summary, with none of the sender's words.
  Only with the reader's "Use words from the message" opt-in can a song include a short phrase of
  theirs; such songs are marked personal use in the app, the purchase sheet and the file name
  ("… (AI song, personal use) …").

## Before charging real money (Lucian)

1. Google Play Console: create the developer account (one-time $25) if not done, and the app.
2. **Payments profile**: Play Console > Setup > Payments profile (merchant account: legal name,
   address, bank account, tax info). Needed before any paid product can be created.
3. Upload a build with Play Billing (release, or debug with `-Phoney.playBilling=true`) to the
   **internal testing** track. Products can only be created after a build with the BILLING
   permission is uploaded.
4. Monetize > Products > **One-time products** > Create: product id `song_download`, name "Song
   download", one purchase option, **Buy**, price **$2.99** (let Play set local prices), activate.
5. Add your Google account as a **license tester** (Setup > License testing) to buy without being
   charged.
6. Store listing: Play shows "In-app purchases" automatically once the product is live; mention
   "Keep a song for $2.99" in the description; Data safety answers below.
7. Before a public launch: verify purchase tokens on the server with the Play Developer API
   (`purchases.products.get`, service account with Play Console access) and listen to **voided
   purchases** for refunds. The interface already allows it; it's left out of the test phase.

## Refunds

Within 48 hours a buyer can request a refund from Google Play directly; after that, from us in
the Play Console (Order management). A refunded download can't be taken back from the phone,
which is acceptable at this price; voided-purchase checks (step 7) help spot abuse.
