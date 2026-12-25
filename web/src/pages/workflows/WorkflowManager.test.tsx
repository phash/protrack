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
        return { json: [{ definitionId: 'w-own', key: 'pruefung' }] };
      case '/work-item-types':
        return { json: [CHANGE, RISK] };
      case '/fields':
        return { json: [NOTE, COLOR, DUE] };
      case '/roles':
        return { json: [{ id: 'r1', key: 'lead', name: 'Leitung' }] };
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
  await renderWithI18n(<WorkflowManager scope="global" />);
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
  await renderWithI18n(<WorkflowManager scope="global" />);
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
  await renderWithI18n(<WorkflowManager scope="global" />);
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
  await renderWithI18n(<WorkflowManager scope="global" />);
  const dialog = await openEditor();
  const user = userEvent.setup();
  const up = within(dialog).getByRole('button', { name: 'Nach oben: Erledigt' });
  up.focus();
  await user.keyboard('{Enter}');
  expect(within(dialog).getByRole('button', { name: 'Nach oben: Erledigt' })).toHaveFocus();
  expect(within(dialog).getByText('Erledigt steht jetzt an Position 2 von 3.')).toBeVisible();
  within(dialog).getByRole('button', { name: 'Nach unten: Erledigen' }).focus();
  await user.keyboard('{Enter}');
  expect(within(dialog).getByText('Erledigen steht jetzt an Position 2 von 2.')).toBeVisible();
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
  await renderWithI18n(<WorkflowManager scope="global" />);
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
  await renderWithI18n(<WorkflowManager scope="global" />);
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
  await renderWithI18n(<WorkflowManager scope="global" />);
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
  const condition = within(dialog).getByRole('combobox', { name: 'Bedingung: Erledigen' });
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
  await renderWithI18n(<WorkflowManager scope="global" />);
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
    within(dialog).getByRole('combobox', { name: 'Ziel: Verwerfen' }),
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

test('ein früherer Schlüssel mit anderer End-Eigenschaft wird umgangen', async () => {
  const { calls } = api({}, (call) => {
    if (call.method !== 'PUT') return undefined;
    const { model } = call.body as WorkflowInput;
    return model.statuses.some((s) => s.key === 'alt')
      ? problem(409, 'workflow.endStatusChanged')
      : undefined;
  });
  await renderWithI18n(<WorkflowManager scope="global" />);
  const dialog = await openEditor();
  await press(dialog, 'Status hinzufügen');
  await userEvent.type(within(dialog).getByLabelText('Status 4'), 'Alt');
  await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Ende: Alt' }));
  await press(dialog, 'Übergang hinzufügen: Offen');
  await userEvent.type(within(dialog).getByLabelText('Übergang 2 aus „Offen“'), 'Weg');
  await userEvent.selectOptions(within(dialog).getByRole('combobox', { name: 'Ziel: Weg' }), 'Alt');
  await save(dialog);
  await waitFor(() => expect(screen.queryByRole('dialog')).toBeNull());
  expect(sent(calls).model.statuses.at(-1)?.key).toBe('alt_2');
  expect(sent(calls).model.transitions.at(-1)?.to).toBe('alt_2');
});

test('Hinweis: Name und Kategorie gelten sofort, ein anderer Aufbau nur für neue Tickets', async () => {
  api();
  await renderWithI18n(<WorkflowManager scope="global" />);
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
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} />);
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
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} />);
  const dialog = await openEditor('Eigener');
  await press(dialog, 'Status hinzufügen');
  await userEvent.type(within(dialog).getByLabelText('Status 4'), 'Prüfung');
  await userEvent.click(within(dialog).getByRole('checkbox', { name: 'Ende: Prüfung' }));
  await press(dialog, 'Übergang hinzufügen: Offen');
  await userEvent.type(within(dialog).getByLabelText('Übergang 2 aus „Offen“'), 'Weg');
  await userEvent.selectOptions(
    within(dialog).getByRole('combobox', { name: 'Ziel: Weg' }),
    'Prüfung',
  );
  await save(dialog);
  await waitFor(() => expect(writes(calls)).toHaveLength(1));
  expect(sent(calls).model.statuses.at(-1)?.key).toBe('pruefung_2');
  expect(calls.some((c) => c.path.startsWith(GLOBAL))).toBe(false);
});

test('erst Verstöße, dann 412: die Eingabe bleibt beide Male; Neu laden holt den fremden Stand', async () => {
  let puts = 0;
  api({}, (call) => {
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
    return puts > 0 && call.path.endsWith('/workflows/w-delivery')
      ? { json: { ...DELIVERY, name: 'Fremd', revision: 6 } }
      : undefined;
  });
  await renderWithI18n(<WorkflowManager scope="global" />);
  const dialog = await openEditor();
  await userEvent.type(within(dialog).getByLabelText('Status 1'), 'er');
  await save(dialog);
  expect(await within(dialog).findByText(/Das Feld der Bedingung gibt es nicht/)).toBeVisible();
  expect(within(dialog).getByLabelText('Status 1')).toHaveValue('Offener');
  expect(within(dialog).queryByRole('button', { name: 'Neu laden' })).toBeNull();
  await save(dialog);
  expect(await within(dialog).findByRole('alert')).toHaveTextContent(/inzwischen geändert/);
  expect(within(dialog).getByLabelText('Status 1')).toHaveValue('Offener');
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
    await renderWithI18n(<WorkflowManager scope="global" />);
    const dialog = await openEditor();
    const user = userEvent.setup();
    const box = (scope: HTMLElement, name: string) =>
      within(scope).getByRole('combobox', { name: `${name}: Erledigen` });
    await user.selectOptions(box(dialog, 'Bedingung'), field);
    if (op !== null) await user.selectOptions(box(dialog, 'Vergleich'), op);
    if (value !== null) {
      const input = within(dialog).getByLabelText('Wert: Erledigen');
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
      expect(within(again).getByLabelText('Wert: Erledigen')).toHaveDisplayValue(value);
    }
  },
);

test('eine nicht darstellbare Bedingung steht als Text da und bleibt unverändert', async () => {
  const text = "field.cf_gone == 'x'";
  const { calls } = api({ workflows: [DEFAULT, withCondition(text)] });
  await renderWithI18n(<WorkflowManager scope="global" />);
  const dialog = await openEditor();
  expect(within(dialog).getByText(text)).toBeInTheDocument();
  const condition = within(dialog).getByRole('combobox', { name: 'Bedingung: Erledigen' });
  expect(condition).toHaveDisplayValue('hier nicht bearbeitbar');
  await userEvent.selectOptions(condition, 'Priorität');
  await userEvent.selectOptions(condition, 'hier nicht bearbeitbar');
  await save(dialog);
  await waitFor(() => expect(writes(calls)).toHaveLength(1));
  expect(conditionOf(calls)).toBe(text);
});

test('verbotene Zeichen und fehlende Werte werden an der Eingabe abgewiesen', async () => {
  const { calls } = api();
  await renderWithI18n(<WorkflowManager scope="global" />);
  const dialog = await openEditor();
  const user = userEvent.setup();
  await user.selectOptions(
    within(dialog).getByRole('combobox', { name: 'Bedingung: Erledigen' }),
    'Notiz',
  );
  const value = within(dialog).getByLabelText('Wert: Erledigen');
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
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} />);
  const dialog = await openEditor('Eigener');
  const value = within(dialog).getByLabelText('Wert: Erledigen');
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
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} />);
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
  api({ workflows: [DEFAULT, { ...OWN, inUse: null }] });
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} />);
  expect(await screen.findByText(/„Workflow ausrollen“/)).toBeInTheDocument();
  expect(await screen.findByRole('table', { name: 'Workflow je Typ' })).toBeInTheDocument();
  expect(screen.queryByRole('button')).toBeNull();
});

test('globale Workflows sind im Projekt nur kopierbar', async () => {
  api({
    workflows: [DEFAULT, OWN],
    bindings: [workflowBinding('t-change', { otherTickets: 0 })],
  });
  await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} />);
  expect(await screen.findByRole('button', { name: 'Kopieren: Einfach' })).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Bearbeiten: Einfach' })).toBeNull();
});

test('wer das Projekt nicht ansehen darf, sieht nichts davon', async () => {
  const { calls } = mockFetch(() => problem(404, 'project.notFound'));
  const { container } = await renderWithI18n(<WorkflowManager scope={{ projectKey: 'PT' }} />);
  await waitFor(() => expect(calls.length).toBeGreaterThanOrEqual(2));
  await waitFor(() => expect(container).toBeEmptyDOMElement());
});
