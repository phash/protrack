import { expect, test } from '@playwright/test';

test('Seite lädt ohne Konsolenfehler und zeigt die main-Landmarke', async ({ page }) => {
  const problems: string[] = [];
  page.on('console', (m) => {
    if (m.type() === 'error' || m.type() === 'warning') problems.push(m.text());
  });
  page.on('pageerror', (e) => problems.push(String(e)));
  await page.goto('/');
  await expect(page.getByRole('main')).toHaveCount(1);
  await expect(page.locator('html')).toHaveAttribute('lang', 'de');
  await expect(page.getByRole('heading', { level: 1, name: 'ProTrack' })).toBeVisible();
  await expect(page).toHaveTitle('ProTrack');
  expect(problems).toEqual([]);
});
