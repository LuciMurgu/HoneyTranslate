// @ts-check
import { defineConfig } from 'astro/config';
import sitemap from '@astrojs/sitemap';
import tailwindcss from '@tailwindcss/vite';

export default defineConfig({
  site: 'https://honeytranslate.com',
  trailingSlash: 'ignore',
  i18n: {
    defaultLocale: 'en',
    locales: ['en', 'ro'],
    routing: { prefixDefaultLocale: false },
  },
  integrations: [
    sitemap({
      i18n: { defaultLocale: 'en', locales: { en: 'en', ro: 'ro' } },
    }),
  ],
  // Scripts as files (never inline), so the Content-Security-Policy can stay strict.
  vite: { plugins: [tailwindcss()], build: { assetsInlineLimit: 0 } },
});
