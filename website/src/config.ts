// Site-wide settings. Change values here, not in the pages.

/** How the name is written in text (Lucian's choice, Dec 2026). The joined form is only for the logo and the domain. */
export const BRAND = 'Honey Translate';

export const SITE_URL = 'https://honeytranslate.com';

const PLAY_APP_ID = 'com.honeytranslate.app';

/**
 * Is the Google Play listing public (live, or open for pre-registration)?
 * While it is not, every Play button becomes "Coming soon to Android" and opens the notify-me form,
 * so visitors never land on Play's "Not found" page.
 * Turn on by setting the build variable PUBLIC_PLAY_LIVE=true (see website/README.md).
 */
export const PLAY_LIVE = (import.meta.env.PUBLIC_PLAY_LIVE ?? '') === 'true';

/**
 * Google Play link. UTM tags go in the `referrer` parameter, which is what Play Console and the
 * Install Referrer API read, so installs can be traced back to the site and to the button.
 */
export function playUrl(lang: 'en' | 'ro', placement: string): string {
  const referrer = new URLSearchParams({
    utm_source: 'honeytranslate.com',
    utm_medium: 'website',
    utm_campaign: 'site',
    utm_content: placement,
  }).toString();
  const p = new URLSearchParams({ id: PLAY_APP_ID, hl: lang, referrer });
  return `https://play.google.com/store/apps/details?${p.toString()}`;
}

/** Public contact address. TODO(Lucian): create this mailbox (or a forward) before launch. */
export const SUPPORT_EMAIL = 'support@honeytranslate.com';

/**
 * Company details for the footer and Terms (Legea 365/2002, art. 5).
 * TODO(Lucian): replace the bracketed placeholders with the real values.
 * Values still in [brackets] are hidden on the site and print a warning at build time.
 */
export const COMPANY = {
  name: 'Machine Learning Algorithm (MLA)',
  cui: '[CUI]',
  regCom: '[J00/0000/0000]',
  address: '[Registered address, city, Romania]',
};

/** True when a COMPANY value is still a placeholder. */
export const isPlaceholder = (v: string) => /^\[.*\]$/.test(v.trim());

const missing = Object.entries(COMPANY).filter(([, v]) => isPlaceholder(v)).map(([k]) => k);
if (missing.length && typeof process !== 'undefined') {
  console.warn(`[honeytranslate] COMPANY placeholders still set in src/config.ts: ${missing.join(', ')} (hidden on the site, required by law before launch)`);
}

/**
 * Optional services. Leave empty to turn them off; the site still works.
 * Set them as environment variables at build time (see website/README.md).
 * FORM_WAITLIST receives both the Android notify-me and the iPhone waitlist (field "list").
 */
export const FORM_WAITLIST = import.meta.env.PUBLIC_FORM_WAITLIST ?? ''; // e.g. https://formspree.io/f/xxxx
export const FORM_CONTACT = import.meta.env.PUBLIC_FORM_CONTACT ?? '';
export const PLAUSIBLE_DOMAIN = import.meta.env.PUBLIC_PLAUSIBLE_DOMAIN ?? ''; // e.g. honeytranslate.com
export const UMAMI_WEBSITE_ID = import.meta.env.PUBLIC_UMAMI_WEBSITE_ID ?? '';

/** Origin of a configured URL, for the Content-Security-Policy. */
export const originOf = (u: string) => { try { return new URL(u).origin; } catch { return ''; } };
