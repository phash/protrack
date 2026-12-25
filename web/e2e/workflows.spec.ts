import { expect, test, type Page, type Route } from '@playwright/test';

interface Model {
  initial: string;
  statuses: { key: string; name: string; category: string; isEnd: boolean }[];
  transitions: { key: string; name: string; from: string; to: string; condition: string | null }[];
}

interface Workflow {
  id: string;
  key: string;
  name: string;
  projectId: null;
  isFixed: boolean;
  version: number;
  revision: number;
  inUse: boolean;
  model: Model;
}

const SIMPLE: Model = {
  initial: 'open',
  statuses: [
    { key: 'open', name: 'Offen', category: 'open', isEnd: false },
    { key: 'in_progress', name: 'In Arbeit', category: 'in_progress', isEnd: false },
    { key: 'done', name: 'Erledigt', category: 'done', isEnd: true },
  ],
  transitions: [
    {
      key: 'start_work',
      name: 'Arbeit beginnen',
      from: 'open',
      to: 'in_progress',
      condition: null,
    },
    { key: 'finish', name: 'Erledigen', from: 'in_progress', to: 'done', condition: null },
    { key: 'stop_work', name: 'Zurück zu Offen', from: 'in_progress', to: 'open', condition: null },
  ],
};

const TYPE = {
  id: 't-change',
  key: 'change',
  name: 'Änderung',
  icon: 'gear',
  projectId: null,
  isFixed: false,
  mayBeRoot: true,
  capabilities: [],
  parentTypeIds: [],
  inUse: true,
};

/** Server der Workflows im Speicher; der Lauf hat kein Backend. Er prüft `If-Match` wie der echte. */
async function mockApi(page: Page): Promise<{ saved: Workflow[] }> {
  const workflows: Workflow[] = [
    {
      id: 'w-default',
      key: 'simple',
      name: 'Einfach',
      projectId: null,
      isFixed: true,
      version: 1,
      revision: 1,
      inUse: false,
      model: SIMPLE,
    },
  ];
  const saved: Workflow[] = [];
  let bound: string | null = null;
  const problem = (route: Route, status: number, key: string) =>
    route.fulfill({
      status,
      contentType: 'application/problem+json',
      json: { type: 'about:blank', title: 'x', status, key },
    });
  await page
    .context()
    .addCookies([{ name: 'XSRF-TOKEN', value: 't', domain: '127.0.0.1', path: '/' }]);
  await page.route('**/api/v1/**', async (route) => {
    const request = route.request();
    const method = request.method();
    const path = new URL(request.url()).pathname.replace('/api/v1', '').replace('/admin', '');
    if (path === '/session') {
      return route.fulfill({
        json: { id: 'r', login: 'root', displayName: 'Root', isAdmin: true },
      });
    }
    if (path === '/work-item-types') return route.fulfill({ json: [TYPE] });
    if (['/fields', '/users', '/workflow-statuses'].includes(path))
      return route.fulfill({ json: [] });
    if (path === '/roles') {
      return route.fulfill({ json: [{ id: 'r1', key: 'lead', name: 'Leitung' }] });
    }
    if (path === '/workflow-templates') {
      return route.fulfill({ json: [{ key: 'simple', name: 'Einfach', model: SIMPLE }] });
    }
    if (path === '/workflow-bindings') {
      const binding = {
        typeId: TYPE.id,
        definitionId: bound ?? 'w-default',
        source: bound === null ? 'default' : 'global',
        otherTickets: null,
      };
      return route.fulfill({ json: [binding] });
    }
    if (path === '/workflow-bindings/t-change') {
      bound =
        method === 'PUT' ? (request.postDataJSON() as { definitionId: string }).definitionId : null;
      return route.fulfill({ status: 204 });
    }
    if (path === '/workflows' && method === 'POST') {
      const created: Workflow = {
        ...(request.postDataJSON() as Workflow),
        id: 'w-1',
        projectId: null,
        isFixed: false,
        version: 1,
        revision: 1,
        inUse: false,
      };
      workflows.push(created);
      saved.push(created);
      return route.fulfill({ status: 201, json: created });
    }
    if (path === '/workflows') {
      return route.fulfill({ json: workflows.map((w) => ({ ...w, inUse: w.id === bound })) });
    }
    const index = workflows.findIndex((w) => path === `/workflows/${w.id}`);
    const current = workflows[index];
    if (current === undefined) return problem(route, 404, 'workflow.notFound');
    if (method === 'PUT') {
      if (request.headers()['if-match'] !== `"${current.revision}"`) {
        return problem(route, 412, 'workflow.revisionConflict');
      }
      const next = {
        ...current,
        ...(request.postDataJSON() as Partial<Workflow>),
        version: current.version + 1,
        revision: current.revision + 1,
      };
      workflows[index] = next;
      saved.push(next);
      return route.fulfill({ json: next });
    }
    return route.fulfill({ json: current });
  });
  return { saved };
}

test('Vorlage kopieren, Status ergänzen, speichern und einem Typ zuordnen', async ({ page }) => {
  const { saved } = await mockApi(page);
  await page.goto('/verwaltung/workflows');

  await page.getByRole('button', { name: 'Workflow anlegen' }).press('Enter');
  const choose = page.getByRole('dialog', { name: 'Workflow anlegen' });
  await expect(choose.getByLabel('Name', { exact: true })).toBeFocused();
  await page.keyboard.type('Prüfablauf');
  await page.keyboard.press('Enter');

  const create = page.getByRole('dialog', { name: 'Neuer Workflow' });
  await expect(create.getByLabel('Name', { exact: true })).toHaveValue('Prüfablauf');
  await create.getByRole('button', { name: 'Anlegen' }).press('Enter');
  await expect(create).toBeHidden();
  expect(saved[0]).toMatchObject({ key: 'pruefablauf', model: SIMPLE });

  await page.getByRole('button', { name: 'Bearbeiten: Prüfablauf' }).press('Enter');
  const editor = page.getByRole('dialog', { name: 'Workflow bearbeiten: Prüfablauf' });
  await editor.getByRole('button', { name: 'Status hinzufügen' }).press('Enter');
  await expect(editor.getByLabel('Status 4')).toBeFocused();
  await page.keyboard.type('Prüfung');
  await expect(
    editor.getByText('Dieser Status ist vom Startstatus aus nicht erreichbar.'),
  ).toBeVisible();

  // Speichern ist gesperrt; die Übersicht bekommt den Fokus und führt zum Eintrag.
  await editor.getByRole('button', { name: 'Speichern' }).press('Enter');
  const issues = editor.getByRole('region', { name: 'Das verhindert das Speichern' });
  await expect(issues).toBeFocused();
  await issues.getByRole('button', { name: 'Zum Status „Prüfung“' }).press('Enter');
  await expect(editor.getByLabel('Status 4')).toBeFocused();

  const up = editor.getByRole('button', { name: 'Nach oben: Prüfung' });
  await up.press('Enter');
  await expect(up).toBeFocused();
  await expect(editor.getByLabel('Status 3')).toHaveValue('Prüfung');

  await editor.getByRole('button', { name: 'Übergang hinzufügen: In Arbeit' }).press('Enter');
  await page.keyboard.type('Prüfen');
  await editor
    .getByRole('combobox', { name: 'Ziel: Prüfen aus „In Arbeit“' })
    .selectOption({ label: 'Prüfung' });
  await editor.getByRole('button', { name: 'Übergang hinzufügen: Prüfung' }).press('Enter');
  await page.keyboard.type('Abnehmen');
  await editor
    .getByRole('combobox', { name: 'Ziel: Abnehmen aus „Prüfung“' })
    .selectOption({ label: 'Erledigt' });
  await editor
    .getByRole('combobox', { name: 'Bedingung: Abnehmen aus „Prüfung“' })
    .selectOption({ label: 'Rolle des Handelnden' });
  await editor
    .getByRole('combobox', { name: 'Wert: Abnehmen aus „Prüfung“' })
    .selectOption({ label: 'Leitung' });
  await expect(issues).toBeHidden();
  await editor.getByRole('button', { name: 'Speichern' }).press('Enter');
  await expect(editor).toBeHidden();
  await expect(page.getByText(/laufende bleiben auf ihrer bisherigen Version/)).toBeVisible();
  expect(saved[1]?.model.statuses.map((s) => s.key)).toEqual([
    'open',
    'in_progress',
    'pruefung',
    'done',
  ]);
  expect(saved[1]?.model.transitions.slice(-2)).toEqual([
    { key: 'pruefen', name: 'Prüfen', from: 'in_progress', to: 'pruefung', condition: null },
    {
      key: 'abnehmen',
      name: 'Abnehmen',
      from: 'pruefung',
      to: 'done',
      condition: "hasRole('lead')",
    },
  ]);

  const row = page.getByRole('table', { name: 'Workflow je Typ' }).getByRole('row', {
    name: /Änderung/,
  });
  await expect(row).toContainText('Vorgabe');
  await row.getByRole('button', { name: 'Zuordnen: Änderung' }).press('Enter');
  const assign = page.getByRole('dialog', { name: 'Workflow zuordnen: Änderung' });
  await assign.getByLabel('Workflow').selectOption({ label: 'Prüfablauf (pruefablauf)' });
  await assign.getByRole('button', { name: 'Speichern' }).press('Enter');
  await expect(assign).toBeHidden();
  await expect(row).toContainText('Prüfablauf');
  await expect(row).toContainText('globale Zuordnung');
  await expect(page.getByRole('button', { name: 'Löschen: Prüfablauf' })).toBeDisabled();
});

test('ungespeicherte Änderungen: Rückfrage bei Escape und Klick außerhalb', async ({ page }) => {
  const { saved } = await mockApi(page);
  await page.goto('/verwaltung/workflows');
  const edit = page.getByRole('button', { name: 'Bearbeiten: Einfach' });
  await edit.press('Enter');
  const editor = page.getByRole('dialog', { name: 'Workflow bearbeiten: Einfach' });
  await expect(editor.getByLabel('Name', { exact: true })).toBeFocused();

  // „Doch behalten“ lässt den Fokus im Dialog.
  await editor.getByRole('button', { name: 'Entfernen: In Arbeit' }).press('Enter');
  await page.keyboard.press('Enter');
  const status = editor.getByLabel('Status 2');
  await expect(status).toBeFocused();
  await status.press('End');
  await page.keyboard.type('!');

  const question = editor.getByRole('alertdialog', { name: 'Änderungen verwerfen?' });
  await page.keyboard.press('Escape');
  await expect(question.getByRole('button', { name: 'Weiter bearbeiten' })).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(question).toBeHidden();
  await expect(status).toBeFocused();

  // Ein Klick in den Editor hinter der Frage nimmt ihr den Fokus nicht.
  await page.keyboard.press('Escape');
  const box = (await editor.getByLabel('Status 1').boundingBox())!;
  await page.mouse.click(box.x + box.width / 2, box.y + box.height / 2);
  const stay = question.getByRole('button', { name: 'Weiter bearbeiten' });
  await expect(stay).toBeFocused();
  await page.keyboard.press('Shift+Tab');
  await expect(question.getByRole('button', { name: 'Verwerfen' })).toBeFocused();
  await page.keyboard.press('Tab');
  await expect(stay).toBeFocused();
  await page.keyboard.press('Escape');
  await expect(question).toBeHidden();
  await expect(status).toBeFocused();
  // Auch vom Dialog selbst aus beantwortet Escape die Frage.
  await page.keyboard.press('Escape');
  await expect(question).toBeVisible();
  await editor.focus();
  await page.keyboard.press('Escape');
  await expect(question).toBeHidden();
  await expect(status).toBeFocused();

  // Der Link darunter führt erst weg, wenn die Änderungen verworfen sind.
  await page.getByRole('link', { name: 'Zurück zum Konto' }).click();
  await expect(question).toBeVisible();
  await expect(page).toHaveURL(/verwaltung\/workflows$/);
  await page.keyboard.press('Escape');
  await expect(status).toBeFocused();
  await expect(status).toHaveValue('In Arbeit!');

  await page.keyboard.press('Escape');
  await page.keyboard.press('Tab');
  await page.keyboard.press('Enter');
  await expect(editor).toBeHidden();
  await expect(edit).toBeFocused();
  expect(saved).toEqual([]);
});
