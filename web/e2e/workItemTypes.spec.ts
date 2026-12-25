import { expect, test, type Page } from '@playwright/test';

interface TypeBody {
  key?: string;
  name: string;
  icon: string;
  capabilities: string[];
  parentTypeIds: string[];
  mayBeRoot: boolean;
}

const PHASE = {
  id: 't-phase',
  key: 'phase',
  name: 'Phase',
  icon: 'phase',
  projectId: null,
  isFixed: true,
  mayBeRoot: true,
  capabilities: ['schedulable', 'container'],
  parentTypeIds: ['t-phase'],
  inUse: false,
};

/** Server der Typen im Speicher; der Lauf hat kein Backend. */
async function mockApi(page: Page): Promise<void> {
  let types = [PHASE];
  await page
    .context()
    .addCookies([{ name: 'XSRF-TOKEN', value: 't', domain: '127.0.0.1', path: '/' }]);
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname;
    if (path === '/api/v1/session') {
      return route.fulfill({
        json: { id: 'r', login: 'root', displayName: 'Root', isAdmin: true },
      });
    }
    if (!path.startsWith('/api/v1/admin/work-item-types')) return route.fulfill({ status: 404 });
    const id = path.split('/')[5];
    switch (request.method()) {
      case 'POST': {
        const body = request.postDataJSON() as TypeBody & { key: string };
        const created = { ...PHASE, ...body, id: 't-new', isFixed: false };
        types = [...types, created];
        return route.fulfill({ status: 201, json: created });
      }
      case 'PATCH': {
        const body = request.postDataJSON() as TypeBody;
        types = types.map((type) => (type.id === id ? { ...type, ...body } : type));
        return route.fulfill({ json: types.find((type) => type.id === id) });
      }
      case 'DELETE':
        types = types.filter((type) => type.id !== id);
        return route.fulfill({ status: 204 });
      default:
        return route.fulfill({ json: types });
    }
  });
}

test('freien Typ anlegen, bearbeiten und löschen', async ({ page }) => {
  await mockApi(page);
  await page.goto('/verwaltung/typen');

  // Anlegen nur mit der Tastatur.
  await page.getByRole('button', { name: 'Typ anlegen' }).press('Enter');
  const create = page.getByRole('dialog', { name: 'Typ anlegen' });
  await expect(create.getByLabel('Schlüssel', { exact: true })).toBeFocused();
  await page.keyboard.type('change');
  await page.keyboard.press('Tab');
  await page.keyboard.type('Änderung');
  await create.getByRole('checkbox', { name: 'Terminierbar' }).press('Space');
  await create.getByRole('checkbox', { name: 'Phase (phase)' }).press('Space');
  await create.getByRole('button', { name: 'Anlegen' }).press('Enter');
  await expect(create).toBeHidden();
  const free = page.getByRole('table', { name: 'Freie Typen' });
  await expect(free.getByRole('row', { name: /Änderung/ })).toContainText('Terminierbar');

  await page.getByRole('button', { name: 'Bearbeiten: Änderung' }).click();
  const edit = page.getByRole('dialog', { name: 'Typ bearbeiten' });
  await edit.getByLabel('Name', { exact: true }).fill('Änderungsantrag');
  await edit.getByRole('radio', { name: 'Zahnrad' }).check();
  await edit.getByRole('button', { name: 'Speichern' }).click();
  await expect(edit).toBeHidden();
  const row = free.getByRole('row', { name: /Änderungsantrag/ });
  await expect(row.getByRole('img', { name: 'Zahnrad' })).toBeVisible();
  await expect(page.getByRole('button', { name: 'Bearbeiten: Änderungsantrag' })).toBeFocused();

  await page.getByRole('button', { name: 'Löschen: Änderungsantrag' }).click();
  await page
    .getByRole('dialog', { name: 'Typ löschen?' })
    .getByRole('button', { name: 'Endgültig löschen' })
    .click();
  await expect(page.getByText('Es gibt noch keine freien Typen.')).toBeVisible();
  await expect(page.getByRole('rowheader', { name: /Phase/ })).toBeVisible();
});

test('gescheitertes Speichern per Tastatur lässt den Fokus im Dialog', async ({ page }) => {
  await mockApi(page);
  let answer: () => void = () => undefined;
  const released = new Promise<void>((resolve) => {
    answer = resolve;
  });
  let posts = 0;
  await page.route('**/api/v1/admin/work-item-types', async (route) => {
    if (route.request().method() !== 'POST') {
      // Nach dem Fehler zeigt die Liste den Typ, der den Schlüssel inzwischen belegt.
      const taken = { ...PHASE, id: 't-taken', key: 'change', name: 'Fremd', isFixed: false };
      return posts === 0 ? route.fallback() : route.fulfill({ json: [PHASE, taken] });
    }
    posts += 1;
    await released;
    return route.fulfill({
      status: 409,
      contentType: 'application/problem+json',
      json: { type: 'about:blank', title: 'x', status: 409, key: 'type.keyTaken' },
    });
  });
  await page.goto('/verwaltung/typen');

  const opener = page.getByRole('button', { name: 'Typ anlegen' });
  await opener.press('Enter');
  const dialog = page.getByRole('dialog', { name: 'Typ anlegen' });
  await page.keyboard.type('change');
  await page.keyboard.press('Tab');
  await page.keyboard.type('Änderung');
  const save = dialog.getByRole('button', { name: 'Anlegen' });
  await save.press('Enter');
  await expect.poll(() => posts).toBe(1);
  // Vor der Antwort: Der Knopf ist sichtbar gesperrt und hält den Fokus.
  await expect(save).toHaveAttribute('aria-disabled', 'true');
  await expect(save).toBeFocused();
  await expect(save).toHaveCSS('cursor', 'not-allowed');
  await expect(save).toHaveCSS('border-style', 'dashed');
  await page.keyboard.press('Enter');
  answer();
  await expect(dialog.getByRole('alert')).toHaveText('Dieser Typschlüssel ist schon vergeben.');
  await expect(page.getByRole('rowheader', { name: /Fremd/ })).toBeAttached();
  await expect(save).toBeFocused();
  expect(posts).toBe(1);
  await expect(dialog.getByLabel('Name', { exact: true })).toHaveValue('Änderung');
  await page.keyboard.press('Escape');
  await expect(dialog).toBeHidden();
  await expect(opener).toBeFocused();
});
