import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { mockFetch, problem, type MockCall, type MockReply } from '../../test/mockFetch';
import { renderWithI18n } from '../../test/renderWithI18n';
import { binding, COLOR, CUSTOMER, EFFORT, NOTE } from '../../test/fields';
import { CHANGE } from '../../test/workItemTypes';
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
    within(dialog).getByRole('radio', { name: '3 Werte endgültig löschen, die übrigen umwandeln' }),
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
  expect(await screen.findByText(/Entfallene Standardwerte: 2/)).toBeInTheDocument();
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
  expect(second).toHaveTextContent('Neue Auswahlwerte sehen alle, die das Feld sehen dürfen');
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
  await userEvent.click(within(dialog).getByRole('radio', { name: /^3 Werte/ }));
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  expect(await within(dialog).findByRole('alert')).toHaveTextContent('Es wurde nichts geändert');
  expect(posts(calls).map((c) => c.path)).toEqual([DRY, RUN, DRY]);
  const report = within(dialog).getByRole('region');
  expect(report).toHaveTextContent('Nicht umwandelbar: 4');
  expect(report).toHaveFocus();
  for (const radio of within(dialog).getAllByRole('radio')) expect(radio).not.toBeChecked();
});

test('412: Angaben bleiben, „Neu laden“ beginnt mit dem aktuellen Feld und seiner Revision', async () => {
  const newer = { ...NOTE, dataType: 'date', validation: {}, revision: 7 };
  let conflict = false;
  const { calls } = mockFetch((call) => {
    if (call.path === RUN) {
      if (call.headers['If-Match'] === '"7"') return { json: CLEAN };
      conflict = true;
      return problem(412, 'field.revisionConflict');
    }
    if (call.method === 'POST') return { json: CLEAN };
    if (call.path.endsWith('/work-item-types')) return { json: [] };
    const field = conflict ? newer : NOTE;
    return { json: call.path.endsWith('/fields') ? [field] : field };
  });
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  await dryRun(dialog, 'Zahl');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  expect(await within(dialog).findByRole('alert')).toHaveTextContent('inzwischen geändert');
  expect(within(dialog).getByLabelText('Neuer Datentyp')).toHaveValue('number');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Neu laden' }));
  await waitFor(() => expect(screen.getByRole('dialog')).toHaveTextContent('Bisher: Datum.'));
  const reloaded = screen.getByRole('dialog');
  expect(within(reloaded).queryByRole('region')).toBeNull();
  await dryRun(reloaded);
  await userEvent.click(within(reloaded).getByRole('button', { name: 'Datentyp ändern' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(calls.filter((c) => c.path === RUN).map((c) => c.headers['If-Match'])).toEqual([
    '"1"',
    '"7"',
  ]);
});

test('nach dem Lauf gilt sofort die neue Revision, auch wenn die Liste noch lädt', async () => {
  const newer = { ...NOTE, dataType: 'number', validation: {}, revision: 2 };
  let done = false;
  const { calls } = mockFetch((call) => {
    if (call.path === RUN) done = true;
    if (call.method === 'POST') return { json: CLEAN };
    if (call.method === 'PATCH') return { json: { ...newer, revision: 3 } };
    if (call.path.endsWith('/work-item-types')) return { json: [] };
    if (!call.path.endsWith('/fields')) return { json: newer };
    return done ? new Promise<MockReply>(() => undefined) : { json: [NOTE] };
  });
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  await dryRun(dialog, 'Zahl');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  await userEvent.click(screen.getByRole('button', { name: 'Bearbeiten: Notiz' }));
  const edit = await screen.findByRole('dialog');
  expect(within(edit).getByLabelText('Kleinster Wert')).toBeInTheDocument();
  await userEvent.click(within(edit).getByRole('button', { name: 'Speichern' }));
  await waitFor(() =>
    expect(calls.find((c) => c.method === 'PATCH')?.headers['If-Match']).toBe('"2"'),
  );
});

const TAGS = { ...COLOR, dataType: 'multi_select' };
test.each([
  { name: 'Auswahl zu Text', from: COLOR, target: 'Text', to: 'text', old: 'o-red', value: 'Rot' },
  {
    name: 'Mehrfachauswahl zu Auswahl',
    from: TAGS,
    target: 'Auswahl',
    to: 'select',
    old: ['o-red'],
    value: 'o-red',
  },
])(
  '$name: die offene Bindung zeigt und speichert den umgewandelten Standardwert',
  async ({ from, target, to, old, value }) => {
    let done = false;
    let answerBindings: () => void = () => undefined;
    const released = new Promise<void>((resolve) => (answerBindings = resolve));
    const { calls } = mockFetch(async (call) => {
      if (call.path.endsWith('/migration')) done = true;
      if (call.method === 'POST') return { json: CLEAN };
      if (call.method === 'PUT') return { json: {} };
      if (call.path.endsWith('/t-change/fields')) {
        if (!done) return { json: [binding('t-change', 'f-color', { defaultValue: old })] };
        await released;
        return { json: [binding('t-change', 'f-color', { defaultValue: value })] };
      }
      if (call.path.endsWith('/work-item-types')) return { json: [CHANGE] };
      const options = to === 'text' ? [] : from.options;
      const field = done ? { ...from, dataType: to, options, revision: 4 } : from;
      return { json: call.path.endsWith('/fields') ? [field] : field };
    });
    await renderWithI18n(<FieldManager scope="global" />);
    await screen.findByRole('option', { name: 'Änderung (change)' });
    await userEvent.selectOptions(screen.getByLabelText('Typ'), 'Änderung (change)');
    await screen.findByRole('table', { name: 'Felder am Typ Änderung' });
    const dialog = await openDialog('Farbe');
    await dryRun(dialog, target);
    await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    // Bis zur neuen Antwort steht kein alter Wert da, den jemand speichern könnte.
    expect(screen.queryByRole('table', { name: 'Felder am Typ Änderung' })).toBeNull();
    answerBindings();
    const table = await screen.findByRole('table', { name: 'Felder am Typ Änderung' });
    await userEvent.click(within(table).getByRole('button', { name: 'Bearbeiten: Farbe' }));
    const edit = await screen.findByRole('dialog');
    await userEvent.click(within(edit).getByRole('checkbox', { name: 'Pflichtfeld' }));
    await userEvent.click(within(edit).getByRole('button', { name: 'Speichern' }));
    await waitFor(() =>
      expect(calls.find((c) => c.method === 'PUT')?.body).toEqual({
        required: true,
        defaultValue: value,
        position: 0,
      }),
    );
  },
);

test('Dialog während des Laufs geschlossen: Die Seite zeigt den Lauf und sein Scheitern', async () => {
  let answer: (reply: MockReply) => void = () => undefined;
  const { calls } = api(NOTE, (call) =>
    call.path === RUN ? new Promise<MockReply>((resolve) => (answer = resolve)) : { json: CLEAN },
  );
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  await dryRun(dialog, 'Zahl');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  const abort = within(dialog).getByRole('button', { name: 'Abbrechen' });
  await userEvent.click(abort);
  expect(screen.getByRole('status')).toHaveTextContent('Der Datentyp von „Notiz“ wird geändert');
  answer(problem(409, 'fieldMigration.reportOutdated'));
  expect(await screen.findByRole('alert')).toHaveTextContent('seit dem Probelauf geändert');
  expect(screen.getByRole('status')).toBeEmptyDOMElement();
  expect(posts(calls).map((c) => c.path)).toEqual([DRY, RUN]);
});

test('die Erfolgsmeldung steht in einem Bereich, den es schon vorher gab', async () => {
  api(NOTE, () => ({ json: CLEAN }));
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  const status = screen.getAllByRole('status').find((s) => !dialog.contains(s));
  expect(status).toBeEmptyDOMElement();
  await dryRun(dialog, 'Zahl');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  await waitFor(() => expect(status).toHaveTextContent('hat jetzt den Datentyp Zahl'));
  expect(status).not.toHaveTextContent('Standardwerte');
});

test('200 fehlende Namen: Die Liste sagt, dass sie gekürzt sein kann', async () => {
  const missingOptions = Array.from({ length: 200 }, (_, i) => `n${i}`);
  api(NOTE, () => ({ json: { ...REPORT, missingOptions } }));
  await renderWithI18n(<FieldManager scope="global" />);
  const report = await dryRun(await openDialog('Notiz'), 'Auswahl');
  expect(report).toHaveTextContent('Genannt sind höchstens 200 Namen');
  // Mit „anlegen“ sind es nie mehr als 200, sonst lehnt der Server ab.
  await userEvent.click(screen.getByRole('checkbox', { name: 'Fehlende Auswahlwerte anlegen' }));
  const second = await dryRun(screen.getByRole('dialog'));
  expect(second).toHaveTextContent('Neue Auswahlwerte: n0');
  expect(second).not.toHaveTextContent('Genannt sind höchstens');
});

test('Dialog während des automatischen Probelaufs geschlossen: Der Fehler steht auf der Seite', async () => {
  let answer: (reply: MockReply) => void = () => undefined;
  let ran = false;
  const { calls } = api(NOTE, (call) => {
    if (call.path === RUN) {
      ran = true;
      return problem(409, 'fieldMigration.reportOutdated');
    }
    return ran ? new Promise<MockReply>((resolve) => (answer = resolve)) : { json: CLEAN };
  });
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  await dryRun(dialog, 'Zahl');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  await waitFor(() => expect(posts(calls)).toHaveLength(3));
  await userEvent.click(within(dialog).getByRole('button', { name: 'Abbrechen' }));
  answer({ json: CLEAN });
  expect(await screen.findByRole('alert')).toHaveTextContent('seit dem Probelauf geändert');
});

test('während des Laufs sind Zuordnungen gesperrt, bis das neue Feld da ist', async () => {
  let answerRun: (reply: MockReply) => void = () => undefined;
  let answerField: (reply: MockReply) => void = () => undefined;
  const newer = { ...NOTE, dataType: 'number', validation: {}, revision: 2 };
  let done = false;
  const { calls } = mockFetch((call) => {
    if (call.path === RUN) return new Promise<MockReply>((resolve) => (answerRun = resolve));
    if (call.method === 'POST') return { json: CLEAN };
    if (call.path.endsWith('/t-change/fields')) return { json: [binding('t-change', 'f-note')] };
    if (call.path.endsWith('/work-item-types')) return { json: [CHANGE] };
    if (call.path.endsWith('/f-note'))
      return new Promise<MockReply>((resolve) => (answerField = resolve));
    return { json: [done ? newer : NOTE] };
  });
  await renderWithI18n(<FieldManager scope="global" />);
  await screen.findByRole('option', { name: 'Änderung (change)' });
  await userEvent.selectOptions(screen.getByLabelText('Typ'), 'Änderung (change)');
  await screen.findByRole('table', { name: 'Felder am Typ Änderung' });
  const dialog = await openDialog('Notiz');
  await dryRun(dialog, 'Zahl');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  await userEvent.click(within(dialog).getByRole('button', { name: 'Abbrechen' }));

  const expectLocked = async () => {
    const table = screen.getByRole('table', { name: 'Felder am Typ Änderung' });
    for (const button of [
      screen.getByRole('button', { name: 'Feld zuordnen' }),
      ...within(table).getAllByRole('button'),
    ]) {
      expect(button).toHaveAttribute('aria-disabled', 'true');
      expect(button).toHaveAccessibleDescription(/^Gesperrt, solange/);
      await userEvent.click(button);
      expect(screen.queryByRole('dialog')).toBeNull();
    }
  };
  await expectLocked();
  expect(screen.getByRole('status')).toHaveTextContent('Zuordnungen sind so lange gesperrt');
  done = true;
  answerRun({ json: CLEAN });
  // Der Lauf ist fertig, aber die alten Bindungen stehen noch da.
  await waitFor(() => expect(calls.some((c) => c.path.endsWith('/f-note'))).toBe(true));
  await expectLocked();
  answerField({ json: newer });
  await waitFor(() =>
    expect(screen.getByRole('button', { name: 'Feld zuordnen' })).not.toHaveAccessibleDescription(),
  );
  await userEvent.click(screen.getByRole('button', { name: 'Feld zuordnen' }));
  expect(await screen.findByRole('dialog', { name: 'Feld zuordnen' })).toBeInTheDocument();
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
    'Verlorene Werte in Tickets: 3 (auch aus Tickets, die Sie nicht sehen dürfen) Verlorene Standardwerte: 2';
  expect(choice).toHaveTextContent(loss);
  const clear = within(choice).getByRole('radio', { name: /endgültig löschen/ });
  expect(clear).toHaveAccessibleDescription(loss);
  expect(
    within(choice)
      .getByText(/Verlorene Standardwerte/)
      .compareDocumentPosition(clear) & Node.DOCUMENT_POSITION_FOLLOWING,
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

test('die Wahl ist während des Laufs erkennbar gesperrt', async () => {
  api(NOTE, (call) =>
    call.path === RUN ? new Promise<MockReply>(() => undefined) : { json: REPORT },
  );
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Notiz');
  await dryRun(dialog, 'Zahl');
  await userEvent.click(within(dialog).getByRole('radio', { name: /^3 Werte/ }));
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  for (const radio of within(dialog).getAllByRole('radio')) {
    expect(radio).toHaveAttribute('aria-disabled', 'true');
  }
});

/** „Änderung“ ist gewählt, „Farbe“ hat dort einen Standardwert; der Lauf von Auswahl zu Text beginnt. */
async function startRunWithBinding(reply: (call: MockCall, ran: boolean) => Reply) {
  let ran = false;
  const { calls } = mockFetch((call) => {
    if (call.path.endsWith('/migration')) ran = true;
    const custom = reply(call, ran);
    if (custom !== undefined) return custom;
    if (call.method === 'POST') return { json: CLEAN };
    if (call.path.endsWith('/work-item-types')) return { json: [CHANGE] };
    if (call.path.endsWith('/t-change/fields')) {
      return { json: [binding('t-change', 'f-color', { defaultValue: 'o-red' })] };
    }
    return { json: call.path.endsWith('/fields') ? [COLOR] : {} };
  });
  await renderWithI18n(<FieldManager scope="global" />);
  await screen.findByRole('option', { name: 'Änderung (change)' });
  await userEvent.selectOptions(screen.getByLabelText('Typ'), 'Änderung (change)');
  await screen.findByRole('table', { name: 'Felder am Typ Änderung' });
  const dialog = await openDialog('Farbe');
  await dryRun(dialog, 'Text');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Datentyp ändern' }));
  return { calls, dialog };
}

const addButton = () => screen.getByRole('button', { name: 'Feld zuordnen' });
const COLOR_TEXT = { ...COLOR, dataType: 'text', options: [], revision: 4 };

test.each([
  ['Verbindung bricht ab', () => Promise.reject(new TypeError('network'))],
  ['Zeitlimit des Proxys', () => ({ status: 504 })],
])(
  'Antwort des Laufs verloren (%s): gesperrt, bis der Lauf sicher beendet ist',
  async (_, lost) => {
    let answerPatch: (reply: MockReply) => void = () => undefined;
    let settled = false;
    const { calls, dialog } = await startRunWithBinding((call, ran) => {
      if (call.path.endsWith('/migration')) return lost();
      // Der Server hält das Feld noch gesperrt: Lesen zeigt den alten Stand, Schreiben wartet.
      if (call.method === 'PATCH')
        return new Promise<MockReply>((resolve) => (answerPatch = resolve));
      if (settled && call.path.endsWith('/t-change/fields')) {
        return { json: [binding('t-change', 'f-color', { defaultValue: 'Rot' })] };
      }
      const now = settled ? COLOR_TEXT : COLOR;
      if (ran && call.path.endsWith('/f-color') && call.method === 'GET') return { json: now };
      return call.path.endsWith('/admin/fields') ? { json: [now] } : undefined;
    });
    await waitFor(() => expect(calls.some((c) => c.method === 'PATCH')).toBe(true));
    // Name und Prüfung bleiben gleich: Der Aufruf ändert nichts, er wartet nur auf die Sperre des Felds.
    expect(calls.find((c) => c.method === 'PATCH')).toMatchObject({
      body: { name: 'Farbe', validation: {} },
      headers: { 'If-Match': '"3"' },
    });
    await userEvent.click(within(dialog).getByRole('button', { name: 'Abbrechen' }));
    expect(addButton()).toHaveAttribute('aria-disabled', 'true');
    settled = true;
    answerPatch(problem(412, 'field.revisionConflict'));
    await waitFor(() =>
      expect(screen.getByRole('status')).toHaveTextContent(
        'Die Antwort ging verloren, aber der Wechsel ist beendet: Das Feld „Farbe“ hat den Datentyp Text.',
      ),
    );
    const table = await screen.findByRole('table', { name: 'Felder am Typ Änderung' });
    await userEvent.click(within(table).getByRole('button', { name: 'Bearbeiten: Farbe' }));
    expect(within(await screen.findByRole('dialog')).getByLabelText('Standardwert')).toHaveValue(
      'Rot',
    );
  },
);

test('Stand nach verlorener Antwort nicht lesbar: Sperre bleibt mit Meldung, „Erneut prüfen“ löst sie', async () => {
  let online = false;
  const { calls } = await startRunWithBinding((call) => {
    if (call.path.endsWith('/migration')) return { status: 502 };
    if (call.method === 'PATCH') return online ? { json: COLOR } : { status: 502 };
    return undefined;
  });
  const message = await screen.findByRole('alert');
  expect(screen.queryByRole('dialog')).toBeNull();
  expect(message).toHaveTextContent('Der Stand des Felds „Farbe“');
  expect(message).toHaveTextContent('Zuordnungen bleiben gesperrt');
  expect(addButton()).toHaveAttribute('aria-disabled', 'true');
  // Ein zweiter Wechsel hübe sonst beim Ende die Sperre des ersten auf.
  const again = screen.getByRole('button', { name: 'Datentyp ändern: Farbe' });
  expect(again).toHaveAttribute('aria-disabled', 'true');
  expect(again).toHaveAccessibleDescription(/Zuordnungen bleiben gesperrt/);
  await userEvent.click(again);
  expect(screen.queryByRole('dialog')).toBeNull();

  const retry = screen.getByRole('button', { name: 'Erneut prüfen' });
  await userEvent.click(retry);
  await waitFor(() => expect(calls.filter((c) => c.method === 'PATCH')).toHaveLength(2));
  expect(await screen.findByRole('alert')).toBeInTheDocument();
  expect(retry).toHaveFocus();
  expect(addButton()).toHaveAttribute('aria-disabled', 'true');

  online = true;
  const loads = () => calls.filter((c) => c.path.endsWith('/t-change/fields')).length;
  const before = loads();
  await userEvent.click(retry);
  await waitFor(() =>
    expect(screen.getByRole('status')).toHaveTextContent(
      'Der Datentyp von „Farbe“ wurde nicht geändert, er ist weiterhin Auswahl.',
    ),
  );
  expect(screen.queryByRole('alert')).toBeNull();
  await waitFor(() => expect(addButton()).toHaveAttribute('aria-disabled', 'false'));
  expect(loads()).toBe(before + 1);
  await waitFor(() => expect(screen.getByRole('button', { name: 'Feld anlegen' })).toHaveFocus());
});

test('Lauf gelungen, Feld danach nicht lesbar: Sperre bleibt, das Ergebnis geht nicht verloren', async () => {
  let online = false;
  await startRunWithBinding((call, ran) => {
    if (call.method === 'PATCH') {
      return online ? problem(412, 'field.revisionConflict') : { status: 502 };
    }
    if (!ran || call.method !== 'GET') return undefined;
    if (call.path.endsWith('/f-color')) return online ? { json: COLOR_TEXT } : { status: 502 };
    return undefined;
  });
  expect(await screen.findByRole('alert')).toHaveTextContent('Zuordnungen bleiben gesperrt');
  expect(addButton()).toHaveAttribute('aria-disabled', 'true');
  online = true;
  await userEvent.click(screen.getByRole('button', { name: 'Erneut prüfen' }));
  await waitFor(() =>
    expect(screen.getByRole('status')).toHaveTextContent('Umgewandelt: 4, gelöscht: 0'),
  );
  await waitFor(() => expect(addButton()).toHaveAttribute('aria-disabled', 'false'));
});
