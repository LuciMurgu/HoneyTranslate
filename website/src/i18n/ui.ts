export type Lang = 'en' | 'ro';
export const LANGS: Lang[] = ['en', 'ro'];

/** Path of a page in a language. `slug` is '' for home or e.g. 'privacy'. */
export function pathFor(lang: Lang, slug: string): string {
  const base = lang === 'en' ? '/' : '/ro/';
  return slug ? `${base}${slug}` : base;
}

export const ui = {
  en: {
    htmlLang: 'en',
    skip: 'Skip to content',
    nav: { how: 'How it works', privacy: 'Privacy', support: 'Support' },
    switchLabel: 'Română',
    switchAria: 'Citește în română',
    play: 'Get it on Google Play',
    playSmall: 'Get it on',
    playBig: 'Google Play',
    aiNote:
      'Summaries and songs are made by AI and can be wrong. Honey Translate never gives advice and is not a counselling or medical service. If you or someone else is in danger, contact local emergency services.',
    footer: {
      product: 'Product',
      legal: 'Legal',
      terms: 'Terms of use',
      privacy: 'Privacy policy',
      support: 'Support',
      how: 'How it works',
      company: 'Honey Translate is made by',
      cui: 'CUI',
      regCom: 'Trade Register no.',
      address: 'Registered office',
      contact: 'Contact',
      anpc: 'Consumer disputes (ANPC SAL)',
      trademark: 'Google Play and the Google Play logo are trademarks of Google LLC.',
    },
    waitlist: {
      title: 'On iPhone?',
      text: 'Honey Translate is on Android first. Leave your email and we will write once, when the iPhone version is ready.',
      label: 'Email address',
      button: 'Join the iPhone waitlist',
      consent: 'We use your email only for this one message, then delete it.',
      fallback: 'Email us to join the iPhone waitlist',
    },
  },
  ro: {
    htmlLang: 'ro',
    skip: 'Sari la conținut',
    nav: { how: 'Cum funcționează', privacy: 'Confidențialitate', support: 'Ajutor' },
    switchLabel: 'English',
    switchAria: 'Read in English',
    play: 'Descarcă din Google Play',
    playSmall: 'Descarcă din',
    playBig: 'Google Play',
    aiNote:
      'Rezumatele și melodiile sunt făcute de AI și pot greși. Honey Translate nu dă niciodată sfaturi și nu este un serviciu de consiliere sau medical. Dacă tu sau altcineva sunteți în pericol, sunați la 112.',
    footer: {
      product: 'Produs',
      legal: 'Informații legale',
      terms: 'Termeni de utilizare',
      privacy: 'Politica de confidențialitate',
      support: 'Ajutor',
      how: 'Cum funcționează',
      company: 'Honey Translate este realizat de',
      cui: 'CUI',
      regCom: 'Nr. Reg. Com.',
      address: 'Sediul social',
      contact: 'Contact',
      anpc: 'Soluționarea alternativă a litigiilor (ANPC SAL)',
      trademark: 'Google Play și sigla Google Play sunt mărci comerciale ale Google LLC.',
    },
    waitlist: {
      title: 'Ai iPhone?',
      text: 'Honey Translate apare întâi pe Android. Lasă-ne adresa de email și îți scriem o singură dată, când e gata versiunea pentru iPhone.',
      label: 'Adresa de email',
      button: 'Intră pe lista de așteptare iPhone',
      consent: 'Folosim adresa doar pentru acest mesaj, apoi o ștergem.',
      fallback: 'Scrie-ne ca să intri pe lista de așteptare iPhone',
    },
  },
} as const;
