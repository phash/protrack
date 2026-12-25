import { defineConfig, devices } from '@playwright/test';
import { previewPort } from './previewPort';

const port = previewPort();
const baseURL = `http://127.0.0.1:${port}`;

export default defineConfig({
  testDir: 'e2e',
  workers: 1,
  retries: 0,
  use: {
    baseURL,
    locale: 'de-DE',
    timezoneId: 'Europe/Berlin',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: {
    command: `pnpm run build && pnpm exec vite preview --port ${port}`,
    url: baseURL,
    reuseExistingServer: false,
  },
});
