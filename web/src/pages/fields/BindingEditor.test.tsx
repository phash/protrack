import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { mockFetch, problem, type MockCall, type MockReply } from '../../test/mockFetch';
import { renderWithI18n } from '../../test/renderWithI18n';
import { CHANGE, RISK } from '../../test/workItemTypes';
import { binding, COLOR, CUSTOMER, EFFORT, NOTE } from '../../test/fields';
import { FieldManager } from './FieldManager';

const GLOBAL = '/api/v1/admin';
const PROJECT = '/api/v1/projects/PT';
const OWNER = { ...NOTE, id: 'f-owner', key: 'owner', name: 'Abnehmer', dataType: 'user' };
const TAGS = { ...COLOR, id: 'f-tags', key: 'tags', name: 'Etiketten', dataType: 'multi_select' };

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

function api(
  data: { fields: unknown[]; bindings?: unknown[]; types?: unknown[] },
  extra: (call: MockCall) => MockReply | undefined = () => undefined,
) {
  return mockFetch((call) => {
    const custom = extra(call);
    if (custom !== undefined) return custom;
    if (call.method === 'DELETE') return { status: 204 };
    if (call.method !== 'GET') return { json: {} };
    if (/work-item-types\/[^/]+\/fields$/.test(call.path)) return { json: data.bindings ?? [] };
    if (call.path.endsWith('/work-item-types')) return { json: data.types ?? [CHANGE] };
    if (call.path.endsWith('/admin/users')) {
      return {
        json: [
          { id: 'u1', displayName: 'Ada', status: 'ACTIVE' },
          { id: 'u2', displayName: 'Bob', status: 'LOCKED' },
        ],
      };
    }
    return { json: data.fields };
  });
}

async function chooseType(name: string): Promise<HTMLElement> {
  await screen.findByRole('option', { name });
  await userEvent.selectOptions(screen.getByLabelText('Typ'), name);
  return screen.findByRole('table', { name: /^Felder am Typ/ });
}

const puts = (calls: MockCall[]) => calls.filter((c) => c.method === 'PUT');

test('zeigt Position, Pflicht und Standardwert als Text', async () => {
  api({
    fields: [COLOR, EFFORT, TAGS],
    bindings: [
      binding('t-change', 'f-color', { required: true, defaultValue: 'o-blue', position: 1 }),
      binding('t-change', 'f-effort', { defaultValue: 1.5, position: 2 }),
      binding('t-change', 'f-tags', { defaultValue: ['o-red', 'o-green'], position: 3 }),
    ],
  });
  await renderWithI18n(<FieldManager scope="global" />);
  const table = await chooseType('Änderung (change)');
  const cells = (name: RegExp) =>
    within(within(table).getByRole('row', { name }))
      .getAllByRole('cell')
      .slice(0, 4)
      .map((c) => c.textContent);
  expect(cells(/Farbe/)).toEqual(['1', 'ja', 'Blau (archiviert)', 'allen Projekten']);
  expect(cells(/Aufwand/)).toEqual(['2', 'nein', '1,5', 'allen Projekten']);
  expect(cells(/Etiketten/)[2]).toBe('Rot, Grün');
});

test('Feld zuordnen mit Pflicht, Standardwert und Position; archivierte Auswahl steht nicht zur Wahl', async () => {
  const { calls } = api({
    fields: [COLOR, NOTE],
    bindings: [binding('t-change', 'f-note', { position: 4 })],
  });
  await renderWithI18n(<FieldManager scope="global" />);
  await chooseType('Änderung (change)');
  const user = userEvent.setup();
  await user.click(screen.getByRole('button', { name: 'Feld zuordnen' }));
  const dialog = await screen.findByRole('dialog', { name: 'Feld zuordnen' });
  const field = within(dialog).getByLabelText('Feld');
  expect(within(field).queryByRole('option', { name: /Notiz/ })).toBeNull();
  await user.selectOptions(field, 'Farbe (color)');
  await user.click(within(dialog).getByRole('checkbox', { name: 'Pflichtfeld' }));
  const value = within(dialog).getByLabelText('Standardwert');
  expect(
    within(value)
      .getAllByRole('option')
      .map((o) => o.textContent),
  ).toEqual(['kein Standardwert', 'Rot', 'Grün']);
  await user.selectOptions(value, 'Grün');
  expect(within(dialog).getByLabelText('Position')).toHaveValue(5);
  await user.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(puts(calls)[0]).toMatchObject({
    path: `${GLOBAL}/work-item-types/t-change/fields/f-color`,
    body: { required: true, defaultValue: 'o-green', position: 5 },
  });
  // Das Feld ist jetzt verwendet, deshalb lädt auch die Feldliste neu.
  expect(calls.filter((c) => c.path === `${GLOBAL}/fields`)).toHaveLength(2);
});

const DEFAULTS: [string, object, (dialog: HTMLElement) => Promise<void>, string][] = [
  [
    'Text',
    NOTE,
    (d) => userEvent.type(within(d).getByLabelText('Standardwert'), 'offen'),
    '"offen"',
  ],
  [
    'Zahl',
    EFFORT,
    (d) => userEvent.type(within(d).getByLabelText('Standardwert'), '0,30000000000000001'),
    '0.30000000000000001',
  ],
  [
    'Datum',
    { ...NOTE, dataType: 'date' },
    (d) => userEvent.type(within(d).getByLabelText('Standardwert'), '2026-12-25'),
    '"2026-12-25"',
  ],
  [
    'Ja/Nein',
    { ...NOTE, dataType: 'boolean' },
    (d) => userEvent.selectOptions(within(d).getByLabelText('Standardwert'), 'nein'),
    'false',
  ],
  [
    'Mehrfachauswahl',
    TAGS,
    async (d) => {
      const group = within(d).getByRole('group', { name: 'Standardwert' });
      await userEvent.click(within(group).getByRole('checkbox', { name: 'Grün' }));
      await userEvent.click(within(group).getByRole('checkbox', { name: 'Rot' }));
    },
    '["o-red","o-green"]',
  ],
  [
    'Benutzer',
    OWNER,
    async (d) => {
      const value = within(d).getByLabelText('Standardwert');
      await within(value).findByRole('option', { name: 'Ada' });
      expect(within(value).queryByRole('option', { name: 'Bob' })).toBeNull();
      await userEvent.selectOptions(value, 'Ada');
    },
    '"u1"',
  ],
  ['leer', NOTE, () => Promise.resolve(), 'null'],
];

test.each(DEFAULTS)('Standardwert %s in der Form des Vertrags', async (_, field, enter, json) => {
  const id = (field as { id: string }).id;
  const { fetch } = api({ fields: [field], bindings: [binding('t-change', id)] });
  await renderWithI18n(<FieldManager scope="global" />);
  const table = await chooseType('Änderung (change)');
  await userEvent.click(within(table).getByRole('button', { name: /^Bearbeiten/ }));
  const dialog = await screen.findByRole('dialog');
  await enter(dialog);
  await userEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  const put = fetch.mock.calls.find((c) => (c[1] as RequestInit).method === 'PUT');
  expect((put?.[1] as RequestInit).body).toBe(
    `{"required":false,"defaultValue":${json},"position":0}`,
  );
});

test('keine Zahl als Standardwert: Hinweis, nichts wird gesendet', async () => {
  const { calls } = api({ fields: [EFFORT], bindings: [binding('t-change', 'f-effort')] });
  await renderWithI18n(<FieldManager scope="global" />);
  const table = await chooseType('Änderung (change)');
  await userEvent.click(within(table).getByRole('button', { name: /^Bearbeiten/ }));
  await userEvent.type(screen.getByLabelText('Standardwert'), 'x{Enter}');
  expect(screen.getByRole('alert')).toHaveTextContent('Das ist keine Zahl.');
  expect(screen.getByLabelText('Standardwert')).toHaveFocus();
  expect(puts(calls)).toHaveLength(0);
});

test('im Projekt: globales Feld am globalen Typ nur lesbar, eigenes Feld änderbar', async () => {
  const { calls } = api({
    types: [CHANGE, RISK],
    fields: [NOTE, EFFORT, CUSTOMER],
    bindings: [
      binding('t-change', 'f-note'),
      binding('t-change', 'f-customer', { projectId: 'p1', position: 1 }),
    ],
  });
  await renderWithI18n(<FieldManager scope={{ projectKey: 'PT' }} />);
  const table = await chooseType('Änderung (change)');
  const global = within(table).getByRole('row', { name: /Notiz/ });
  expect(within(global).queryByRole('button')).toBeNull();
  expect(global).toHaveTextContent('Global, hier nur lesbar');
  const own = within(table).getByRole('row', { name: /Kunde/ });
  expect(own).toHaveTextContent('diesem Projekt');
  expect(within(own).getAllByRole('button')).toHaveLength(2);
  // Am globalen Typ stehen im Projekt nur eigene Felder zur Wahl; das eigene ist schon zugeordnet.
  await userEvent.click(screen.getByRole('button', { name: 'Feld zuordnen' }));
  const dialog = await screen.findByRole('dialog');
  expect(within(dialog).queryByRole('option', { name: /Aufwand/ })).toBeNull();
  expect(within(dialog).getByText(/Alle verfügbaren Felder/)).toBeInTheDocument();
  expect(calls.every((c) => c.path.startsWith(PROJECT))).toBe(true);
});

test('im Projekt: globales Feld am eigenen Typ zuordnen', async () => {
  const { calls } = api({ types: [CHANGE, RISK], fields: [NOTE] });
  await renderWithI18n(<FieldManager scope={{ projectKey: 'PT' }} />);
  await chooseType('Risiko (risk)');
  await userEvent.click(screen.getByRole('button', { name: 'Feld zuordnen' }));
  const dialog = await screen.findByRole('dialog');
  await userEvent.selectOptions(within(dialog).getByLabelText('Feld'), 'Notiz (note)');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  await waitFor(() =>
    expect(puts(calls)[0]?.path).toBe(`${PROJECT}/work-item-types/t-risk/fields/f-note`),
  );
});

test('im Projekt: Konto als Standardwert bleibt erhalten, ohne Verwaltungspfad', async () => {
  const { calls } = api({
    types: [RISK],
    fields: [OWNER],
    bindings: [binding('t-risk', 'f-owner', { defaultValue: 'u9' })],
  });
  await renderWithI18n(<FieldManager scope={{ projectKey: 'PT' }} />);
  const table = await chooseType('Risiko (risk)');
  await userEvent.click(within(table).getByRole('button', { name: /^Bearbeiten/ }));
  const dialog = await screen.findByRole('dialog');
  expect(within(dialog).getByLabelText('Standardwert')).toHaveValue('u9');
  expect(within(dialog).getByLabelText('Standardwert')).toHaveAccessibleDescription(
    /wählt ein Administrator.*Füllt das Feld beim Anlegen/,
  );
  await userEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  await waitFor(() => expect(puts(calls)[0]?.body).toMatchObject({ defaultValue: 'u9' }));
  expect(calls.every((c) => c.path.startsWith(PROJECT))).toBe(true);
});

test('Lösen fragt nach und nennt die Folge, danach steht der Fokus auf „Feld zuordnen“', async () => {
  let gone = false;
  const { calls } = api({ fields: [NOTE] }, (call) => {
    if (call.method === 'DELETE') gone = true;
    return call.method === 'GET' && call.path.endsWith('t-change/fields')
      ? { json: gone ? [] : [binding('t-change', 'f-note')] }
      : undefined;
  });
  await renderWithI18n(<FieldManager scope="global" />);
  await chooseType('Änderung (change)');
  await userEvent.click(screen.getByRole('button', { name: 'Lösen: Notiz' }));
  const dialog = await screen.findByRole('dialog', { name: 'Feld vom Typ lösen?' });
  expect(dialog).toHaveTextContent('Die Werte bleiben gespeichert');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Lösen' }));
  await waitFor(() => expect(screen.getByRole('button', { name: 'Feld zuordnen' })).toHaveFocus());
  expect(calls.find((c) => c.method === 'DELETE')?.path).toBe(
    `${GLOBAL}/work-item-types/t-change/fields/f-note`,
  );
});

test('Fehler beim Zuordnen steht im Dialog, die Eingaben bleiben', async () => {
  api({ fields: [NOTE] }, (call) =>
    call.method === 'PUT' ? problem(409, 'field.limitReached') : undefined,
  );
  await renderWithI18n(<FieldManager scope="global" />);
  await chooseType('Änderung (change)');
  await userEvent.click(screen.getByRole('button', { name: 'Feld zuordnen' }));
  const dialog = await screen.findByRole('dialog');
  await userEvent.selectOptions(within(dialog).getByLabelText('Feld'), 'Notiz (note)');
  await userEvent.type(within(dialog).getByLabelText('Standardwert'), 'offen');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  expect(await within(dialog).findByRole('alert')).toHaveTextContent('Höchstzahl');
  expect(within(dialog).getByLabelText('Standardwert')).toHaveValue('offen');
});

test.each([NOTE, EFFORT, COLOR, { ...NOTE, dataType: 'date' }])(
  'der Hinweis zum Standardwert hängt an der Eingabe (%#)',
  async (field) => {
    api({ fields: [field], bindings: [binding('t-change', field.id)] });
    await renderWithI18n(<FieldManager scope="global" />);
    const table = await chooseType('Änderung (change)');
    await userEvent.click(within(table).getByRole('button', { name: /^Bearbeiten/ }));
    expect(screen.getByLabelText('Standardwert')).toHaveAccessibleDescription(/Füllt das Feld/);
  },
);

test('„Felder je Typ“ ist eine Überschrift', async () => {
  api({ fields: [] });
  await renderWithI18n(<FieldManager scope="global" />);
  expect(
    await screen.findByRole('heading', { name: 'Felder je Typ', level: 3 }),
  ).toBeInTheDocument();
});
