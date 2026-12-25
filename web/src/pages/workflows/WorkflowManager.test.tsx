import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { COLOR, NOTE } from '../../test/fields';
import { mockFetch, problem, type MockCall, type MockReply } from '../../test/mockFetch';
import { renderWithI18n } from '../../test/renderWithI18n';
import { CHANGE, RISK } from '../../test/workItemTypes';
import {
  DEFAULT,
  DELIVERY,
  OWN,
  SIMPLE_MODEL,
  SIMPLE_TEMPLATE,
  workflowBinding,
} from '../../test/workflows';
import type { ModelTransition, Workflow, WorkflowBinding, WorkflowInput } from './workflowApi';
import { WorkflowManager } from './WorkflowManager';

const GLOBAL = '/api/v1/admin';
const PROJECT = '/api/v1/projects/PT';
const LEAD = { key: 'lead', name: 'Leitung' };
const DUE = { ...NOTE, id: 'f-due', key: 'due-date', name: 'Fällig', dataType: 'date' };

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

function api(
  data: { workflows?: Workflow[]; bindings?: WorkflowBinding[] } = {},
  extra: (call: MockCall) => MockReply | undefined = () => undefined,
) {
  const workflows = data.workflows ?? [DEFAULT, DELIVERY];
  return mockFetch((call) => {
    const custom = extra(call);
    if (custom !== undefined) return custom;
    const path = call.path.replace(GLOBAL, '').replace(PROJECT, '');
    if (call.method === 'POST')
      return { status: 201, json: { ...DELIVERY, ...(call.body as object), id: 'w-new' } };
    if (call.method === 'PUT' && path.startsWith('/workflows/')) {
      return { json: { ...DELIVERY, ...(call.body as object), id: path.split('/').at(-1) } };
    }
    if (call.method !== 'GET') return { status: 204 };
    switch (path) {
      case '/workflows':
        return { json: workflows };
      case '/workflow-bindings':
        return { json: data.bindings ?? [workflowBinding('t-change')] };
      case '/workflow-templates':
        return { json: [SIMPLE_TEMPLATE] };
      case '/workflow-statuses':
        return {
          json: [
            { definitionId: 'w-own', key: 'pruefung' },
            { definitionId: 'w-delivery', key: 'alt' },
            { definitionId: 'w-default', key: 'weg' },
          ],
        };
      case '/work-item-types':
        return { json: [CHANGE, RISK] };
      case '/fields':
        return { json: [NOTE, COLOR, DUE] };
      case '/roles':
        // Im Projekt nur die Rollen mit Rechten im Schema, deshalb dort nicht die richtige Quelle.
        return { json: call.path.startsWith(GLOBAL) ? [LEAD] : [] };
      case '/workflow-roles':
        return { json: [{ key: 'approver', name: 'Freigeber' }, LEAD] };
      case '/users':
        return {
          json: [
            { id: 'u1', displayName: 'Ada', status: 'ACTIVE' },
            { id: 'u2', displayName: 'Bob', status: 'LOCKED' },
          ],
        };
      default:
        return { json: workflows.find((w) => path === `/workflows/${w.id}`) };
    }
  });
}

const withCondition = (condition: string): Workflow => ({
  ...DELIVERY,
  model: {
    ...SIMPLE_MODEL,
    transitions: SIMPLE_MODEL.transitions.map((t) =>
      t.key === 'finish' ? { ...t, condition } : t,
    ),
  },
});

async function openEditor(name = 'Lieferung'): Promise<HTMLElement> {
  await userEvent.click(await screen.findByRole('button', { name: `Bearbeiten: ${name}` }));
  return screen.findByRole('dialog', { name: `Workflow bearbeiten: ${name}` });
}

const press = (scope: HTMLElement, name: string) =>
  userEvent.click(within(scope).getByRole('button', { name }));
const save = (dialog: HTMLElement) => press(dialog, 'Speichern');
const writes = (calls: MockCall[]) =>
  calls.filter((c) => c.method === 'PUT' || c.method === 'POST');
const sent = (calls: MockCall[]) => writes(calls).at(-1)?.body as WorkflowInput & { key?: string };
const conditionOf = (calls: MockCall[]) =>
  sent(calls).model.transitions.find((t: ModelTransition) => t.key === 'finish')?.condition;

test('Liste nennt Status und Verwendung; die Vorgabe ist nicht löschbar', async () => {
  api({ workflows: [DEFAULT, { ...DELIVERY, inUse: true }, { ...OWN, inUse: false }] });
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const row = await screen.findByRole('row', { name: /Lieferung/ });
  expect(row).toHaveTextContent('Offen, In Arbeit, Erledigt');
  expect(within(row).getByRole('button', { name: 'Löschen: Lieferung' })).toBeDisabled();
  expect(
    within(row).getByRole('button', { name: 'Löschen: Lieferung' }),
  ).toHaveAccessibleDescription(/deshalb nicht löschbar/);
  expect(screen.queryByRole('button', { name: 'Löschen: Einfach' })).toBeNull();
  expect(screen.getByRole('button', { name: 'Löschen: Eigener' })).toBeEnabled();
});

test('legt aus einer Vorlage an; der Schlüssel entsteht aus dem Namen und ist eindeutig', async () => {
  const { calls } = api({ workflows: [DEFAULT, { ...DELIVERY, key: 'pruefung' }] });
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  await userEvent.click(await screen.findByRole('button', { name: 'Workflow anlegen' }));
  const choose = await screen.findByRole('dialog', { name: 'Workflow anlegen' });
  await userEvent.type(within(choose).getByLabelText('Name'), 'Prüfung');
  await userEvent.selectOptions(within(choose).getByLabelText('Ausgangspunkt'), 'Einfach');
  await press(choose, 'Weiter');
  const editor = await screen.findByRole('dialog', { name: 'Neuer Workflow' });
  expect(writes(calls)).toEqual([]);
  await press(editor, 'Anlegen');
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(writes(calls)[0]).toMatchObject({
    path: `${GLOBAL}/workflows`,
    body: { key: 'pruefung-2', name: 'Prüfung', model: SIMPLE_MODEL },
  });
  expect(screen.getByText(/„Prüfung“ ist angelegt/)).toBeInTheDocument();
});

test('ein vergebener Workflow-Schlüssel, den die Liste nicht zeigt, wird umgangen', async () => {
  const { calls } = api({}, (call) =>
    call.method === 'POST' && (call.body as { key: string }).key === 'neu'
      ? problem(409, 'workflow.keyTaken')
      : undefined,
  );
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  await userEvent.click(await screen.findByRole('button', { name: 'Kopieren: Lieferung' }));
  const choose = await screen.findByRole('dialog', { name: 'Workflow anlegen' });
  await userEvent.type(within(choose).getByLabelText('Name'), 'Neu');
  await press(choose, 'Weiter');
  await press(await screen.findByRole('dialog', { name: 'Neuer Workflow' }), 'Anlegen');
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(writes(calls).map((c) => (c.body as { key: string }).key)).toEqual(['neu', 'neu-2']);
});

test('Status und Übergänge lassen sich mit der Tastatur ordnen, der Fokus bleibt', async () => {
  const { calls } = api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  const user = userEvent.setup();
  const up = within(dialog).getByRole('button', { name: 'Nach oben: Erledigt' });
  up.focus();
  await user.keyboard('{Enter}');
  expect(within(dialog).getByRole('button', { name: 'Nach oben: Erledigt' })).toHaveFocus();
  expect(within(dialog).getByText('Erledigt steht jetzt an Position 2 von 3.')).toBeVisible();
  within(dialog).getByRole('button', { name: 'Nach unten: Erledigen aus „In Arbeit“' }).focus();
  await user.keyboard('{Enter}');
  expect(
    within(dialog).getByText('Erledigen aus „In Arbeit“ steht jetzt an Position 2 von 2.'),
  ).toBeVisible();
  await save(dialog);
  await waitFor(() => expect(writes(calls)).toHaveLength(1));
  expect(sent(calls).model.statuses.map((s) => s.key)).toEqual(['open', 'done', 'in_progress']);
  expect(sent(calls).model.transitions.map((t) => t.key)).toEqual([
    'start_work',
    'stop_work',
    'finish',
  ]);
  expect(writes(calls)[0]?.headers['If-Match']).toBe('"5"');
});

test('Verstöße stehen vor dem Speichern am Eintrag, die übrigen in der Übersicht mit Fokus', async () => {
  const { calls } = api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  await press(dialog, 'Status hinzufügen');
  const name = within(dialog).getByLabelText('Status 4');
  expect(name).toHaveFocus();
  await userEvent.type(name, 'Prüfung');
  expect(name).toHaveAccessibleDescription(
    'Dieser Status ist vom Startstatus aus nicht erreichbar. Von diesem Status aus ist kein End-Status erreichbar.',
  );
  await press(dialog, 'Entfernen: Erledigt');
  await save(dialog);
  const summary = within(dialog).getByRole('region', { name: 'Das verhindert das Speichern' });
  expect(summary).toHaveFocus();
  expect(summary).toHaveTextContent('Mindestens ein Status muss ein End-Status sein.');
  await press(summary, 'Zum Status „Prüfung“');
  expect(name).toHaveFocus();
  expect(writes(calls)).toEqual([]);
});

test('ein leerer Name wird erst beim Speichern gemeldet', async () => {
  api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  const name = within(dialog).getByLabelText('Status 1');
  await userEvent.clear(name);
  expect(name).not.toBeInvalid();
  await save(dialog);
  expect(name).toBeInvalid();
  expect(name).toHaveAccessibleDescription('Der Name des Status braucht 1 bis 100 Zeichen.');
});

test('Verstöße des Servers stehen am Eintrag und verschwinden mit dessen Änderung', async () => {
  api({}, (call) =>
    call.method === 'PUT'
      ? {
          status: 400,
          json: {
            key: 'workflow.modelInvalid',
            violations: [
              { rule: 'status_unreachable', status: 'done', transition: null },
              { rule: 'no_end_status', status: null, transition: null },
              { rule: 'future_rule', status: null, transition: null },
            ],
            conditions: [{ transition: 'finish', problem: 'role_unknown' }],
          },
        }
      : undefined,
  );
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  await save(dialog);
  const summary = await within(dialog).findByRole('region', {
    name: 'Das verhindert das Speichern',
  });
  await waitFor(() => expect(summary).toHaveFocus());
  expect(summary).toHaveTextContent('Mindestens ein Status muss ein End-Status sein.');
  expect(summary).toHaveTextContent('future_rule');
  expect(within(dialog).getByLabelText('Status 3')).toHaveAccessibleDescription(
    /vom Startstatus aus nicht erreichbar/,
  );
  const condition = within(dialog).getByRole('combobox', {
    name: 'Bedingung: Erledigen aus „In Arbeit“',
  });
  expect(condition).toHaveAccessibleDescription('Die Rolle der Bedingung gibt es nicht.');
  // Eine Änderung an anderer Stelle lässt den Verstoß der Bedingung stehen, eine eigene nicht.
  await userEvent.type(within(dialog).getByLabelText('Status 1'), 'x');
  expect(condition).toHaveAccessibleDescription('Die Rolle der Bedingung gibt es nicht.');
  await userEvent.selectOptions(condition, 'Priorität');
  await userEvent.selectOptions(condition, 'keine Bedingung');
  expect(condition).not.toHaveAccessibleDescription();
  expect(within(dialog).queryByRole('region')).toBeNull();
});

test('End-Eigenschaft: bei gespeicherten Status fest, bei neuen wählbar', async () => {
  const { calls } = api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  const stored = within(dialog).getByRole('checkbox', { name: 'Ende: Erledigt' });
  expect(stored).toBeDisabled();
  expect(stored).toBeChecked();
  expect(stored).toHaveAccessibleDescription(/lässt sich nicht mehr ändern/);
  await press(dialog, 'Status hinzufügen');
  await userEvent.type(within(dialog).getByLabelText('Status 4'), 'Übrig');
  await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Ende: Übrig' }));
  expect(within(dialog).getByRole('combobox', { name: 'Kategorie: Übrig' })).toBeDisabled();
  await press(dialog, 'Übergang hinzufügen: Offen');
  await userEvent.type(within(dialog).getByLabelText('Übergang 2 aus „Offen“'), 'Verwerfen');
  await userEvent.selectOptions(
    within(dialog).getByRole('combobox', { name: 'Ziel: Verwerfen aus „Offen“' }),
    'Übrig',
  );
  await save(dialog);
  await waitFor(() => expect(writes(calls)).toHaveLength(1));
  expect(sent(calls).model.statuses.at(-1)).toEqual({
    key: 'uebrig',
    name: 'Übrig',
    category: 'done',
    isEnd: true,
  });
  expect(sent(calls).model.transitions.at(-1)).toEqual({
    key: 'verwerfen',
    name: 'Verwerfen',
    from: 'open',
    to: 'uebrig',
    condition: null,
  });
});

test('ein seit dem Öffnen früherer Schlüssel mit anderer End-Eigenschaft wird umgangen', async () => {
  const { calls } = api({}, (call) => {
    if (call.method !== 'PUT') return undefined;
    const { model } = call.body as WorkflowInput;
    return model.statuses.some((s) => s.key === 'frisch')
      ? problem(409, 'workflow.endStatusChanged')
      : undefined;
  });
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  await press(dialog, 'Status hinzufügen');
  await userEvent.type(within(dialog).getByLabelText('Status 4'), 'Frisch');
  await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Ende: Frisch' }));
  await press(dialog, 'Übergang hinzufügen: Offen');
  await userEvent.type(within(dialog).getByLabelText('Übergang 2 aus „Offen“'), 'Weg');
  await userEvent.selectOptions(
    within(dialog).getByRole('combobox', { name: 'Ziel: Weg aus „Offen“' }),
    'Frisch',
  );
  await save(dialog);
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(writes(calls)).toHaveLength(2);
  expect(sent(calls).model.statuses.at(-1)?.key).toBe('frisch_2');
  expect(sent(calls).model.transitions.at(-1)?.to).toBe('frisch_2');
});

test('global meidet ein neuer Status die Schlüssel früherer Status dieses Workflows', async () => {
  const { calls } = api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  for (const [position, name] of [
    [4, 'Alt'],
    [5, 'Weg'],
  ] as const) {
    await press(dialog, 'Status hinzufügen');
    await userEvent.type(within(dialog).getByLabelText(`Status ${position}`), name);
    await userEvent.click(within(dialog).getByRole('checkbox', { name: `Ende: ${name}` }));
    await press(dialog, 'Übergang hinzufügen: Offen');
    await userEvent.type(
      within(dialog).getByLabelText(`Übergang ${position - 2} aus „Offen“`),
      `Zu ${name}`,
    );
    await userEvent.selectOptions(
      within(dialog).getByRole('combobox', { name: `Ziel: Zu ${name} aus „Offen“` }),
      name,
    );
  }
  await save(dialog);
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(writes(calls)).toHaveLength(1);
  // „weg“ gehört einem anderen Workflow und ist hier frei.
  expect(
    sent(calls)
      .model.statuses.map((x) => x.key)
      .slice(3),
  ).toEqual(['alt_2', 'weg']);
  expect(sent(calls).model.transitions.at(-2)?.to).toBe('alt_2');
});

test('Hinweis: Name und Kategorie gelten sofort, ein anderer Aufbau nur für neue Tickets', async () => {
  api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  await userEvent.type(within(dialog).getByLabelText('Status 1'), 'er');
  expect(
    within(dialog).getByText(/sofort für alle Tickets.*Betroffen: Offener\./),
  ).toBeInTheDocument();
  expect(within(dialog).queryByText(/geänderte Aufbau gilt/)).toBeNull();
  await press(dialog, 'Nach unten: Offener');
  expect(within(dialog).getByText(/geänderte Aufbau gilt/)).toBeInTheDocument();
});

test('nach geändertem Aufbau nennt die Meldung die Zahl der Tickets auf altem Stand', async () => {
  let saved = false;
  api({ workflows: [DEFAULT, OWN] }, (call) => {
    if (call.method === 'PUT') saved = true;
    if (!call.path.endsWith('/workflow-bindings')) return undefined;
    const bound = { definitionId: 'w-own', source: 'project' as const };
    return {
      json: [
        workflowBinding('t-change', { ...bound, otherTickets: saved ? 4 : 0 }),
        workflowBinding('t-risk', { ...bound, otherTickets: saved ? 3 : 0 }),
      ],
    };
  });
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} mayChange />);
  const dialog = await openEditor('Eigener');
  await press(dialog, 'Nach oben: Erledigt');
  await save(dialog);
  expect(
    await screen.findByText(/laufende bleiben auf ihrer bisherigen Version/),
  ).toHaveTextContent('Offene Tickets auf einer älteren Version oder einem anderen Workflow: 7.');
});

test('im Projekt meidet ein neuer Status die Schlüssel früherer Status', async () => {
  const { calls } = api({
    workflows: [DEFAULT, OWN],
    bindings: [workflowBinding('t-change', { otherTickets: 0 })],
  });
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} mayChange />);
  const dialog = await openEditor('Eigener');
  await press(dialog, 'Status hinzufügen');
  await userEvent.type(within(dialog).getByLabelText('Status 4'), 'Prüfung');
  await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Ende: Prüfung' }));
  await press(dialog, 'Übergang hinzufügen: Offen');
  await userEvent.type(within(dialog).getByLabelText('Übergang 2 aus „Offen“'), 'Weg');
  await userEvent.selectOptions(
    within(dialog).getByRole('combobox', { name: 'Ziel: Weg aus „Offen“' }),
    'Prüfung',
  );
  await save(dialog);
  await waitFor(() => expect(writes(calls)).toHaveLength(1));
  expect(sent(calls).model.statuses.at(-1)?.key).toBe('pruefung_2');
  expect(calls.some((c) => c.path.startsWith(GLOBAL))).toBe(false);
});

test('erst Verstöße, dann 412: die Eingabe bleibt beide Male; Neu laden holt den fremden Stand', async () => {
  let puts = 0;
  const foreign = { ...DELIVERY, name: 'Fremd', revision: 6 };
  const { calls } = api({}, (call) => {
    if (puts > 0 && call.method === 'GET' && call.path.endsWith('/workflows')) {
      return { json: [DEFAULT, foreign] };
    }
    if (call.method === 'PUT') {
      puts += 1;
      return puts === 1
        ? {
            status: 400,
            json: {
              key: 'workflow.modelInvalid',
              violations: [],
              conditions: [{ transition: 'finish', problem: 'field_unknown' }],
            },
          }
        : problem(412, 'workflow.revisionConflict');
    }
    return puts > 0 && call.path.endsWith('/workflows/w-delivery') ? { json: foreign } : undefined;
  });
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  await userEvent.type(within(dialog).getByLabelText('Status 1'), 'er');
  await save(dialog);
  expect(await within(dialog).findByText(/Das Feld der Bedingung gibt es nicht/)).toBeVisible();
  expect(within(dialog).getByLabelText('Status 1')).toHaveValue('Offener');
  expect(within(dialog).queryByRole('button', { name: 'Neu laden' })).toBeNull();
  await save(dialog);
  expect(await within(dialog).findByRole('alert')).toHaveTextContent(/inzwischen geändert/);
  expect(within(dialog).getByLabelText('Status 1')).toHaveValue('Offener');
  // Die Liste kennt die neue Revision schon; übernommen wird sie erst mit „Neu laden“.
  expect(await screen.findByRole('rowheader', { name: /Fremd/ })).toBeInTheDocument();
  await save(dialog);
  await waitFor(() => expect(writes(calls)).toHaveLength(3));
  expect(writes(calls).map((c) => c.headers['If-Match'])).toEqual(['"5"', '"5"', '"5"']);
  await waitFor(() =>
    expect(within(dialog).getByRole('button', { name: 'Neu laden' })).toBeVisible(),
  );
  await press(dialog, 'Neu laden');
  const fresh = await screen.findByRole('dialog', { name: 'Workflow bearbeiten: Fremd' });
  expect(within(fresh).getByLabelText('Status 1')).toHaveValue('Offen');
});

test.each([
  ['Rolle des Handelnden', null, 'Leitung', "hasRole('lead')"],
  ['Priorität', 'mindestens', '3', 'field.priority >= 3'],
  ['Verantwortlicher', 'ist', 'Ada', "field.owner == 'u1'"],
  ['Typ', 'ist nicht', 'Änderung', "field.type != 'change'"],
  ['Beschreibung ausgefüllt', 'ist', 'ja', 'field.has_description == true'],
  ['Notiz', 'ist', 'frei', "field.cf_note == 'frei'"],
  ['Farbe', 'ist', 'Grün', "field.cf_color == 'o-green'"],
  ['Fällig', 'liegt spätestens', null, 'field.cf_due_date <= today()'],
  ['Fällig', 'ist leer', null, 'field.cf_due_date == null'],
  [
    'Tage von heute bis „Fällig“',
    'kleiner als',
    '-7',
    'daysBetween(today(), field.cf_due_date) < -7',
  ],
])(
  'Bedingung „%s“ „%s“ „%s“ zusammensetzen und wieder einlesen',
  async (field, op, value, text) => {
    let stored = DELIVERY;
    const { calls } = api({}, (call) => {
      if (call.method === 'PUT') {
        stored = { ...DELIVERY, model: (call.body as WorkflowInput).model, revision: 6 };
        return { json: stored };
      }
      return call.path.endsWith('/workflows/w-delivery') ? { json: stored } : undefined;
    });
    await renderWithI18n(<WorkflowManager scope="global" mayChange />);
    const dialog = await openEditor();
    const user = userEvent.setup();
    const box = (scope: HTMLElement, name: string) =>
      within(scope).getByRole('combobox', { name: `${name}: Erledigen aus „In Arbeit“` });
    await user.selectOptions(box(dialog, 'Bedingung'), field);
    if (op !== null) await user.selectOptions(box(dialog, 'Vergleich'), op);
    if (value !== null) {
      const input = within(dialog).getByLabelText('Wert: Erledigen aus „In Arbeit“');
      if (input.tagName === 'SELECT') await user.selectOptions(input, value);
      else await user.type(input, value);
    }
    await save(dialog);
    await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
    expect(conditionOf(calls)).toBe(text);

    const again = await openEditor();
    expect(box(again, 'Bedingung')).toHaveDisplayValue(field);
    if (op !== null) expect(box(again, 'Vergleich')).toHaveDisplayValue(op);
    if (value !== null) {
      expect(within(again).getByLabelText('Wert: Erledigen aus „In Arbeit“')).toHaveDisplayValue(
        value,
      );
    }
  },
);

test('eine nicht darstellbare Bedingung steht als Text da und bleibt unverändert', async () => {
  const text = "field.cf_gone == 'x'";
  const { calls } = api({ workflows: [DEFAULT, withCondition(text)] });
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  expect(within(dialog).getByText(text)).toBeInTheDocument();
  const condition = within(dialog).getByRole('combobox', {
    name: 'Bedingung: Erledigen aus „In Arbeit“',
  });
  expect(condition).toHaveDisplayValue('hier nicht bearbeitbar');
  await userEvent.selectOptions(condition, 'Priorität');
  await userEvent.selectOptions(condition, 'hier nicht bearbeitbar');
  await save(dialog);
  await waitFor(() => expect(writes(calls)).toHaveLength(1));
  expect(conditionOf(calls)).toBe(text);
});

test('verbotene Zeichen und fehlende Werte werden an der Eingabe abgewiesen', async () => {
  const { calls } = api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  const user = userEvent.setup();
  await user.selectOptions(
    within(dialog).getByRole('combobox', { name: 'Bedingung: Erledigen aus „In Arbeit“' }),
    'Notiz',
  );
  const value = within(dialog).getByLabelText('Wert: Erledigen aus „In Arbeit“');
  expect(value).not.toBeInvalid();
  await save(dialog);
  expect(value).toBeInvalid();
  expect(value).toHaveAccessibleDescription(/Bitte geben Sie einen Wert/);
  await user.type(value, 'Müller');
  expect(value).toBeInvalid();
  expect(value).toHaveAccessibleDescription(/Umlaute/);
  await save(dialog);
  expect(writes(calls)).toEqual([]);
});

test('im Projekt ist ein bestimmtes Konto nicht wählbar, ein gespeichertes bleibt', async () => {
  const guarded = withCondition("field.owner == 'u9'");
  const { calls } = api({
    workflows: [DEFAULT, { ...OWN, model: guarded.model }],
    bindings: [workflowBinding('t-change', { otherTickets: 0 })],
  });
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} mayChange />);
  const dialog = await openEditor('Eigener');
  const value = within(dialog).getByLabelText('Wert: Erledigen aus „In Arbeit“');
  expect(value).toHaveDisplayValue('ausgewähltes Konto');
  expect(value).toHaveAccessibleDescription(/wählt ein Administrator/);
  await save(dialog);
  await waitFor(() => expect(writes(calls)).toHaveLength(1));
  expect(conditionOf(calls)).toBe("field.owner == 'u9'");
});

test('Zuordnung je Typ nennt die geltende Vorgabe und lässt sich setzen und lösen', async () => {
  const { calls } = api({
    workflows: [DEFAULT, DELIVERY, OWN],
    bindings: [
      workflowBinding('t-change', { otherTickets: 2 }),
      workflowBinding('t-risk', { definitionId: 'w-own', source: 'project', otherTickets: 0 }),
    ],
  });
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} mayChange />);
  const table = await screen.findByRole('table', { name: 'Workflow je Typ' });
  const change = within(table).getByRole('row', { name: /Änderung/ });
  expect(change).toHaveTextContent('Einfach');
  expect(within(change).getByRole('cell', { name: 'Vorgabe' })).toBeInTheDocument();
  expect(within(change).getByRole('cell', { name: '2' })).toBeInTheDocument();
  expect(within(change).queryByRole('button', { name: 'Lösen: Änderung' })).toBeNull();

  await press(change, 'Zuordnen: Änderung');
  const dialog = screen.getByRole('dialog', { name: 'Workflow zuordnen: Änderung' });
  expect(within(dialog).getByLabelText('Workflow')).toHaveValue('w-default');
  await userEvent.selectOptions(within(dialog).getByLabelText('Workflow'), 'Lieferung (delivery)');
  await save(dialog);
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(writes(calls)[0]).toMatchObject({
    path: `${PROJECT}/workflow-bindings/t-change`,
    body: { definitionId: 'w-delivery' },
  });

  await press(table, 'Lösen: Risiko');
  await press(screen.getByRole('dialog', { name: 'Zuordnung lösen?' }), 'Lösen');
  await waitFor(() =>
    expect(calls.find((c) => c.method === 'DELETE')?.path).toBe(
      `${PROJECT}/workflow-bindings/t-risk`,
    ),
  );
});

test('ohne „Workflow ausrollen“ ist im Projekt alles nur lesbar', async () => {
  api({
    workflows: [DEFAULT, { ...OWN, inUse: null }],
    bindings: [workflowBinding('t-change', { otherTickets: 0 })],
  });
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} mayChange={false} />);
  expect(await screen.findByText(/„Workflow ausrollen“/)).toBeInTheDocument();
  expect(await screen.findByRole('table', { name: 'Workflow je Typ' })).toBeInTheDocument();
  expect(screen.queryByRole('button')).toBeNull();
});

test('das Recht hängt nicht an der Zahl der Tickets', async () => {
  api({ workflows: [DEFAULT, OWN], bindings: [] });
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} mayChange />);
  expect(await screen.findByRole('button', { name: 'Bearbeiten: Eigener' })).toBeInTheDocument();
  expect(screen.queryByText(/„Workflow ausrollen“/)).toBeNull();
});

test('globale Workflows sind im Projekt nur kopierbar', async () => {
  api({
    workflows: [DEFAULT, OWN],
    bindings: [workflowBinding('t-change', { otherTickets: 0 })],
  });
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} mayChange />);
  expect(await screen.findByRole('button', { name: 'Kopieren: Einfach' })).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Bearbeiten: Einfach' })).toBeNull();
});

test('wer das Projekt nicht ansehen darf, sieht nichts davon', async () => {
  const { calls } = mockFetch(() => problem(404, 'project.notFound'));
  const { container } = await renderWithI18n(
    <WorkflowManager scope={{ projectKey: 'PT' }} mayChange />,
  );
  await waitFor(() => expect(calls.length).toBeGreaterThanOrEqual(2));
  await waitFor(() => expect(container).toBeEmptyDOMElement());
});

test('„Doch behalten“ per Tastatur: Fokus im Namensfeld, angesagt, Escape wirkt weiter', async () => {
  api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  const user = userEvent.setup();
  within(dialog).getByRole('button', { name: 'Entfernen: In Arbeit' }).focus();
  await user.keyboard('{Enter}');
  expect(within(dialog).getByRole('button', { name: 'Doch behalten: In Arbeit' })).toHaveFocus();
  await user.keyboard('{Enter}');
  expect(within(dialog).getByLabelText('Status 2')).toHaveFocus();
  expect(within(dialog).getByText('Status „In Arbeit“ bleibt erhalten.')).toBeInTheDocument();
  // Wieder der alte Stand: Escape schließt ohne Rückfrage.
  await user.keyboard('{Escape}');
  expect(screen.queryByRole('dialog')).toBeNull();
});

test('im Projekt sind alle Rollen wählbar, eine gelöschte steht als solche da', async () => {
  const { calls } = api({
    workflows: [DEFAULT, { ...OWN, model: withCondition("hasRole('gone')").model }],
  });
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} mayChange />);
  const dialog = await openEditor('Eigener');
  const value = within(dialog).getByLabelText('Wert: Erledigen aus „In Arbeit“');
  expect(value).toHaveDisplayValue('gone (diese Rolle gibt es nicht mehr)');
  await userEvent.selectOptions(value, 'Freigeber');
  await save(dialog);
  await waitFor(() => expect(writes(calls)).toHaveLength(1));
  expect(conditionOf(calls)).toBe("hasRole('approver')");
});

test('ein vergebener Workflow-Schlüssel ändert die Schlüssel neuer Status nicht', async () => {
  const { calls } = api({}, (call) =>
    call.method === 'POST' && (call.body as { key: string }).key === 'neu'
      ? problem(409, 'workflow.keyTaken')
      : undefined,
  );
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const editor = await openNew('Neu');
  await press(editor, 'Status hinzufügen');
  await userEvent.type(within(editor).getByLabelText('Status 4'), 'Weg');
  await userEvent.click(within(editor).getByRole('checkbox', { name: 'Ende: Weg' }));
  await press(editor, 'Übergang hinzufügen: Offen');
  await userEvent.type(within(editor).getByLabelText('Übergang 2 aus „Offen“'), 'Hin');
  await userEvent.selectOptions(
    within(editor).getByRole('combobox', { name: 'Ziel: Hin aus „Offen“' }),
    'Weg',
  );
  await press(editor, 'Anlegen');
  await waitFor(() => expect(writes(calls)).toHaveLength(2));
  expect(sent(calls).key).toBe('neu-2');
  expect(sent(calls).model.statuses.at(-1)?.key).toBe('weg');
});

async function openNew(name: string): Promise<HTMLElement> {
  await userEvent.click(await screen.findByRole('button', { name: 'Workflow anlegen' }));
  const choose = await screen.findByRole('dialog', { name: 'Workflow anlegen' });
  await userEvent.type(within(choose).getByLabelText('Name'), name);
  await press(choose, 'Weiter');
  return screen.findByRole('dialog', { name: 'Neuer Workflow' });
}

/** Der Server legt an, die Antwort geht verloren; die Liste scheitert, solange `offline` gilt. */
function lostAnswer(created: boolean) {
  const state = { offline: true, lost: false };
  const result = api({}, (call) => {
    if (call.method === 'POST' && !state.lost) {
      state.lost = true;
      return { status: 502 };
    }
    if (call.method !== 'GET' || !call.path.endsWith('/workflows') || !state.lost) return undefined;
    if (state.offline) return { status: 502 };
    const extra = { ...DELIVERY, id: 'w-new', key: 'neu', name: 'Neu' };
    return { json: created ? [DEFAULT, DELIVERY, extra] : [DEFAULT, DELIVERY] };
  });
  return { ...result, state };
}

test('verlorene Antwort beim Anlegen: kein zweiter Workflow, sondern ein Hinweis', async () => {
  const { calls, state } = lostAnswer(true);
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const editor = await openNew('Neu');
  await press(editor, 'Anlegen');
  expect(await within(editor).findByText(/unerwarteter Fehler/)).toBeInTheDocument();
  expect(within(editor).getByLabelText('Name')).toHaveValue('Neu');
  state.offline = false;
  await press(editor, 'Anlegen');
  expect(await within(editor).findByText(/„Neu“ gibt es inzwischen/)).toHaveAttribute(
    'role',
    'alert',
  );
  await press(editor, 'Anlegen');
  expect(writes(calls)).toHaveLength(1);
  // Unter anderem Namen geht es weiter.
  await userEvent.type(within(editor).getByLabelText('Name'), ' 2');
  await press(editor, 'Anlegen');
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(sent(calls)).toMatchObject({ key: 'neu-2', name: 'Neu 2' });
});

test('Anlegen gescheitert und nichts entstanden: der zweite Versuch legt an', async () => {
  const { calls, state } = lostAnswer(false);
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const editor = await openNew('Neu');
  await press(editor, 'Anlegen');
  expect(await within(editor).findByText(/unerwarteter Fehler/)).toBeInTheDocument();
  // Solange die Liste nicht lesbar ist, bleibt offen, ob es den Workflow schon gibt.
  await press(editor, 'Anlegen');
  expect(writes(calls)).toHaveLength(1);
  state.offline = false;
  await waitFor(() =>
    expect(within(editor).getByRole('button', { name: 'Anlegen' })).not.toHaveAttribute(
      'aria-disabled',
      'true',
    ),
  );
  await press(editor, 'Anlegen');
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(writes(calls).map((c) => (c.body as { key: string }).key)).toEqual(['neu', 'neu']);
});

test('zweimal Speichern sendet einmal', async () => {
  let answer = (): void => undefined;
  const { calls } = mockSlowPut((resolve) => (answer = resolve));
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  await save(dialog);
  await save(dialog);
  within(dialog).getByLabelText('Name').focus();
  await userEvent.keyboard('{Enter}');
  answer();
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(writes(calls)).toHaveLength(1);
});

function mockSlowPut(onPut: (resolve: () => void) => void) {
  return mockFetch((call) => {
    const path = call.path.replace(GLOBAL, '');
    if (call.method === 'PUT') {
      return new Promise<MockReply>((resolve) => onPut(() => resolve({ json: DELIVERY })));
    }
    if (path === '/workflows') return { json: [DELIVERY] };
    return { json: path === '/workflows/w-delivery' ? DELIVERY : [] };
  });
}

test('auch „Tage bis … ist nicht“ sagt, dass ein leeres Feld zutrifft', async () => {
  api({
    workflows: [
      DEFAULT,
      withCondition('daysBetween(today(), field.cf_due_date) != 3'),
      { ...withCondition("field.type != 'change'"), id: 'w-typ', name: 'Mit Typ' },
    ],
  });
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const operator = (dialog: HTMLElement) =>
    within(dialog).getByRole('combobox', { name: 'Vergleich: Erledigen aus „In Arbeit“' });
  const dialog = await openEditor();
  expect(operator(dialog)).toHaveAccessibleDescription(/wenn das Feld leer ist/);
  await press(dialog, 'Abbrechen');
  // Ein Ticket hat immer einen Typ.
  expect(operator(await openEditor('Mit Typ'))).not.toHaveAccessibleDescription();
});

test('nach dem Lösen geht der Fokus auf „Zuordnen“ derselben Zeile', async () => {
  let bound = true;
  api({}, (call) => {
    if (call.method === 'DELETE') bound = false;
    return call.method === 'GET' && call.path.endsWith('/workflow-bindings')
      ? {
          json: [
            workflowBinding('t-change'),
            workflowBinding('t-risk', { source: bound ? 'global' : 'default' }),
          ],
        }
      : undefined;
  });
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  await userEvent.click(await screen.findByRole('button', { name: 'Lösen: Risiko' }));
  await press(screen.getByRole('dialog', { name: 'Zuordnung lösen?' }), 'Lösen');
  await waitFor(() => expect(screen.queryByRole('button', { name: 'Lösen: Risiko' })).toBeNull());
  expect(screen.getByRole('button', { name: 'Zuordnen: Risiko' })).toHaveFocus();
});

test('die Übersicht springt bei einer Bedingung zur Bedingung', async () => {
  api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  const condition = within(dialog).getByRole('combobox', {
    name: 'Bedingung: Erledigen aus „In Arbeit“',
  });
  await userEvent.selectOptions(condition, 'Notiz');
  await userEvent.clear(within(dialog).getByLabelText('Übergang 1 aus „In Arbeit“'));
  await save(dialog);
  const summary = within(dialog).getByRole('region', { name: 'Das verhindert das Speichern' });
  await press(summary, 'Zur Bedingung des Übergangs „ohne Namen“ aus „In Arbeit“');
  expect(within(dialog).getByRole('combobox', { name: /^Bedingung: ohne Namen/ })).toHaveFocus();
  await press(summary, 'Zum Übergang „ohne Namen“ aus „In Arbeit“');
  expect(within(dialog).getByLabelText('Übergang 1 aus „In Arbeit“')).toHaveFocus();
});

test('gleichnamige Übergänge aus verschiedenen Status sind unterscheidbar', async () => {
  const model = {
    ...SIMPLE_MODEL,
    transitions: [
      ...SIMPLE_MODEL.transitions,
      { key: 'a', name: 'Ablehnen', from: 'open', to: 'done', condition: null },
      { key: 'b', name: 'Ablehnen', from: 'in_progress', to: 'done', condition: null },
    ],
  };
  api({ workflows: [DEFAULT, { ...DELIVERY, model }] });
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  for (const status of ['Offen', 'In Arbeit']) {
    const name = (action: string) => `${action}: Ablehnen aus „${status}“`;
    expect(within(dialog).getByRole('button', { name: name('Entfernen') })).toBeInTheDocument();
    expect(within(dialog).getByRole('button', { name: name('Nach oben') })).toBeInTheDocument();
    expect(within(dialog).getByRole('combobox', { name: name('Ziel') })).toBeInTheDocument();
  }
  await press(dialog, 'Entfernen: Ablehnen aus „Offen“');
  expect(within(dialog).getByText('Übergang Ablehnen aus „Offen“ entfernt.')).toBeInTheDocument();
});

test('reine Umbenennung: neue Version, Tickets zählen als auf einer älteren', async () => {
  let saved = false;
  api({ workflows: [DEFAULT, OWN] }, (call) => {
    if (call.method === 'PUT') saved = true;
    return call.method === 'GET' && call.path.endsWith('/workflow-bindings')
      ? {
          json: [
            workflowBinding('t-change', {
              definitionId: 'w-own',
              source: 'project',
              otherTickets: saved ? 5 : 0,
            }),
          ],
        }
      : undefined;
  });
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} mayChange />);
  const dialog = await openEditor('Eigener');
  await userEvent.type(within(dialog).getByLabelText('Status 1'), 'er');
  expect(within(dialog).getByText(/entsteht eine neue Version/)).toBeInTheDocument();
  await save(dialog);
  const notice = await screen.findByText(/ist eine neue Version entstanden/);
  expect(notice).toHaveTextContent(/älteren Version oder einem anderen Workflow: 5\./);
  expect(notice).not.toHaveTextContent(/neuen Aufbau/);
});

test('nur der Name des Workflows geändert: keine Rede von einer Version', async () => {
  api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  await userEvent.type(within(dialog).getByLabelText('Name'), ' 2');
  await save(dialog);
  expect(await screen.findByText('Der Workflow „Lieferung 2“ ist gespeichert.')).toBeVisible();
});

const question = () => screen.queryByRole('alertdialog', { name: 'Änderungen verwerfen?' });

test('Escape und Abbrechen fragen bei Änderungen nach, der Fokus kehrt zurück', async () => {
  const { calls } = api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  const user = userEvent.setup();
  const name = within(dialog).getByLabelText('Status 1');
  await user.type(name, 'er');
  await user.keyboard('{Escape}');
  expect(dialog).toContainElement(question());
  const stay = within(question()!).getByRole('button', { name: 'Weiter bearbeiten' });
  const discard = within(question()!).getByRole('button', { name: 'Verwerfen' });
  expect(stay).toHaveFocus();
  await user.tab();
  expect(discard).toHaveFocus();
  await user.tab();
  expect(stay).toHaveFocus();
  await user.tab({ shift: true });
  expect(discard).toHaveFocus();
  // Escape beantwortet nur die Frage.
  await user.keyboard('{Escape}');
  expect(question()).toBeNull();
  expect(name).toHaveFocus();
  expect(name).toHaveValue('Offener');

  await press(dialog, 'Abbrechen');
  await user.keyboard('{Enter}');
  expect(question()).toBeNull();
  expect(within(dialog).getByRole('button', { name: 'Abbrechen' })).toHaveFocus();
  await press(dialog, 'Abbrechen');
  await press(question()!, 'Verwerfen');
  expect(screen.queryByRole('dialog')).toBeNull();
  expect(screen.getByRole('button', { name: 'Bearbeiten: Lieferung' })).toHaveFocus();
  expect(writes(calls)).toEqual([]);
});

test('ein Klick außerhalb verwirft Änderungen nicht, sondern fragt', async () => {
  const { calls } = api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  const other = screen.getByRole('button', { name: 'Kopieren: Einfach' });
  const name = within(dialog).getByLabelText('Status 1');
  await userEvent.type(name, 'er');
  const before = calls.length;
  await userEvent.click(other);
  expect(question()).toBeInTheDocument();
  expect(calls).toHaveLength(before);
  await userEvent.click(document.body);
  await userEvent.keyboard('{Escape}');
  expect(question()).toBeNull();
  expect(name).toHaveFocus();
  expect(name).toHaveValue('Offener');
});

test('ohne Änderung keine Frage, auch wenn eine Änderung zurückgenommen ist', async () => {
  api();
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  await userEvent.type(within(dialog).getByLabelText('Status 1'), 'x{Backspace}');
  await press(dialog, 'Status hinzufügen');
  await press(dialog, 'Entfernen: ohne Namen');
  await userEvent.click(document.body);
  expect(question()).toBeNull();
  await press(dialog, 'Abbrechen');
  expect(screen.queryByRole('dialog')).toBeNull();
});

test('während des Speicherns bleibt der Editor offen, statt Verwerfen anzubieten', async () => {
  let answer = (): void => undefined;
  mockSlowPut((resolve) => (answer = resolve));
  await renderWithI18n(<WorkflowManager scope="global" mayChange />);
  const dialog = await openEditor();
  await userEvent.type(within(dialog).getByLabelText('Status 1'), 'er');
  await save(dialog);
  const cancel = within(dialog).getByRole('button', { name: 'Abbrechen' });
  expect(cancel).toHaveAttribute('aria-disabled', 'true');
  expect(within(dialog).getByText(/Anfrage ist schon gesendet/)).toBeInTheDocument();
  await userEvent.keyboard('{Escape}');
  await userEvent.click(cancel);
  await userEvent.click(document.body);
  expect(question()).toBeNull();
  expect(dialog).toBeInTheDocument();
  answer();
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(question()).toBeNull();
});
