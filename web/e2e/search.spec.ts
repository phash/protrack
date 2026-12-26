import { expect, test, type Page } from '@playwright/test';

const option = (id: string, name: string, workflow: string | null = null) => ({
  id,
  name,
  archived: false,
  category: null,
  workflow,
  project: null,
});
const CHOICE = ['eq', 'ne', 'in', 'notIn'];
const field = (name: string, dataType: string, ops: string[], options: object[] = []) => ({
  field: name,
  name: null,
  dataType,
  ops,
  options,
});
const FIELDS = [
  field('status', 'id', CHOICE, [
    option('s-1', 'Offen', 'Einfach'),
    option('s-2', 'Offen', 'Lieferung'),
    option('s-3', 'Erledigt', 'Einfach'),
  ]),
  field('statusCategory', 'status_category', CHOICE),
  field('owner', 'user', [...CHOICE, 'empty', 'notEmpty']),
  field('text', 'search', ['matches']),
  field('changed', 'changes', ['matches']),
];
const ticket = (number: number) => ({
  id: `w-${number}`,
  projectKey: 'PT',
  number,
  title: `Drucker ${number}`,
  type: { id: 't', name: 'Aufgabe' },
  parent: null,
  status: { id: 's-1', name: 'Offen', category: 'open' },
  priority: null,
  owner: null,
});

interface Body {
  where?: object;
  after?: string;
  count?: boolean;
}

/** Server der Abfragen im Speicher; der Lauf hat kein Backend. Ohne Filter 60 Treffer in zwei Seiten, mit Filter einer. */
async function mockApi(page: Page): Promise<Body[]> {
  const queries: Body[] = [];
  await page
    .context()
    .addCookies([{ name: 'XSRF-TOKEN', value: 't', domain: '127.0.0.1', path: '/' }]);
  await page.route('**/api/v1/**', async (route) => {
    const path = new URL(route.request().url()).pathname.replace('/api/v1', '');
    if (path === '/session') {
      return route.fulfill({
        json: { id: 'u', login: 'ada', displayName: 'Ada', isAdmin: false },
      });
    }
    if (path === '/tokens') return route.fulfill({ json: [] });
    if (path.endsWith('/query-fields')) return route.fulfill({ json: FIELDS });
    if (path.endsWith('/query-people')) return route.fulfill({ json: [] });
    const body = route.request().postDataJSON() as Body;
    queries.push(body);
    if (body.where !== undefined) {
      return route.fulfill({
        json: { rows: [ticket(7)], next: null, count: { value: 1, more: false } },
      });
    }
    const all = Array.from({ length: 60 }, (_, i) => ticket(i + 1));
    return route.fulfill({
      json:
        body.after === undefined
          ? { rows: all.slice(0, 50), next: 'c', count: { value: 60, more: false } }
          : { rows: all.slice(50), next: null, count: null },
    });
  });
  return queries;
}

test('suchen, filtern, Zurück und Neuladen, nur mit der Tastatur', async ({ page }) => {
  const queries = await mockApi(page);
  await page.goto('/konto');
  await page.getByRole('link', { name: 'Suche' }).press('Enter');
  const status = page.getByTestId('result-status');
  await expect(status).toHaveText('60 Treffer, 50 davon gezeigt.');
  await page.getByRole('button', { name: 'Weitere laden' }).press('Enter');
  await expect(status).toHaveText('60 Treffer.');
  await expect(page.getByRole('region', { name: 'Trefferliste' })).toBeFocused();

  await page.getByRole('searchbox', { name: 'Suchtext' }).focus();
  await page.keyboard.type('drucker -toner');
  await page.keyboard.press('Enter');
  await expect(status).toHaveText('1 Treffer.');
  expect(decodeURIComponent(new URL(page.url()).hash)).toContain('drucker -toner');
  expect(new URL(page.url()).search).toBe('');

  await page.getByRole('button', { name: 'Bedingung hinzufügen' }).press('Enter');
  const row = page.getByRole('group', { name: 'Bedingung 1', exact: true });
  await expect(row.getByLabel('Feld')).toBeFocused();
  await row.getByLabel('Feld').selectOption({ label: 'Status' });
  await row.getByLabel('Vergleich').selectOption({ label: 'ist nicht (oder leer)' });
  await row.getByRole('checkbox', { name: 'Offen' }).press('Space');
  await page.getByRole('button', { name: 'Suchen' }).press('Enter');
  const filtered = {
    and: [
      { field: 'text', op: 'matches', value: 'drucker -toner' },
      { field: 'status', op: 'notIn', value: ['s-1', 's-2'] },
    ],
  };
  await expect.poll(() => queries.at(-1)?.where).toEqual(filtered);

  await page.goBack();
  await expect(row).toBeHidden();
  await expect(page.getByRole('searchbox')).toHaveValue('drucker -toner');
  await page.goForward();
  await expect(row.getByRole('checkbox', { name: 'Offen' })).toBeChecked();
  const before = queries.length;
  await page.reload();
  await expect(row.getByRole('checkbox', { name: 'Offen' })).toBeChecked();
  await expect.poll(() => queries.length).toBeGreaterThan(before);
  expect(queries.at(-1)?.where).toEqual(filtered);
});

test('eine von Hand geänderte Adresse in derselben Seite gilt sofort; Unlesbares wird gemeldet', async ({
  page,
}) => {
  const queries = await mockApi(page);
  await page.goto('/suche');
  await expect(page.getByTestId('result-status')).toHaveText(/60 Treffer/);
  const where = { field: 'owner', op: 'empty' };
  await page.evaluate((filter) => {
    location.hash = `#q=${encodeURIComponent(filter)}`;
  }, JSON.stringify({ where }));
  await expect(page.getByTestId('result-status')).toHaveText('1 Treffer.');
  expect(queries.at(-1)?.where).toEqual(where);
  await page.evaluate(() => {
    location.hash = '#q=%7B%22wo%22';
  });
  await expect(page.getByRole('alert')).toContainText('nicht lesbar');
  await expect(page.getByRole('row')).toHaveCount(0);
});
