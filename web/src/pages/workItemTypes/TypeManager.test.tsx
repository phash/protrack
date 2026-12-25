import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { mockFetch, problem, type MockCall, type MockReply } from '../../test/mockFetch';
import { renderWithI18n } from '../../test/renderWithI18n';
import { CHANGE, PHASE, RISK } from '../../test/workItemTypes';
import { TypeManager } from './TypeManager';

const GLOBAL = '/api/v1/admin/work-item-types';
const PROJECT = '/api/v1/projects/PT/work-item-types';

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

function api(types: unknown[], extra: (call: MockCall) => MockReply | undefined = () => undefined) {
  return mockFetch((call) => {
    const custom = extra(call);
    if (custom !== undefined) return custom;
    return call.method === 'GET' ? { json: types } : { status: 204 };
  });
}

async function openEdit(name: string): Promise<HTMLElement> {
  await userEvent.click(await screen.findByRole('button', { name: `Bearbeiten: ${name}` }));
  return screen.findByRole('dialog', { name: 'Typ bearbeiten' });
}

const box = (dialog: HTMLElement, name: string) => within(dialog).getByRole('checkbox', { name });
const CAPABILITIES = [
  'Terminierbar',
  'Meilenstein',
  'Container',
  'Schätzbar',
  'Sprintfähig',
  'Unterpunkt',
];

test('zeigt feste und freie Typen mit Eigenschaften und Icon', async () => {
  api([CHANGE, PHASE]);
  await renderWithI18n(<TypeManager scope="global" />);
  const fixed = await screen.findByRole('table', { name: 'Feste Typen' });
  const free = screen.getByRole('table', { name: 'Freie Typen' });
  expect(within(fixed).getByRole('rowheader', { name: /Phase/ })).toBeInTheDocument();
  const row = within(free).getByRole('row', { name: /Änderung/ });
  expect(within(row).getByRole('img', { name: 'Zahnrad' })).toBeInTheDocument();
  expect(within(row).getByRole('cell', { name: 'Terminierbar' })).toBeInTheDocument();
  expect(within(row).getByRole('cell', { name: 'Phase' })).toBeInTheDocument();
  expect(within(row).getByRole('cell', { name: 'ja' })).toBeInTheDocument();
});

test('legt einen freien Typ an und lädt die Liste neu', async () => {
  const { calls } = api([PHASE], (call) =>
    call.method === 'POST' ? { status: 201, json: CHANGE } : undefined,
  );
  await renderWithI18n(<TypeManager scope="global" />);
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Typ anlegen' }));
  const dialog = await screen.findByRole('dialog', { name: 'Typ anlegen' });
  await user.type(within(dialog).getByLabelText('Schlüssel'), 'change');
  await user.type(within(dialog).getByLabelText('Name'), 'Änderung');
  await user.click(within(dialog).getByRole('radio', { name: 'Zahnrad' }));
  // Reihenfolge der Klicks ist egal, gesendet wird die Reihenfolge des Vertrags.
  await user.click(box(dialog, 'Schätzbar'));
  await user.click(box(dialog, 'Terminierbar'));
  await user.click(box(dialog, 'Phase (phase)'));
  await user.click(box(dialog, 'Darf oben stehen (ohne Elternteil)'));
  await user.click(within(dialog).getByRole('button', { name: 'Anlegen' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(calls.find((c) => c.method === 'POST')).toMatchObject({
    path: GLOBAL,
    body: {
      key: 'change',
      name: 'Änderung',
      icon: 'gear',
      capabilities: ['schedulable', 'estimable'],
      parentTypeIds: ['t-phase'],
      mayBeRoot: true,
    },
  });
  expect(calls.filter((c) => c.method === 'GET')).toHaveLength(2);
});

// Beide Fälle: Die Sperre folgt aus „fest“, nicht erst aus der Nutzung durch Tickets.
test.each([
  { inUse: false, state: 'ungenutzt' },
  { inUse: true, state: 'genutzt' },
])(
  'fester Typ ($state): nur Name und Icon änderbar, Rest gesperrt mit Grund',
  async ({ inUse }) => {
    const { calls } = api([{ ...PHASE, inUse }]);
    await renderWithI18n(<TypeManager scope="global" />);
    const user = userEvent.setup();
    const dialog = await openEdit('Phase');
    expect(screen.queryByRole('button', { name: 'Löschen: Phase' })).toBeNull();
    const reason = 'Fester Typ: Nur Name und Icon lassen sich ändern.';
    for (const name of [...CAPABILITIES, 'Phase (phase)', 'Darf oben stehen (ohne Elternteil)']) {
      expect(box(dialog, name)).toBeDisabled();
      expect(box(dialog, name)).toHaveAccessibleDescription(reason);
    }
    expect(within(dialog).getByLabelText('Schlüssel')).toBeDisabled();
    expect(within(dialog).getByLabelText('Schlüssel')).toHaveAccessibleDescription(
      'Der Schlüssel lässt sich nach dem Anlegen nicht ändern.',
    );
    const name = within(dialog).getByLabelText('Name');
    await user.clear(name);
    await user.type(name, 'Abschnitt');
    await user.click(within(dialog).getByRole('radio', { name: 'Fahne' }));
    await user.click(within(dialog).getByRole('button', { name: 'Speichern' }));
    expect(calls.find((c) => c.method === 'PATCH')).toMatchObject({
      path: `${GLOBAL}/t-phase`,
      body: {
        name: 'Abschnitt',
        icon: 'flag',
        capabilities: ['schedulable', 'container'],
        parentTypeIds: ['t-phase'],
        mayBeRoot: true,
      },
    });
  },
);

test('genutzter freier Typ: Fähigkeiten und Löschen gesperrt mit Grund, Eltern änderbar', async () => {
  api([PHASE, { ...CHANGE, inUse: true }]);
  await renderWithI18n(<TypeManager scope="global" />);
  const remove = await screen.findByRole('button', { name: 'Löschen: Änderung' });
  expect(remove).toBeDisabled();
  expect(remove).toHaveAccessibleDescription('Wird von Tickets genutzt.');
  const dialog = await openEdit('Änderung');
  for (const name of CAPABILITIES) {
    expect(box(dialog, name)).toBeDisabled();
    expect(box(dialog, name)).toHaveAccessibleDescription(
      'Tickets nutzen diesen Typ, deshalb lassen sich die Fähigkeiten nicht ändern.',
    );
  }
  expect(box(dialog, 'Phase (phase)')).toBeEnabled();
  expect(box(dialog, 'Darf oben stehen (ohne Elternteil)')).toBeEnabled();
});

test('Unterpunkt sperrt „darf oben stehen“ und sendet mayBeRoot false', async () => {
  const { calls } = api([CHANGE]);
  await renderWithI18n(<TypeManager scope="global" />);
  const user = userEvent.setup();
  const dialog = await openEdit('Änderung');
  const root = box(dialog, 'Darf oben stehen (ohne Elternteil)');
  expect(root).toBeChecked();
  await user.click(box(dialog, 'Unterpunkt'));
  expect(root).toBeDisabled();
  expect(root).not.toBeChecked();
  expect(root).toHaveAccessibleDescription(
    'Ein Unterpunkt braucht ein Elternteil und darf nicht oben stehen.',
  );
  await user.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  expect(calls.find((c) => c.method === 'PATCH')?.body).toMatchObject({
    capabilities: ['schedulable', 'subitem'],
    mayBeRoot: false,
  });
});

test('Meilenstein und Container schließen sich aus', async () => {
  api([CHANGE]);
  await renderWithI18n(<TypeManager scope="global" />);
  const user = userEvent.setup();
  const dialog = await openEdit('Änderung');
  await user.click(box(dialog, 'Meilenstein'));
  expect(box(dialog, 'Container')).toBeDisabled();
  expect(box(dialog, 'Container')).toHaveAccessibleDescription(
    'Meilenstein und Container schließen sich aus.',
  );
  expect(box(dialog, 'Meilenstein')).toBeEnabled();
  await user.click(box(dialog, 'Meilenstein'));
  await user.click(box(dialog, 'Container'));
  expect(box(dialog, 'Meilenstein')).toBeDisabled();
  expect(box(dialog, 'Container')).toBeEnabled();
});

test('im Projekt: globale Typen nur lesend, eigene änderbar, Pfad des Projekts', async () => {
  const { calls } = api([CHANGE, PHASE, RISK]);
  await renderWithI18n(<TypeManager scope={{ projectKey: 'PT' }} />);
  const user = userEvent.setup();
  const global = await screen.findByRole('table', { name: 'Globale Typen (nur lesend)' });
  expect(within(global).getAllByRole('rowheader')).toHaveLength(2);
  expect(within(global).queryByRole('button')).toBeNull();
  const own = screen.getByRole('table', { name: 'Typen dieses Projekts' });
  expect(within(own).getAllByRole('rowheader')).toHaveLength(1);
  const dialog = await openEdit('Risiko');
  expect(box(dialog, 'Änderung (change)')).toBeChecked();
  expect(box(dialog, 'Phase (phase)')).not.toBeChecked();
  await user.click(box(dialog, 'Phase (phase)'));
  await user.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  const patch = calls.find((c) => c.method === 'PATCH');
  expect(patch?.path).toBe(`${PROJECT}/t-risk`);
  expect(patch?.body).toMatchObject({ parentTypeIds: ['t-change', 't-phase'] });
  expect(calls.every((c) => c.path.startsWith(PROJECT))).toBe(true);
});

test('Fehler beim Anlegen erscheint als Katalogtext im Dialog, die Eingaben bleiben', async () => {
  api([], (call) => (call.method === 'POST' ? problem(409, 'type.keyTaken') : undefined));
  await renderWithI18n(<TypeManager scope="global" />);
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Typ anlegen' }));
  const dialog = await screen.findByRole('dialog');
  await user.type(within(dialog).getByLabelText('Schlüssel'), 'change');
  await user.type(within(dialog).getByLabelText('Name'), 'Änderung');
  await user.click(within(dialog).getByRole('button', { name: 'Anlegen' }));
  expect(await within(dialog).findByRole('alert')).toHaveTextContent(
    'Dieser Typschlüssel ist schon vergeben.',
  );
  expect(within(dialog).getByLabelText('Schlüssel')).toHaveValue('change');
  await user.click(within(dialog).getByRole('button', { name: 'Abbrechen' }));
  expect(screen.queryByRole('alert')).toBeNull();
});

test('Nutzung unbekannt (null): nichts gesperrt, kein Grund', async () => {
  api([PHASE, { ...CHANGE, inUse: null }]);
  await renderWithI18n(<TypeManager scope="global" />);
  const remove = await screen.findByRole('button', { name: 'Löschen: Änderung' });
  expect(remove).toBeEnabled();
  expect(remove).not.toHaveAccessibleDescription();
  expect(screen.queryByText('Wird von Tickets genutzt.')).toBeNull();
  const dialog = await openEdit('Änderung');
  expect(box(dialog, 'Terminierbar')).toBeEnabled();
  expect(box(dialog, 'Terminierbar')).not.toHaveAccessibleDescription();
});

test('type.inUse beim Speichern: Liste neu geladen, Fähigkeiten gesperrt, erneut speicherbar', async () => {
  let used = false;
  const { calls } = mockFetch((call) => {
    if (call.method === 'GET') return { json: [{ ...CHANGE, parentTypeIds: [], inUse: used }] };
    if (used) return { json: CHANGE };
    used = true;
    return problem(409, 'type.inUse');
  });
  await renderWithI18n(<TypeManager scope="global" />);
  const user = userEvent.setup();
  const dialog = await openEdit('Änderung');
  await user.click(box(dialog, 'Schätzbar'));
  await user.keyboard('{Enter}');
  expect(await within(dialog).findByRole('alert')).toHaveTextContent('Tickets nutzen diesen Typ');
  await waitFor(() => expect(box(dialog, 'Schätzbar')).toBeDisabled());
  // Das Feld mit dem Fokus ist jetzt gesperrt, der Fokus bleibt trotzdem im Dialog.
  expect(within(dialog).getByRole('button', { name: 'Speichern' })).toHaveFocus();
  expect(box(dialog, 'Schätzbar')).not.toBeChecked();
  await user.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(calls.filter((c) => c.method === 'PATCH')[1]?.body).toMatchObject({
    capabilities: ['schedulable'],
  });
});

test('Löschen fragt nach; type.usedAsParent erscheint als Katalogtext', async () => {
  const { calls } = api([CHANGE], (call) =>
    call.method === 'DELETE' ? problem(409, 'type.usedAsParent') : undefined,
  );
  await renderWithI18n(<TypeManager scope="global" />);
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Löschen: Änderung' }));
  expect(calls.some((c) => c.method === 'DELETE')).toBe(false);
  const dialog = await screen.findByRole('dialog', { name: 'Typ löschen?' });
  await user.click(within(dialog).getByRole('button', { name: 'Endgültig löschen' }));
  expect(calls.find((c) => c.method === 'DELETE')?.path).toBe(`${GLOBAL}/t-change`);
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'Ein anderer Typ nennt diesen Typ als erlaubtes Elternteil.',
  );
});

test('Ladefehler erscheint als Katalogtext', async () => {
  mockFetch(() => problem(403, 'auth.forbidden'));
  await renderWithI18n(<TypeManager scope="global" />);
  expect(await screen.findByRole('alert')).toHaveTextContent('Dafür fehlt die Berechtigung.');
  expect(screen.queryByRole('status')).toBeNull();
});

const NOTE = { ...CHANGE, id: 't-note', key: 'note', name: 'Notiz' };

/** Liste mit zwei freien Typen; die Antwort auf `PATCH` gibt erst der Test frei. */
function apiWithLateSave() {
  let answer: (reply: MockReply) => void = () => undefined;
  const { calls } = mockFetch((call) =>
    call.method === 'PATCH'
      ? new Promise<MockReply>((resolve) => {
          answer = resolve;
        })
      : { json: [CHANGE, NOTE] },
  );
  return { calls, answer: (reply: MockReply) => answer(reply) };
}

/** Speichert „Änderung“, bricht vor der Antwort ab und öffnet „Notiz“. */
async function cancelWhileSaving(): Promise<HTMLElement> {
  const user = userEvent.setup();
  const first = await openEdit('Änderung');
  await user.click(within(first).getByRole('button', { name: 'Speichern' }));
  await user.click(within(first).getByRole('button', { name: 'Abbrechen' }));
  const second = await openEdit('Notiz');
  expect(within(second).getByLabelText('Name')).toHaveValue('Notiz');
  return second;
}

test('später Fehler eines abgebrochenen Dialogs erscheint auf der Seite, nicht im neuen Dialog', async () => {
  const { calls, answer } = apiWithLateSave();
  await renderWithI18n(<TypeManager scope="global" />);
  const second = await cancelWhileSaving();
  (document.activeElement as HTMLElement).blur();
  answer(problem(400, 'type.nameInvalid'));
  expect(await screen.findByRole('alert')).toHaveTextContent('Der Name des Typs ist ungültig');
  expect(second).toBeInTheDocument();
  expect(within(second).queryByRole('alert')).toBeNull();
  await waitFor(() => expect(calls.filter((c) => c.method === 'GET')).toHaveLength(2));
  await act(() => new Promise((resolve) => setTimeout(resolve)));
  expect(screen.getByRole('button', { name: 'Typ anlegen' })).not.toHaveFocus();
});

test('späte Antwort eines abgebrochenen Dialogs schließt den neuen Dialog nicht', async () => {
  const { calls, answer } = apiWithLateSave();
  await renderWithI18n(<TypeManager scope="global" />);
  const second = await cancelWhileSaving();
  const save = within(second).getByRole('button', { name: 'Speichern' });
  expect(save).toHaveAttribute('aria-disabled', 'true');
  await userEvent.click(save);
  expect(calls.filter((c) => c.method === 'PATCH')).toHaveLength(1);
  answer({ json: CHANGE });
  await waitFor(() => expect(save).toHaveAttribute('aria-disabled', 'false'));
  await waitFor(() => expect(calls.filter((c) => c.method === 'GET')).toHaveLength(2));
  expect(second).toBeInTheDocument();
  expect(within(second).getByLabelText('Name')).toHaveValue('Notiz');
});

test('gescheitertes Speichern: verlorener Fokus geht zurück in den Dialog, nicht auf „Typ anlegen“', async () => {
  const { calls, answer } = apiWithLateSave();
  await renderWithI18n(<TypeManager scope="global" />);
  const dialog = await openEdit('Änderung');
  const save = within(dialog).getByRole('button', { name: 'Speichern' });
  await userEvent.click(save);
  // Chromium nimmt einem gesperrten Knopf den Fokus, jsdom nicht.
  save.blur();
  expect(document.body).toHaveFocus();
  answer(problem(400, 'type.nameInvalid'));
  await within(dialog).findByRole('alert');
  await waitFor(() => expect(calls.filter((c) => c.method === 'GET')).toHaveLength(2));
  await waitFor(() => expect(dialog).toContainElement(document.activeElement as HTMLElement));
  expect(screen.getByRole('button', { name: 'Typ anlegen' })).not.toHaveFocus();
});

test('gescheitertes Speichern: verschwindet das Elternteil mit dem Fokus, bleibt er im Dialog', async () => {
  let gone = false;
  mockFetch((call) => {
    if (call.method === 'GET') return { json: gone ? [CHANGE] : [CHANGE, NOTE] };
    gone = true;
    return problem(400, 'type.parentInvalid');
  });
  await renderWithI18n(<TypeManager scope="global" />);
  const dialog = await openEdit('Änderung');
  const parent = box(dialog, 'Notiz (note)');
  await userEvent.click(parent);
  await userEvent.keyboard('{Enter}');
  await waitFor(() => expect(parent).not.toBeInTheDocument());
  expect(within(dialog).getByRole('button', { name: 'Speichern' })).toHaveFocus();
});

test('doppeltes Absenden per Knopf und Eingabetaste sendet eine Anfrage', async () => {
  const { calls, answer } = apiWithLateSave();
  await renderWithI18n(<TypeManager scope="global" />);
  const dialog = await openEdit('Änderung');
  const save = within(dialog).getByRole('button', { name: 'Speichern' });
  await userEvent.dblClick(save);
  expect(save).toHaveFocus();
  expect(save).toHaveAttribute('aria-disabled', 'true');
  await userEvent.keyboard('{Enter}');
  await userEvent.type(within(dialog).getByLabelText('Name'), '{Enter}');
  expect(calls.filter((c) => c.method === 'PATCH')).toHaveLength(1);
  answer({ json: CHANGE });
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(calls.filter((c) => c.method === 'PATCH')).toHaveLength(1);
});

test('Typ verschwindet beim Bearbeiten: Fehler auf der Seite, Fokus auf „Typ anlegen“', async () => {
  let gone = false;
  mockFetch((call) => {
    if (call.method === 'GET') return { json: gone ? [PHASE] : [CHANGE, PHASE] };
    gone = true;
    return problem(404, 'type.notFound');
  });
  await renderWithI18n(<TypeManager scope="global" />);
  const dialog = await openEdit('Änderung');
  await userEvent.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(screen.getByRole('alert')).toHaveTextContent('Der Typ wurde nicht gefunden.');
  await waitFor(() => expect(screen.getByRole('button', { name: 'Typ anlegen' })).toHaveFocus());
});

test('nach dem Löschen geht der Fokus auf „Typ anlegen“, beim ersten Laden nicht', async () => {
  let gone = false;
  mockFetch((call) => {
    if (call.method === 'GET') return { json: gone ? [PHASE] : [CHANGE, PHASE] };
    gone = true;
    return { status: 204 };
  });
  await renderWithI18n(<TypeManager scope="global" />);
  const remove = await screen.findByRole('button', { name: 'Löschen: Änderung' });
  const create = screen.getByRole('button', { name: 'Typ anlegen' });
  expect(create).not.toHaveFocus();
  await userEvent.click(remove);
  await userEvent.click(await screen.findByRole('button', { name: 'Endgültig löschen' }));
  await waitFor(() => expect(remove).not.toBeInTheDocument());
  await waitFor(() => expect(create).toHaveFocus());
});

test('ohne Eltern und ohne „darf oben stehen“ ein Hinweis, der das Speichern nicht sperrt', async () => {
  const hint =
    'Ohne erlaubte Eltern und ohne „Darf oben stehen“ lässt sich dieser Typ nirgends verwenden.';
  const { calls } = api([PHASE]);
  await renderWithI18n(<TypeManager scope="global" />);
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Typ anlegen' }));
  const dialog = await screen.findByRole('dialog');
  const root = box(dialog, 'Darf oben stehen (ohne Elternteil)');
  const parents = within(dialog).getByRole('group', { name: 'Erlaubte Eltern' });
  expect(within(dialog).getByText(hint)).toBeInTheDocument();
  expect(root).toHaveAccessibleDescription(hint);
  expect(parents).toHaveAccessibleDescription(hint);

  await user.click(root);
  expect(within(dialog).queryByText(hint)).toBeNull();
  // Ein Unterpunkt steht nie oben: Der Hinweis kommt zurück, bis ein Elternteil gewählt ist.
  await user.click(box(dialog, 'Unterpunkt'));
  expect(parents).toHaveAccessibleDescription(hint);
  await user.click(box(dialog, 'Phase (phase)'));
  expect(within(dialog).queryByText(hint)).toBeNull();
  await user.click(box(dialog, 'Phase (phase)'));

  await user.type(within(dialog).getByLabelText('Schlüssel'), 'note');
  await user.type(within(dialog).getByLabelText('Name'), 'Notiz');
  await user.click(within(dialog).getByRole('button', { name: 'Anlegen' }));
  expect(calls.find((c) => c.method === 'POST')?.body).toMatchObject({
    parentTypeIds: [],
    mayBeRoot: false,
  });
});
