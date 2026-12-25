import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { mockFetch, problem, type MockCall, type MockReply } from '../../test/mockFetch';
import { renderWithI18n } from '../../test/renderWithI18n';
import { COLOR, CUSTOMER, EFFORT, NOTE } from '../../test/fields';
import { FieldManager } from './FieldManager';

const GLOBAL = '/api/v1/admin/fields';
const PROJECT = '/api/v1/projects/PT/fields';

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

function api(
  fields: unknown[],
  extra: (call: MockCall) => MockReply | Promise<MockReply> | undefined = () => undefined,
) {
  return mockFetch((call) => {
    const custom = extra(call);
    if (custom !== undefined) return custom;
    if (call.method !== 'GET') return { status: 204 };
    return { json: call.path.endsWith('/fields') ? fields : [] };
  });
}

async function openDialog(button: string): Promise<HTMLElement> {
  await userEvent.click(await screen.findByRole('button', { name: button }));
  return screen.findByRole('dialog');
}

const sent = (calls: MockCall[], method: string) => calls.filter((c) => c.method === method);

test('Liste zeigt Datentyp, Prüfung in deutscher Schreibweise und Verwendung', async () => {
  const due = {
    ...NOTE,
    id: 'f-due',
    name: 'Abnahme',
    dataType: 'date',
    validation: { earliest: '2026-01-31' },
    inUse: null,
  };
  api([NOTE, EFFORT, due]);
  await renderWithI18n(<FieldManager scope="global" />);
  const table = await screen.findByRole('table', { name: 'Globale Felder' });
  const cells = (name: RegExp) =>
    within(within(table).getByRole('row', { name }))
      .getAllByRole('cell')
      .slice(0, 3)
      .map((cell) => cell.textContent);
  expect(cells(/Notiz/)).toEqual(['Text', 'höchstens 100 Zeichen', 'nicht verwendet']);
  expect(cells(/Aufwand/)).toEqual(['Zahl', '0,5 bis 100', 'verwendet']);
  expect(cells(/Abnahme/)).toEqual(['Datum', 'ab 31.01.2026', 'unbekannt']);
});

test('verwendetes Feld ist nicht löschbar und nennt den Grund, unbekannte Nutzung sperrt nicht', async () => {
  api([EFFORT, { ...NOTE, inUse: null }]);
  await renderWithI18n(<FieldManager scope="global" />);
  const used = await screen.findByRole('button', { name: 'Löschen: Aufwand' });
  expect(used).toBeDisabled();
  expect(used).toHaveAccessibleDescription(/An einen Typ gebunden/);
  expect(screen.getByRole('button', { name: 'Löschen: Notiz' })).toBeEnabled();
  expect(screen.queryByText('nicht verwendet')).toBeNull();
});

test('im Projekt: globale Felder nur lesend, eigene änderbar, nur Pfade des Projekts', async () => {
  const { calls } = api([COLOR, CUSTOMER]);
  await renderWithI18n(<FieldManager scope={{ projectKey: 'PT' }} />);
  const global = await screen.findByRole('table', { name: 'Globale Felder (nur lesend)' });
  expect(within(global).getAllByRole('rowheader')).toHaveLength(1);
  expect(within(global).queryByRole('button')).toBeNull();
  const own = screen.getByRole('table', { name: 'Felder dieses Projekts' });
  expect(
    within(own)
      .getAllByRole('button')
      .map((b) => b.textContent),
  ).toEqual(['Bearbeiten', 'Datentyp ändern', 'Löschen']);
  expect(calls.every((c) => c.path.startsWith('/api/v1/projects/PT/'))).toBe(true);
});

const INPUTS: [string, string[]][] = [
  ['Text', ['Höchstlänge in Zeichen']],
  ['Zahl', ['Kleinster Wert', 'Größter Wert']],
  ['Datum', ['Frühestes Datum', 'Spätestes Datum']],
  ['Ja/Nein', []],
  ['Auswahl', []],
  ['Mehrfachauswahl', []],
  ['Benutzer', []],
];

test.each(INPUTS)('Prüfungsfelder zu %s', async (dataType, labels) => {
  api([]);
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Feld anlegen');
  await userEvent.selectOptions(within(dialog).getByLabelText('Datentyp'), dataType);
  const group = within(dialog).getByRole('group', { name: 'Prüfung' });
  expect([...group.querySelectorAll('label')].map((label) => label.textContent)).toEqual(labels);
  const none = within(group).queryByText('Für diesen Datentyp gibt es keine Prüfung.');
  if (labels.length === 0) expect(none).toBeInTheDocument();
  else expect(none).toBeNull();
});

test('Zahlfeld anlegen: Grenzen gehen Stelle für Stelle hinaus', async () => {
  const { calls, fetch } = api([]);
  await renderWithI18n(<FieldManager scope="global" />);
  const user = userEvent.setup();
  const dialog = await openDialog('Feld anlegen');
  await user.type(within(dialog).getByLabelText('Schlüssel'), 'effort');
  await user.type(within(dialog).getByLabelText('Name'), 'Aufwand');
  await user.selectOptions(within(dialog).getByLabelText('Datentyp'), 'Zahl');
  await user.type(within(dialog).getByLabelText('Kleinster Wert'), '0,30000000000000001');
  await user.type(within(dialog).getByLabelText('Größter Wert'), '123456789012345');
  await user.click(within(dialog).getByRole('button', { name: 'Anlegen' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(sent(calls, 'POST')[0]?.path).toBe(GLOBAL);
  const init = fetch.mock.calls.find((c) => (c[1] as RequestInit).method === 'POST')?.[1];
  expect((init as RequestInit).body).toBe(
    '{"key":"effort","name":"Aufwand","dataType":"number","validation":{"min":0.30000000000000001,"max":123456789012345}}',
  );
});

test('keine Zahl: Hinweis am Feld, nichts wird gesendet', async () => {
  const { calls } = api([EFFORT]);
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Bearbeiten: Aufwand');
  const min = within(dialog).getByLabelText('Kleinster Wert');
  expect(min).toHaveValue('0,5');
  await userEvent.clear(min);
  await userEvent.type(min, 'viel{Enter}');
  expect(within(dialog).getByRole('alert')).toHaveTextContent('Das ist keine Zahl.');
  expect(min).toBeInvalid();
  expect(min).toHaveFocus();
  expect(sent(calls, 'PATCH')).toHaveLength(0);
});

test('Bearbeiten: Schlüssel und Datentyp gesperrt mit Grund, Speichern mit If-Match', async () => {
  const { calls } = api([NOTE], (call) =>
    call.method === 'PATCH' ? { json: { ...NOTE, name: 'Merker', revision: 2 } } : undefined,
  );
  await renderWithI18n(<FieldManager scope="global" />);
  const user = userEvent.setup();
  const dialog = await openDialog('Bearbeiten: Notiz');
  expect(within(dialog).getByLabelText('Schlüssel')).toBeDisabled();
  expect(within(dialog).getByLabelText('Datentyp')).toBeDisabled();
  expect(within(dialog).getByLabelText('Datentyp')).toHaveAccessibleDescription(/Probelauf/);
  await user.clear(within(dialog).getByLabelText('Name'));
  await user.type(within(dialog).getByLabelText('Name'), 'Merker');
  await user.clear(within(dialog).getByLabelText('Höchstlänge in Zeichen'));
  await user.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(sent(calls, 'PATCH')[0]).toMatchObject({
    path: `${GLOBAL}/f-note`,
    body: { name: 'Merker', validation: {} },
    headers: { 'If-Match': '"1"' },
  });
});

test('nach dem Setzen der Auswahl gilt für das nächste Ändern die neue Revision', async () => {
  let current = { ...COLOR };
  const { calls } = mockFetch((call) => {
    if (call.method === 'PUT' || call.method === 'PATCH') {
      current = { ...current, revision: current.revision + 1 };
      return { json: current };
    }
    // Die Liste antwortet nach dem Speichern absichtlich nie: Die Antwort selbst muss reichen.
    if (call.path === GLOBAL && current.revision > 3)
      return new Promise<MockReply>(() => undefined);
    return { json: call.path === GLOBAL ? [current] : [] };
  });
  await renderWithI18n(<FieldManager scope="global" />);
  await userEvent.click(
    within(await openDialog('Auswahlwerte: Farbe')).getByRole('button', { name: 'Speichern' }),
  );
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  await userEvent.click(
    within(await openDialog('Bearbeiten: Farbe')).getByRole('button', { name: 'Speichern' }),
  );
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(calls.filter((c) => c.headers['If-Match']).map((c) => c.headers['If-Match'])).toEqual([
    '"3"',
    '"4"',
  ]);
});

test('412: Eingaben bleiben, erneutes Speichern überschreibt nicht, „Neu laden“ holt den Stand', async () => {
  let fresh = false;
  const newer = { ...NOTE, name: 'Fremd', revision: 2 };
  const { calls } = api([], (call) => {
    if (call.method === 'PATCH') {
      if (call.headers['If-Match'] === '"2"') return { json: { ...newer, revision: 3 } };
      fresh = true;
      return problem(412, 'field.revisionConflict');
    }
    if (call.path === `${GLOBAL}/f-note`) return { json: newer };
    return call.path === GLOBAL ? { json: [fresh ? newer : NOTE] } : undefined;
  });
  await renderWithI18n(<FieldManager scope="global" />);
  const user = userEvent.setup();
  const dialog = await openDialog('Bearbeiten: Notiz');
  const name = within(dialog).getByLabelText('Name');
  await user.clear(name);
  await user.type(name, 'Meins');
  const save = within(dialog).getByRole('button', { name: 'Speichern' });
  await user.click(save);
  expect(await within(dialog).findByRole('alert')).toHaveTextContent('inzwischen geändert');
  expect(await screen.findByRole('rowheader', { name: /Fremd/ })).toBeInTheDocument();
  expect(name).toHaveValue('Meins');
  await user.click(save);
  await waitFor(() => expect(sent(calls, 'PATCH')).toHaveLength(2));
  expect(sent(calls, 'PATCH')[1]?.headers['If-Match']).toBe('"1"');

  await user.click(await within(dialog).findByRole('button', { name: 'Neu laden' }));
  await waitFor(() => expect(screen.getByLabelText('Name')).toHaveValue('Fremd'));
  const reloaded = screen.getByRole('dialog');
  expect(within(reloaded).queryByRole('alert')).toBeNull();
  expect(reloaded).toContainElement(document.activeElement as HTMLElement);
  await user.click(within(reloaded).getByRole('button', { name: 'Speichern' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(sent(calls, 'PATCH')[2]?.headers['If-Match']).toBe('"2"');
});

test('Fehler beim Anlegen steht im Dialog, die Eingaben bleiben', async () => {
  api([], (call) => (call.method === 'POST' ? problem(409, 'field.keyTaken') : undefined));
  await renderWithI18n(<FieldManager scope="global" />);
  const user = userEvent.setup();
  const dialog = await openDialog('Feld anlegen');
  await user.type(within(dialog).getByLabelText('Schlüssel'), 'note');
  await user.type(within(dialog).getByLabelText('Name'), 'Notiz{Enter}');
  expect(await within(dialog).findByRole('alert')).toHaveTextContent(
    'Dieser Feldschlüssel ist schon vergeben.',
  );
  expect(within(dialog).getByLabelText('Name')).toHaveValue('Notiz');
  expect(within(dialog).queryByRole('button', { name: 'Neu laden' })).toBeNull();
});

test('Löschen fragt nach, danach steht der Fokus auf „Feld anlegen“', async () => {
  let gone = false;
  const { calls } = api([], (call) => {
    if (call.method === 'DELETE') gone = true;
    return call.path === PROJECT ? { json: gone ? [] : [CUSTOMER] } : undefined;
  });
  await renderWithI18n(<FieldManager scope={{ projectKey: 'PT' }} />);
  const dialog = await openDialog('Löschen: Kunde');
  expect(sent(calls, 'DELETE')).toHaveLength(0);
  await userEvent.click(within(dialog).getByRole('button', { name: 'Endgültig löschen' }));
  await waitFor(() => expect(screen.getByRole('button', { name: 'Feld anlegen' })).toHaveFocus());
  expect(sent(calls, 'DELETE')[0]?.path).toBe(`${PROJECT}/f-customer`);
});

test('Feld verschwindet beim Bearbeiten: Dialog schließt, Fehler auf der Seite', async () => {
  let gone = false;
  api([], (call) => {
    if (call.method === 'PATCH') {
      gone = true;
      return problem(404, 'field.notFound');
    }
    return call.path === GLOBAL ? { json: gone ? [] : [NOTE] } : undefined;
  });
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Bearbeiten: Notiz');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(screen.getByRole('alert')).toHaveTextContent('Das Feld wurde nicht gefunden.');
  await waitFor(() => expect(screen.getByRole('button', { name: 'Feld anlegen' })).toHaveFocus());
});

test('Ladefehler erscheint als Katalogtext', async () => {
  mockFetch(() => problem(403, 'auth.forbidden'));
  await renderWithI18n(<FieldManager scope="global" />);
  expect((await screen.findAllByRole('alert'))[0]).toHaveTextContent(
    'Dafür fehlt die Berechtigung.',
  );
});

test('ein Punkt wird mit Begründung abgelehnt, denn 1.000 ist mehrdeutig', async () => {
  const { calls } = api([EFFORT]);
  await renderWithI18n(<FieldManager scope="global" />);
  const dialog = await openDialog('Bearbeiten: Aufwand');
  const max = within(dialog).getByLabelText('Größter Wert');
  await userEvent.clear(max);
  await userEvent.type(max, '1.000{Enter}');
  expect(within(dialog).getByRole('alert')).toHaveTextContent('Bitte ohne Punkt');
  expect(max).toHaveFocus();
  expect(sent(calls, 'PATCH')).toHaveLength(0);
});
