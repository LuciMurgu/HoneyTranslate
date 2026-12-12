// Site-wide settings. Change values here, not in the pages.

/** How the name is written in text (Lucian's choice, Dec 2026). The joined form is only for the logo and the domain. */
export const BRAND = 'Honey Translate';

export const SITE_URL = 'https://honeytranslate.com';

const PLAY_APP_ID = 'com.honeytranslate.app';

/** Google Play link with UTM tags so Play Console shows installs that came from the site. */
export function playUrl(lang: 'en' | 'ro', placement: string): string {
  const p = new URLSearchParams({
    id: PLAY_APP_ID,
    hl: lang,
    utm_source: 'honeytranslate.com',
    utm_medium: 'website',
    utm_campaign: placement,
  });
  return `https://play.google.com/store/apps/details?${p.toString()}`;
}

/** Public contact address. TODO: create this mailbox (or a forward) before launch. */
export const SUPPORT_EMAIL = 'support@honeytranslate.com';

/**
 * Company details for the footer and Terms (Legea 365/2002).
 * TODO(Lucian): replace the bracketed placeholders with the real values.
 */
export const COMPANY = {
  name: 'Machine Learning Algorithm (MLA)',
  cui: '[CUI]',
  regCom: '[J00/0000/0000]',
  address: '[Registered address, city, Romania]',
};

/**
 * Optional services. Leave empty to turn them off; the site still works.
 * Set them as environment variables at build time (see website/README.md).
 */
export const FORM_WAITLIST = import.meta.env.PUBLIC_FORM_WAITLIST ?? ''; // e.g. https://formspree.io/f/xxxx
export const FORM_CONTACT = import.meta.env.PUBLIC_FORM_CONTACT ?? '';
export const PLAUSIBLE_DOMAIN = import.meta.env.PUBLIC_PLAUSIBLE_DOMAIN ?? ''; // e.g. honeytranslate.com
export const UMAMI_WEBSITE_ID = import.meta.env.PUBLIC_UMAMI_WEBSITE_ID ?? '';
