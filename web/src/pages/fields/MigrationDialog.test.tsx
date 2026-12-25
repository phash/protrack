import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { mockFetch, problem, type MockCall, type MockReply } from '../../test/mockFetch';
import { renderWithI18n } from '../../test/renderWithI18n';
import { COLOR, CUSTOMER, EFFORT, NOTE } from '../../test/fields';
import { FieldManager } from './FieldManager';

const RUN = '/api/v1/admin/fields/f-note/migration';
const DRY = `${RUN}/dry-run`;
const REPORT = {
  total: 4,
  convertible: 1,
  impossible: 3,
  examples: [
    { projectKey: 'PT', number: 12, value: 'offen' },
    { projectKey: 'PT', number: 14, value: 'bald' },
  ],
  missingOptions: [],
  otherMissingOptions: 0,
  clearedDefaults: 0,
};
const CLEAN = { ...REPORT, convertible: 4, impossible: 0, examples: [] };

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

type Reply = MockReply | Promise<MockReply> | undefined;

function api(field: object, post: (call: MockCall) => Reply) {
  return mockFetch((call) => {
    if (call.method === 'POST') return post(call) ?? { status: 404 };
    if (call.path.endsWith('/work-item-types')) return { json: [] };
    return { json: call.path.endsWith('/fields') ? [field] : field };
  });
}

async function openDialog(name: string): Promise<HTMLElement> {
  await userEvent.click(await screen.findByRole('button', { name: `Datentyp ändern: ${name}` }));
  return screen.findByRole('dialog', { name: `Datentyp ändern: ${name}` });
}

async function dryRun(dialog: HTMLElement, target?: string): Promise<HTMLElement> {
  if (target !== undefined) {
    await userEvent.selectOptions(within(dialog).getByLabelText('Neuer Datentyp'), target);
  }
  await userEvent.click(within(dialog).getByRole('button', { name: 'Probelauf starten' }));
  return within(dialog).findByRole('region', { name: 'Ergebnis des Probelaufs' });
}

const posts = (calls: MockCall[]) => calls.filter((c) => c.method === 'POST');

test.each([
  [NOTE, ['Zahl', 'Datum', 'Ja/Nein', 'Auswahl']],
  [EFFORT, ['Text']],
  [COLOR, ['Text', 'Mehrfachauswahl']],
  [{ ...COLOR, dataType: 'multi_select' }, ['Text', 'Auswahl']],
])('nur vorgesehene Wechsel stehen zur Wahl (%#)', async (field, targets) => {
  api(field, () => undefined);
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog(field.name);
  const options = within(within(dialog).getByLabelText('Neuer Datentyp')).getAllByRole('option');
  expect(options.map((o) => o.textContent).filter((o) => o !== '– bitte wählen –')).toEqual(
    targets,
  );
});

test('zuerst der Probelauf; nicht umwandelbare Werte sind genannt, keine Wahl ist vorgegeben', async () => {
  const { calls } = api(NOTE, () => ({ json: REPORT }));
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  expect(within(dialog).queryByRole('button', { name: 'Datentyp ändern' })).toBeNull();
  const report = await dryRun(dialog, 'Zahl');
  expect(posts(calls)).toHaveLength(1);
  expect(posts(calls)[0]).toMatchObject({
    path: DRY,
    body: { target: 'number', createMissingOptions: false },
  });
  // Der Fokus geht zum Ergebnis: Ein zweites Enter startet nicht ungelesen den echten Lauf.
  expect(report).toHaveFocus();
  expect(report).toHaveTextContent('Tickets mit Wert: 4');
  expect(report).toHaveTextContent('Umwandelbar: 1');
  expect(report).toHaveTextContent('Nicht umwandelbar: 3');
  expect(
    within(report)
      .getAllByRole('listitem')
      .map((li) => li.textContent),
  ).toEqual(['PT-12: „offen“', 'PT-14: „bald“']);
  expect(report).toHaveTextContent('Nicht einzeln genannt: 1');
  expect(report).toHaveTextContent('Die Prüfung des Felds entfällt');
  const radios = within(dialog).getAllByRole('radio');
  expect(radios).toHaveLength(2);
  for (const radio of radios) expect(radio).not.toBeChecked();
  // Der Verlust steht vor der Wahl.
  expect(
    within(report).getAllByRole('list')[0]!.compareDocumentPosition(radios[0]!) &
      Node.DOCUMENT_POSITION_FOLLOWING,
  ).toBeTruthy();
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  expect(posts(calls)).toHaveLength(1);
});

test('leeren: Lauf mit Revision und erwarteter Zahl, danach das Ergebnis auf der Seite', async () => {
  const { calls } = api(NOTE, () => ({ json: REPORT }));
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  await dryRun(dialog, 'Zahl');
  await userEvent.click(
    within(dialog).getByRole('radio', { name: 'Die 3 Werte endgültig löschen und umwandeln' }),
  );
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(posts(calls)[1]).toMatchObject({
    path: RUN,
    headers: { 'If-Match': '"1"' },
    body: {
      target: 'number',
      createMissingOptions: false,
      onImpossible: 'clear',
      expectedImpossible: 3,
      expectedClearedDefaults: 0,
    },
  });
  expect(screen.getByRole('status')).toHaveTextContent(
    'Das Feld „Notiz“ hat jetzt den Datentyp Zahl. Umgewandelt: 1, gelöscht: 3.',
  );
});

test('nichts ändern: schließt ohne Lauf', async () => {
  const { calls } = api(NOTE, () => ({ json: REPORT }));
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  await dryRun(dialog, 'Zahl');
  await userEvent.click(within(dialog).getByRole('radio', { name: /^Nichts ändern/ }));
  await userEvent.click(within(dialog).getByRole('button', { name: 'Ohne Änderung schließen' }));
  expect(screen.queryByRole('dialog')).toBeNull();
  expect(posts(calls)).toHaveLength(1);
});

test('alles umwandelbar: keine Wahl, der Lauf bricht bei neuen Verlusten ab; Folgen sind genannt', async () => {
  const { calls } = api(COLOR, () => ({ json: { ...CLEAN, clearedDefaults: 2 } }));
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Farbe');
  const report = await dryRun(dialog, 'Text');
  expect(within(dialog).queryByRole('radio')).toBeNull();
  expect(report).toHaveTextContent(
    'Standardwerte, die sich nicht umwandeln lassen und entfallen: 2',
  );
  expect(report).toHaveTextContent('Die Liste der Auswahlwerte wird gelöscht');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  await waitFor(() => expect(posts(calls)).toHaveLength(2));
  expect(posts(calls)[1]?.body).toMatchObject({
    onImpossible: 'abort',
    expectedImpossible: 0,
    expectedClearedDefaults: 2,
  });
});

test('Text zu Auswahl: fehlende Namen genannt, Anlegen verlangt einen neuen Probelauf', async () => {
  const missing = { ...REPORT, missingOptions: ['bald', 'offen'], otherMissingOptions: 1 };
  const { calls } = api(NOTE, (call) => ({
    json: (call.body as { createMissingOptions: boolean }).createMissingOptions
      ? { ...missing, convertible: 3, impossible: 1, examples: [] }
      : missing,
  }));
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  const report = await dryRun(dialog, 'Auswahl');
  expect(report).toHaveTextContent('Ohne passenden Auswahlwert: bald, offen und 1 weitere');
  await userEvent.click(
    within(dialog).getByRole('checkbox', { name: 'Fehlende Auswahlwerte anlegen' }),
  );
  // Das Ergebnis gehört zu anderen Angaben und gilt nicht mehr.
  expect(within(dialog).queryByRole('region')).toBeNull();
  const second = await dryRun(dialog);
  expect(posts(calls)[1]?.body).toEqual({ target: 'select', createMissingOptions: true });
  expect(second).toHaveTextContent('Neue Auswahlwerte: bald, offen');
  // Namen nur aus unsichtbaren Tickets legt der Server nicht an.
  expect(second).toHaveTextContent(
    'Namen nur aus Tickets, die Sie nicht sehen dürfen: 1. Dafür entsteht kein Auswahlwert',
  );
});

test('veralteter Bericht: neuer Probelauf von selbst, die Wahl beginnt von vorn', async () => {
  let runs = 0;
  const { calls } = api(NOTE, (call) => {
    if (call.path === RUN) {
      runs += 1;
      return problem(409, 'fieldMigration.reportOutdated');
    }
    return { json: runs === 0 ? REPORT : { ...REPORT, total: 5, impossible: 4 } };
  });
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  await dryRun(dialog, 'Zahl');
  await userEvent.click(within(dialog).getByRole('radio', { name: /^Die 3 Werte/ }));
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  expect(await within(dialog).findByRole('alert')).toHaveTextContent('Es wurde nichts geändert');
  expect(posts(calls).map((c) => c.path)).toEqual([DRY, RUN, DRY]);
  const report = within(dialog).getByRole('region');
  expect(report).toHaveTextContent('Nicht umwandelbar: 4');
  expect(report).toHaveFocus();
  for (const radio of within(dialog).getAllByRole('radio')) expect(radio).not.toBeChecked();
});

test('412: Angaben bleiben, „Neu laden“ beginnt mit dem aktuellen Feld', async () => {
  const { calls } = api({ ...NOTE, revision: 7 }, (call) =>
    call.path === RUN ? problem(412, 'field.revisionConflict') : { json: CLEAN },
  );
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  await dryRun(dialog, 'Zahl');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  expect(await within(dialog).findByRole('alert')).toHaveTextContent('inzwischen geändert');
  expect(within(dialog).getByLabelText('Neuer Datentyp')).toHaveValue('number');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Neu laden' }));
  await waitFor(() =>
    expect(calls.some((c) => c.path === '/api/v1/admin/fields/f-note')).toBe(true),
  );
});

test('während des Laufs eine Wartemeldung, doppeltes Absenden startet einen Lauf', async () => {
  let answer: (reply: MockReply) => void = () => undefined;
  const { calls } = api(NOTE, (call) =>
    call.path === RUN ? new Promise<MockReply>((resolve) => (answer = resolve)) : { json: CLEAN },
  );
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  await dryRun(dialog, 'Zahl');
  const start = within(dialog).getByRole('button', { name: 'Datentyp ändern' });
  await userEvent.dblClick(start);
  expect(start).toHaveFocus();
  expect(start).toHaveAttribute('aria-disabled', 'true');
  expect(within(dialog).getByRole('status')).toHaveTextContent('einige Sekunden dauern');
  // Während des Laufs darf niemand das Ergebnis unter ihm austauschen.
  const target = within(dialog).getByLabelText('Neuer Datentyp');
  expect(target).toHaveAttribute('aria-disabled', 'true');
  await userEvent.selectOptions(target, 'Datum');
  expect(target).toHaveValue('number');
  answer({ json: CLEAN });
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(calls.filter((c) => c.path === RUN)).toHaveLength(1);
});

test('im Projekt: Pfad des Projekts; fehlt „Migration starten“, steht das im Dialog', async () => {
  const { calls } = api(CUSTOMER, () => problem(403, 'auth.forbidden'));
  await renderWithI18n(<FieldManager scope={{ projectKey: 'PT' }} />);
  const dialog = await openDialog('Kunde');
  await userEvent.selectOptions(within(dialog).getByLabelText('Neuer Datentyp'), 'Zahl');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Probelauf starten' }));
  expect(await within(dialog).findByRole('alert')).toHaveTextContent(
    'Ihnen fehlt in diesem Projekt die Berechtigung „Migration starten“.',
  );
  expect(posts(calls)[0]?.path).toBe('/api/v1/projects/PT/fields/f-customer/migration/dry-run');
});

test('vor der Wahl steht der ganze Verlust, auch ohne sichtbares Beispiel', async () => {
  const hidden = { ...REPORT, examples: [], clearedDefaults: 2 };
  const { calls } = api(NOTE, () => ({ json: hidden }));
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  const report = await dryRun(dialog, 'Zahl');
  expect(within(report).queryByRole('list')).toBeNull();
  expect(report).toHaveTextContent(
    'Es sind Werte betroffen, obwohl hier kein Beispiel steht: Sie stehen in Tickets, die Sie nicht sehen dürfen.',
  );
  const choice = within(dialog).getByRole('group', { name: /^Was soll/ });
  const loss =
    'Beim Löschen gehen verloren: Werte in Tickets: 3, Standardwerte: 2. Das zählt auch Tickets mit, die Sie nicht sehen dürfen.';
  expect(choice).toHaveTextContent(loss);
  const clear = within(choice).getByRole('radio', { name: /endgültig löschen/ });
  expect(clear).toHaveAccessibleDescription(loss);
  expect(
    within(choice).getByText(loss).compareDocumentPosition(clear) &
      Node.DOCUMENT_POSITION_FOLLOWING,
  ).toBeTruthy();
  await userEvent.click(clear);
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  await waitFor(() => expect(posts(calls)).toHaveLength(2));
  expect(posts(calls)[1]?.body).toMatchObject({
    onImpossible: 'clear',
    expectedImpossible: 3,
    expectedClearedDefaults: 2,
  });
});
