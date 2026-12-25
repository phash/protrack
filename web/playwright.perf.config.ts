import { defineConfig } from '@playwright/test';
import { previewPort } from './previewPort';

const port = previewPort();
const baseURL = `http://127.0.0.1:${port}`;

// Messung GANTT (Aufgabe 38): ein Arbeiter, keine Wiederholung, Sprache, Zeitzone und
// webServer wie playwright.config.ts.
export default defineConfig({
  testDir: 'perf/node',
  testMatch: '*.perf.ts',
  workers: 1,
  retries: 0,
  timeout: 900_000,
  use: {
    baseURL,
    locale: 'de-DE',
    timezoneId: 'Europe/Berlin',
    viewport: { width: 1920, height: 1080 },
    deviceScaleFactor: 1,
  },
  webServer: {
    command: `pnpm run build && pnpm exec vite preview --port ${port}`,
    url: baseURL,
    reuseExistingServer: false,
  },
});
