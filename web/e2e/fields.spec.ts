import { expect, test, type Page, type Route } from '@playwright/test';

interface Option {
  id: string;
  name: string;
  position: number;
  archived: boolean;
  inUse: boolean;
}

interface Field {
  id: string;
  key: string;
  name: string;
  dataType: string;
  projectId: null;
  validation: object;
  options: Option[];
  inUse: boolean;
  revision: number;
}

interface Binding {
  required: boolean;
  defaultValue: string | string[] | null;
  position: number;
}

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

/** Server der Felder im Speicher; der Lauf hat kein Backend. Er prüft `If-Match` wie der echte. */
async function mockApi(page: Page): Promise<{ migrations: unknown[] }> {
  let field: Field | null = null;
  let binding: Binding | null = null;
  const migrations: unknown[] = [];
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
    const path = new URL(request.url()).pathname.replace('/api/v1', '');
    if (path === '/session') {
      return route.fulfill({
        json: { id: 'r', login: 'root', displayName: 'Root', isAdmin: true },
      });
    }
    if (path === '/admin/work-item-types') return route.fulfill({ json: [TYPE] });
    if (path === '/admin/work-item-types/t-change/fields') {
      const row = { typeId: TYPE.id, fieldId: 'f-1', projectId: null, ...binding };
      return route.fulfill({ json: binding === null ? [] : [row] });
    }
    if (path === '/admin/work-item-types/t-change/fields/f-1' && field !== null) {
      binding = request.postDataJSON() as Binding;
      field = { ...field, inUse: true };
      return route.fulfill({ json: {} });
    }
    if (path === '/admin/fields' && method === 'POST') {
      const body = request.postDataJSON() as Field;
      field = { ...body, id: 'f-1', projectId: null, options: [], inUse: false, revision: 0 };
      return route.fulfill({ status: 201, json: field });
    }
    if (path === '/admin/fields') return route.fulfill({ json: field === null ? [] : [field] });
    if (field === null) return problem(route, 404, 'field.notFound');
    if (path === '/admin/fields/f-1/migration/dry-run' || path === '/admin/fields/f-1/migration') {
      const report = {
        total: 3,
        convertible: 1,
        impossible: 2,
        examples: [{ projectKey: 'PT', number: 7, value: ['o-Rot', 'o-Blau'] }],
        missingOptions: [],
        otherMissingOptions: 0,
        clearedDefaults: 0,
      };
      if (path.endsWith('/migration')) {
        if (request.headers()['if-match'] !== `"${field.revision}"`) {
          return problem(route, 412, 'field.revisionConflict');
        }
        const body = request.postDataJSON() as { target: string };
        migrations.push(body);
        // Wie der echte Server: Der Standardwert wird mitgewandelt.
        if (binding !== null && Array.isArray(binding.defaultValue)) {
          binding = { ...binding, defaultValue: binding.defaultValue[0] ?? null };
        }
        field = { ...field, dataType: body.target, revision: field.revision + 1 };
      }
      return route.fulfill({ json: report });
    }
    if (path === '/admin/fields/f-1/options') {
      if (request.headers()['if-match'] !== `"${field.revision}"`) {
        return problem(route, 412, 'field.revisionConflict');
      }
      const { options } = request.postDataJSON() as { options: Option[] };
      field = {
        ...field,
        options: options.map((option, position) => ({
          ...option,
          id: option.id ?? `o-${option.name}`,
          position,
          inUse: false,
        })),
        revision: field.revision + 1,
      };
    }
    return route.fulfill({ json: field });
  });
  return { migrations };
}

test('Auswahlfeld anlegen, ordnen, binden und den Datentyp mit Probelauf wechseln', async ({
  page,
}) => {
  const { migrations } = await mockApi(page);
  await page.goto('/verwaltung/felder');

  await page.getByRole('button', { name: 'Feld anlegen' }).press('Enter');
  const create = page.getByRole('dialog', { name: 'Feld anlegen' });
  await expect(create.getByLabel('Schlüssel', { exact: true })).toBeFocused();
  await page.keyboard.type('color');
  await page.keyboard.press('Tab');
  await page.keyboard.type('Farbe');
  await create.getByLabel('Datentyp').selectOption({ label: 'Mehrfachauswahl' });
  await create.getByRole('button', { name: 'Anlegen' }).press('Enter');
  await expect(create).toBeHidden();

  // Auswahlwerte nur mit der Tastatur ergänzen und ordnen; der Fokus wandert mit dem Wert.
  await page.getByRole('button', { name: 'Auswahlwerte: Farbe' }).press('Enter');
  const options = page.getByRole('dialog', { name: 'Auswahlwerte: Farbe' });
  for (const name of ['Rot', 'Grün', 'Blau']) {
    await options.getByRole('button', { name: 'Auswahlwert hinzufügen' }).press('Enter');
    await page.keyboard.type(name);
  }
  const up = options.getByRole('button', { name: 'Nach oben: Blau' });
  await up.press('Enter');
  await expect(up).toBeFocused();
  await page.keyboard.press('Enter');
  await expect(up).toBeFocused();
  await expect(options.getByRole('status')).toHaveText('Blau steht jetzt an Position 1 von 3.');
  const down = options.getByRole('button', { name: 'Nach unten: Blau' });
  await down.press('Enter');
  await expect(down).toBeFocused();
  await expect(options.getByLabel('Auswahlwert 2')).toHaveValue('Blau');
  await options.getByRole('button', { name: 'Speichern' }).press('Enter');
  await expect(options).toBeHidden();

  await page
    .getByRole('combobox', { name: 'Typ', exact: true })
    .selectOption({ label: 'Änderung (change)' });
  await page.getByRole('button', { name: 'Feld zuordnen' }).click();
  const bind = page.getByRole('dialog', { name: 'Feld zuordnen' });
  await bind
    .getByRole('combobox', { name: 'Feld', exact: true })
    .selectOption({ label: 'Farbe (color)' });
  await bind.getByRole('checkbox', { name: 'Pflichtfeld' }).check();
  await bind.getByRole('checkbox', { name: 'Blau' }).check();
  await bind.getByRole('button', { name: 'Speichern' }).click();
  await expect(bind).toBeHidden();
  const bound = page.getByRole('table', { name: 'Felder am Typ Änderung' });
  await expect(bound.getByRole('row', { name: /Farbe/ })).toContainText('Blau');
  await expect(page.getByRole('button', { name: 'Löschen: Farbe' })).toBeDisabled();

  await page.getByRole('button', { name: 'Datentyp ändern: Farbe' }).press('Enter');
  const migrate = page.getByRole('dialog', { name: 'Datentyp ändern: Farbe' });
  await migrate.getByLabel('Neuer Datentyp').selectOption({ label: 'Auswahl' });
  await migrate.getByRole('button', { name: 'Probelauf starten' }).press('Enter');
  const report = migrate.getByRole('region', { name: 'Ergebnis des Probelaufs' });
  await expect(report).toBeFocused();
  await expect(report).toContainText('PT-7: „Rot, Blau“');
  // Ohne Wahl startet nichts.
  await migrate.getByRole('button', { name: 'Datentyp ändern' }).press('Enter');
  await expect(migrate).toBeVisible();
  expect(migrations).toEqual([]);
  await migrate.getByRole('radio', { name: /endgültig löschen/ }).check();
  await migrate.getByRole('button', { name: 'Datentyp ändern' }).press('Enter');
  await expect(migrate).toBeHidden();
  await expect(
    page.getByRole('status').filter({ hasText: 'Umgewandelt: 1, gelöscht: 2.' }),
  ).toBeVisible();
  expect(migrations).toEqual([
    {
      target: 'select',
      createMissingOptions: false,
      onImpossible: 'clear',
      expectedImpossible: 2,
      expectedClearedDefaults: 0,
    },
  ]);
  await expect(
    page.getByRole('table', { name: 'Globale Felder' }).getByRole('row', { name: /Farbe/ }),
  ).toContainText('Auswahl');

  // Die offene Zuordnung zeigt den umgewandelten Standardwert, nicht den alten.
  await bound.getByRole('button', { name: 'Bearbeiten: Farbe' }).click();
  const rebind = page.getByRole('dialog', { name: 'Zuordnung bearbeiten: Farbe' });
  await expect(rebind.getByRole('combobox', { name: 'Standardwert' })).toHaveValue('o-Blau');
});
