# HoneyTranslate.com website

The business site for the HoneyTranslate Android app: five static pages in English (`/`) and
Romanian (`/ro/`). Built with [Astro](https://astro.build) and Tailwind CSS. Fonts (Fraunces,
Atkinson Hyperlegible Next) are self-hosted from npm, so no request goes to Google Fonts.

## Run it

```bash
cd website
npm install
npm run dev      # http://localhost:4321
npm run build    # static files in website/dist
```

Needs Node 22.12 or newer.

## Where things live

| What | File |
|---|---|
| Name, Play link, support email, company details, optional services | `src/config.ts` |
| Brand colours (light and dark) and fonts | `src/styles/global.css` |
| Header, footer, SEO and hreflang tags | `src/layouts/Base.astro` |
| Page copy, both languages side by side | `src/views/*.astro` |
| Shared labels (nav, footer, waitlist) | `src/i18n/ui.ts` |
| Full privacy policy | `src/content/privacy-policy.md` (English) and `src/content/privacy-policy.ro.md` (Romanian). The English one started as a copy of `docs/privacy-policy.md` on the app branches; keep all three in sync. |
| Kitchen opera film (720p MP4, poster) | `public/video/`, shown by `src/components/VideoStage.astro`. Re-encode a new cut with `ffmpeg -i in.mp4 -vf scale=1280:-2 -c:v libx264 -preset slow -crf 27 -tune animation -pix_fmt yuv420p -movflags +faststart -c:a aac -b:a 96k kitchen-opera-720.mp4`. |
| Social preview images and app icon | `public/og-image.png`, `public/og-image-ro.png`, `public/apple-touch-icon.png` |

Each file in `src/pages/` (and `src/pages/ro/`) just renders a view with a language.

## Before launch

- Fill in `COMPANY` in `src/config.ts` (CUI, Trade Register number, registered address). Values still in
  `[brackets]` are hidden on the site and print a warning during the build.
- Contact is the developer Gmail for now (`SUPPORT_EMAIL` in `src/config.ts`). To switch to
  `support@honeytranslate.com`, set up a forward to that Gmail first, test it, then change
  `SUPPORT_EMAIL` and the two privacy-policy files.
- Have a native speaker check the Romanian copy, and a lawyer check the Terms and privacy policy.
- When the Play listing is public (live or open for pre-registration), set `PUBLIC_PLAY_LIVE=true`.

## Optional services (build-time variables)

All are off when empty. Set them as repository variables (Settings > Secrets and variables >
Actions > Variables) or in a local `.env` file.

| Variable | Turns on |
|---|---|
| `PUBLIC_PLAY_LIVE` | `true` once the Google Play listing is public. Until then every Play button reads "Coming soon to Android · Get notified" and opens the notify-me form, instead of Play's "Not found" page. |
| `PUBLIC_FORM_WAITLIST` | Notify-me form (Android and iPhone before launch, iPhone only after), e.g. a Formspree endpoint. Fields: `email`, `list` (`android-en`, `iphone-ro`...), `lang`. Without it, the button opens an email. |
| `PUBLIC_FORM_CONTACT` | Contact form on the Support page |
| `PUBLIC_PLAUSIBLE_DOMAIN` | Plausible analytics (cookie-free) |
| `PUBLIC_UMAMI_WEBSITE_ID` | Umami Cloud analytics (cookie-free) |

Analytics events (both tools): `Play Click` or `Notify Click` with a `placement` (hero, after-storm,
footer-cta, how-it-works, support, privacy), and `Notify Signup` with the `list`. In Plausible, add
them as custom-event goals. Play links also carry `utm_content=<placement>` in Play's `referrer`
parameter, so Play Console can attribute installs to the button.

## Security

GitHub Pages can't send response headers, so `src/layouts/Base.astro` adds a Content-Security-Policy as
a meta tag. It allows only this site, plus the analytics and form hosts above when they are set. All
scripts are built as files (`assetsInlineLimit: 0` in `astro.config.mjs`); the one inline script is
allowed by its hash, computed at build time. For real headers (HSTS, frame-ancestors), put the domain
behind Cloudflare's proxy with header rules, or host on Cloudflare Pages or Netlify with a `_headers` file.

## Deploy (GitHub Pages)

`.github/workflows/website.yml` builds on every pull request and deploys on pushes to `main`.

1. Settings > Pages > Source: **GitHub Actions**. This replaces publishing from `docs/`. Old links such as
   lucimurgu.github.io/HoneyTranslate/privacy-policy.html then land on
   `public/privacy-policy.html`, which forwards to `/privacy`.
2. Settings > Pages > Custom domain: `honeytranslate.com` (the `CNAME` file is already in
   `public/`), then tick **Enforce HTTPS**.
3. At the domain registrar: four `A` records for the apex to 185.199.108.153, 185.199.109.153,
   185.199.110.153 and 185.199.111.153, and a `CNAME` for `www` to `lucimurgu.github.io`.
