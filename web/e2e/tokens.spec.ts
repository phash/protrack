import { expect, test, type Page } from '@playwright/test';

/** Erfunden; die Länge entspricht einem echten Token. */
const SECRET = 'ptk_NUR-EIN-TESTWERT-ohne-Zugang-0123456789abcdef';
const DAY = 24 * 60 * 60 * 1000;
const inDays = (days: number): string => new Date(Date.now() + days * DAY).toISOString();
const PROJECTS = [
  { id: 'p1', key: 'PT', name: 'Pilotprojekt', canAdminister: true, canDeployWorkflows: false },
  { id: 'p2', key: 'UM', name: 'Umzug', canAdminister: false, canDeployWorkflows: false },
];
const token = (id: string, name: string, values: object = {}) => ({
  id,
  name,
  allProjects: false,
  projectIds: ['p1'],
  actions: ['view'],
  createdAt: inDays(-3),
  expiresAt: inDays(27),
  revokedAt: null as string | null,
  lastUsedAt: null,
  valid: true,
  ...values,
});

/** Server der Tokens im Speicher; der Lauf hat kein Backend. */
async function mockApi(page: Page): Promise<{ writes: string[] }> {
  const writes: string[] = [];
  let tokens = [
    token('k1', 'Nachtlauf', { actions: ['view', 'edit'] }),
    token('k2', 'Alter Export', {
      allProjects: true,
      projectIds: null,
      expiresAt: inDays(-2),
      valid: false,
    }),
  ];
  await page
    .context()
    .addCookies([{ name: 'XSRF-TOKEN', value: 't', domain: '127.0.0.1', path: '/' }]);
  await page.route('**/api/v1/**', (route) => {
    const request = route.request();
    const path = new URL(request.url()).pathname.replace('/api/v1', '');
    if (request.method() !== 'GET') writes.push(`${request.method()} ${path}`);
    if (path === '/session') {
      return route.fulfill({
        json: { id: 'u', login: 'ada', displayName: 'Ada Beispiel', isAdmin: false },
      });
    }
    if (path === '/projects') return route.fulfill({ json: PROJECTS });
    if (path === '/tokens' && request.method() === 'POST') {
      const body = request.postDataJSON() as { name: string };
      const created = token('k9', body.name);
      tokens = [created, ...tokens];
      return route.fulfill({ status: 201, json: { token: created, secret: SECRET } });
    }
    if (path === '/tokens') return route.fulfill({ json: tokens });
    if (request.method() === 'DELETE') {
      tokens = tokens.map((t) =>
        path.endsWith(t.id) ? { ...t, revokedAt: inDays(0), valid: false } : t,
      );
      return route.fulfill({ status: 204 });
    }
    return route.fulfill({ status: 404 });
  });
  return { writes };
}

async function createToken(page: Page): Promise<void> {
  await page.goto('/konto');
  await page.getByRole('link', { name: 'Zugangstokens' }).click();
  await page.getByRole('button', { name: 'Token anlegen' }).press('Enter');
  const dialog = page.getByRole('dialog', { name: 'Zugangstoken anlegen' });
  await expect(dialog.getByLabel('Name')).toBeFocused();
  await page.keyboard.type('Bericht-Skript');
  await dialog.getByRole('checkbox', { name: 'Pilotprojekt (PT)' }).press('Space');
  await dialog.getByLabel('Name').press('Enter');
  await expect(page.getByLabel('Token', { exact: true })).toHaveValue(SECRET);
}

const question = (page: Page) =>
  page.getByRole('alertdialog', { name: 'Haben Sie den Token gespeichert?' });

/** Alles, was die Seite außerhalb ihres Inhalts hinterlässt. */
const kept = (page: Page): Promise<string> =>
  page.evaluate(() =>
    JSON.stringify([
      { ...localStorage },
      { ...sessionStorage },
      history.state,
      location.href,
      document.title,
      document.cookie,
    ]),
  );

/** Sucht im Speicher der Seite nach dem Klartext, nach einer vollständigen Bereinigung. */
async function isInHeap(page: Page, text: string): Promise<boolean> {
  const client = await page.context().newCDPSession(page);
  let snapshot = '';
  client.on('HeapProfiler.addHeapSnapshotChunk', ({ chunk }) => {
    snapshot += chunk;
  });
  await client.send('HeapProfiler.collectGarbage');
  await client.send('HeapProfiler.takeHeapSnapshot', { reportProgress: false });
  await client.detach();
  return snapshot.includes(text);
}

test('anlegen, Zurück und Escape abfangen, kopieren; danach ist der Klartext nirgends mehr', async ({
  page,
  context,
}) => {
  const logs: string[] = [];
  page.on('console', (m) => logs.push(m.text()));
  page.on('pageerror', (e) => logs.push(String(e)));
  await context.grantPermissions(['clipboard-read', 'clipboard-write']);
  await mockApi(page);
  await createToken(page);
  const field = page.getByLabel('Token', { exact: true });
  await expect(field).toBeFocused();
  expect(await kept(page)).not.toContain('ptk_');
  // Gegenprobe zur Suche unten: Solange er dasteht, findet sie ihn.
  expect(await isInHeap(page, SECRET)).toBe(true);

  for (let i = 0; i < 2; i++) {
    await page.evaluate(() => history.back());
    await expect(question(page)).toBeVisible();
    await page.keyboard.press('Escape');
    await expect(question(page)).toBeHidden();
    await expect(field).toHaveValue(SECRET);
    await expect(field).toBeFocused();
  }
  await page.keyboard.press('Escape');
  await expect(question(page)).toBeVisible();
  await page.getByRole('button', { name: 'Zurück zum Token' }).press('Enter');

  expect(await kept(page)).not.toContain('ptk_');
  await page.getByRole('button', { name: 'Kopieren' }).press('Enter');
  await expect(page.getByText('Kopiert.')).toBeVisible();
  expect(await page.evaluate(() => navigator.clipboard.readText())).toBe(SECRET);
  await page.getByRole('button', { name: 'Schließen' }).press('Enter');
  await expect(page.getByRole('list', { name: 'Gültig' })).toContainText('Bericht-Skript');
  await expect(page.getByRole('button', { name: 'Token anlegen' })).toBeFocused();

  expect(await kept(page)).not.toContain('ptk_');
  expect(await page.content()).not.toContain('ptk_');
  expect(await page.evaluate(async () => (await caches.keys()).length)).toBe(0);
  expect(await isInHeap(page, SECRET)).toBe(false);
  expect(logs).toEqual([]);

  await page.goBack();
  await expect(page.getByRole('heading', { name: 'Mein Konto' })).toBeVisible();
});

test('Neuladen warnt, solange der Klartext nicht kopiert ist', async ({ page }) => {
  await mockApi(page);
  await createToken(page);
  const warned = page.waitForEvent('dialog');
  void page.reload().catch(() => undefined);
  const dialog = await warned;
  expect(dialog.type()).toBe('beforeunload');
  await dialog.dismiss();
  await expect(page.getByLabel('Token', { exact: true })).toHaveValue(SECRET);
});

test('Widerruf mit Rückfrage, nur mit der Tastatur', async ({ page }) => {
  const { writes } = await mockApi(page);
  await page.goto('/konto/tokens');
  await page.getByRole('button', { name: 'Widerrufen: Nachtlauf' }).press('Enter');
  const dialog = page.getByRole('alertdialog', { name: 'Zugangstoken widerrufen?' });
  await expect(dialog).toContainText('„Nachtlauf“');
  await expect(dialog.getByRole('button', { name: 'Abbrechen' })).toBeFocused();
  expect(writes).toEqual([]);
  await page.keyboard.press('Tab');
  await page.keyboard.press('Enter');
  await expect(page.getByText('„Nachtlauf“ ist widerrufen.')).toBeVisible();
  expect(writes).toEqual(['DELETE /tokens/k1']);
  await expect(page.getByRole('list', { name: 'Abgelaufen oder widerrufen' })).toContainText(
    'widerrufen am',
  );
  await expect(page.getByRole('heading', { name: 'Zugangstokens' })).toBeFocused();
});

test('schmal rollt nichts quer: Liste, Formular und Klartext', async ({ page }) => {
  await page.setViewportSize({ width: 320, height: 640 });
  await mockApi(page);
  const overflow = () =>
    page.evaluate(
      () => document.documentElement.scrollWidth - document.documentElement.clientWidth,
    );
  await page.goto('/konto/tokens');
  await expect(page.getByRole('list', { name: 'Gültig' })).toBeVisible();
  expect(await overflow()).toBe(0);
  await page.getByRole('button', { name: 'Token anlegen' }).click();
  await expect(page.getByRole('checkbox', { name: 'Umzug (UM)' })).toBeVisible();
  expect(await overflow()).toBe(0);
  await createToken(page);
  expect(await overflow()).toBe(0);
  // Der ganze Klartext ist sichtbar, falls ihn jemand abschreibt oder von Hand markiert.
  const isCut = await page
    .getByLabel('Token', { exact: true })
    .evaluate((e) => e.scrollHeight > e.clientHeight || e.scrollWidth > e.clientWidth);
  expect(isCut).toBe(false);
});

test('eine sofortige Ablehnung lässt keinen Eintrag im Verlauf zurück', async ({ page }) => {
  await mockApi(page);
  await page.goto('/konto');
  await page.getByRole('link', { name: 'Zugangstokens' }).click();
  // Antwort ohne Netz: Die Ablehnung kommt so früh wie möglich.
  await page.evaluate(() => {
    const original = window.fetch;
    window.fetch = (input, init) =>
      init?.method === 'POST'
        ? Promise.resolve(Response.json({ key: 'token.limitReached' }, { status: 409 }))
        : original(input, init);
  });
  await page.getByRole('button', { name: 'Token anlegen' }).click();
  await page.getByLabel('Name', { exact: true }).fill('X');
  await page.getByRole('checkbox', { name: 'Umzug (UM)' }).check();
  await page.getByLabel('Name', { exact: true }).press('Enter');
  await expect(page.getByRole('alert')).toContainText('Mehr als 50');
  await page.goBack();
  await expect(page.getByRole('heading', { name: 'Mein Konto' })).toBeVisible();
});
