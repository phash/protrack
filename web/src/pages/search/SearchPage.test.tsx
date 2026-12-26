import { act, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { StrictMode } from 'react';
import { I18nextProvider } from 'react-i18next';
import { MemoryRouter, Route, Routes, useLocation, useNavigate } from 'react-router';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { initI18n } from '../../i18n';
import { mockFetch, problem, type MockCall, type MockReply } from '../../test/mockFetch';
import { FIELDS, ticket } from '../../test/query';
import { SearchPage } from './SearchPage';

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

const PEOPLE = [
  { id: 'u-1', displayName: 'Mia' },
  { id: 'u-2', displayName: 'Noah' },
];
const page = (rows: unknown[], more: object = {}) => ({
  json: { rows, next: null, count: { value: rows.length, more: false }, ...more },
});
const isQuery = (call: MockCall) => call.path.endsWith('/query');

function api(
  extra: (call: MockCall) => MockReply | Promise<MockReply> | undefined = () => undefined,
) {
  const mock = mockFetch((call) => {
    const custom = extra(call);
    if (custom !== undefined) return custom;
    if (call.path.endsWith('/query-fields')) return { json: FIELDS };
    if (call.path.includes('/query-people')) return { json: PEOPLE };
    return page([ticket(1)]);
  });
  return { ...mock, queries: () => mock.calls.filter(isQuery) };
}

const failure = (status: number, key: string, more: object = {}): MockReply => ({
  status,
  json: { status, key, ...more },
});

function Probe() {
  const { pathname, hash } = useLocation();
  const navigate = useNavigate();
  return (
    <>
      <span data-testid="address">{pathname + hash}</span>
      <button onClick={() => void navigate(-1)}>Browser zurück</button>
    </>
  );
}

const hashOf = (filter: unknown): string => `#q=${encodeURIComponent(JSON.stringify(filter))}`;
const filterInAddress = (): unknown => {
  const hash = screen.getByTestId('address').textContent.split('#q=')[1];
  return hash === undefined ? null : JSON.parse(decodeURIComponent(hash));
};

async function open(entry = '/suche') {
  const i18n = await initI18n('de');
  render(
    <StrictMode>
      <I18nextProvider i18n={i18n}>
        <MemoryRouter initialEntries={[entry]}>
          <Routes>
            <Route path="/suche" element={<SearchPage />} />
            <Route path="/projekte/:key/suche" element={<SearchPage />} />
          </Routes>
          <Probe />
        </MemoryRouter>
      </I18nextProvider>
    </StrictMode>,
  );
}
const openWith = (where: unknown, path = '/suche') => open(path + hashOf({ where }));

const condition = (name: string) => screen.findByRole('group', { name });
const submit = () => userEvent.click(screen.getByRole('button', { name: 'Suchen' }));
const result = (text: string | RegExp) =>
  waitFor(() => expect(screen.getByTestId('result-status')).toHaveTextContent(text));

test('lädt Felder und alle sichtbaren Tickets, ohne Verweis auf eine Ticketseite', async () => {
  const { queries } = api((call) =>
    isQuery(call)
      ? page([
          ticket(2, {
            title: 'Papier',
            parent: { id: 'w-1', number: 1 },
            priority: 2,
            owner: { id: 'u-1', displayName: 'Mia' },
          }),
        ])
      : undefined,
  );
  await open();
  const row = await screen.findByRole('row', { name: /Papier/ });
  expect(within(row).getByRole('rowheader')).toHaveTextContent('PT-2');
  expect(
    within(row)
      .getAllByRole('cell')
      .map((c) => c.textContent),
  ).toEqual(['Papier', 'Story', 'Offen', '2', 'Mia', 'PT-1']);
  expect(within(row).queryByRole('link')).toBeNull();
  await result('1 Treffer');
  expect(queries().at(-1)?.body).toEqual({ count: true });
});

test('im Projekt: Pfade des Projekts, 404 zeigt den Fehler', async () => {
  const { calls } = api((call) =>
    call.path.endsWith('/query-fields') ? problem(404, 'project.notFound') : undefined,
  );
  await open('/projekte/PT/suche');
  expect(await screen.findByRole('alert')).toHaveTextContent('Das Projekt wurde nicht gefunden.');
  expect(calls.every((c) => c.path.startsWith('/api/v1/projects/PT/work-items/'))).toBe(true);
});

test('Felder nicht geladen: Meldung und neuer Versuch', async () => {
  let down = true;
  api((call) =>
    call.path.endsWith('/query-fields') && down ? failure(429, 'query.tooMany') : undefined,
  );
  await open();
  expect(await screen.findByRole('alert')).toHaveTextContent('Gerade laufen zu viele Suchen');
  down = false;
  await userEvent.click(screen.getByRole('button', { name: 'Erneut versuchen' }));
  await result('1 Treffer');
});

test('Suchfeld mit der Tastatur: Enter sucht, der Filter steht in der Adresse, Zurück stellt ihn wieder her', async () => {
  const { queries } = api();
  await open();
  const input = await screen.findByRole('searchbox', { name: 'Suchtext' });
  expect(input).toHaveAccessibleDescription(/Anführungszeichen.*schließt.*Adresse/);
  await userEvent.type(input, '"kein Papier" -toner{Enter}');
  const where = { field: 'text', op: 'matches', value: '"kein Papier" -toner' };
  await waitFor(() => expect(queries().at(-1)?.body).toEqual({ where, count: true }));
  expect(filterInAddress()).toEqual({ where });
  expect(input).toHaveFocus();
  await userEvent.click(screen.getByText('Browser zurück'));
  await waitFor(() => expect(screen.getByRole('searchbox')).toHaveValue(''));
  await waitFor(() => expect(queries().at(-1)?.body).toEqual({ count: true }));
});

test('Baukasten: Zeile anlegen, gleichnamige Status sind eine Wahl, gesendet werden alle IDs', async () => {
  const { queries } = api();
  await open();
  await userEvent.click(await screen.findByRole('button', { name: 'Bedingung hinzufügen' }));
  const row = await condition('Bedingung 1');
  const field = within(row).getByLabelText('Feld');
  expect(field).toHaveFocus();
  await userEvent.selectOptions(field, 'Status');
  const operator = within(row).getByLabelText('Vergleich');
  expect(
    within(operator)
      .getAllByRole('option')
      .map((o) => o.textContent),
  ).toEqual(['ist', 'ist nicht (oder leer)']);
  await userEvent.selectOptions(operator, 'ist nicht (oder leer)');
  expect(within(row).getAllByRole('checkbox')).toHaveLength(2);
  await userEvent.click(within(row).getByRole('checkbox', { name: 'Offen' }));
  await submit();
  const where = { and: [{ field: 'status', op: 'notIn', value: ['s-open-1', 's-open-2'] }] };
  await waitFor(() => expect(queries().at(-1)?.body).toEqual({ where, count: true }));
  expect(filterInAddress()).toEqual({ where });
  expect(within(row).getByRole('checkbox', { name: 'Offen' })).toBeChecked();
});

test('unfertige Zeile: keine Anfrage, die Zeile nennt den Grund und bekommt den Fokus', async () => {
  const { queries } = api();
  await open();
  await result('1 Treffer');
  await userEvent.click(screen.getByRole('button', { name: 'Bedingung hinzufügen' }));
  const row = await condition('Bedingung 1');
  expect(row).not.toHaveTextContent('Bitte wählen Sie ein Feld.');
  const before = queries().length;
  await submit();
  expect(row).toHaveTextContent('Bitte wählen Sie ein Feld.');
  expect(within(row).getByLabelText('Feld')).toHaveFocus();
  expect(within(row).getByLabelText('Feld')).toHaveAccessibleDescription(
    'Bitte wählen Sie ein Feld.',
  );
  expect(screen.getByRole('alert')).toHaveTextContent('Nicht gesucht');
  expect(queries()).toHaveLength(before);
});

test('Entfernen setzt den Fokus auf die nächste Zeile, zuletzt auf „Bedingung hinzufügen“', async () => {
  api();
  await openWith({
    and: [
      { field: 'owner', op: 'empty' },
      { or: [{ field: 'priority', op: 'empty' }] },
      { field: 'title', op: 'eq', value: 'x' },
    ],
  });
  await condition('Bedingung 3');
  expect(await condition('Bedingung 2.1')).toBeInTheDocument();
  await userEvent.click(screen.getByRole('button', { name: 'Entfernen: Bedingung 1' }));
  // Aus 2.1 ist 1.1 geworden.
  expect(within(await condition('Bedingung 1.1')).getByLabelText('Feld')).toHaveFocus();
  // Die letzte Zeile einer Gruppe nimmt die Gruppe mit.
  await userEvent.click(screen.getByRole('button', { name: 'Entfernen: Bedingung 1.1' }));
  expect(within(await condition('Bedingung 1')).getByLabelText('Feld')).toHaveValue('title');
  expect(within(await condition('Bedingung 1')).getByLabelText('Feld')).toHaveFocus();
  await userEvent.click(screen.getByRole('button', { name: 'Entfernen: Bedingung 1' }));
  expect(screen.getByRole('button', { name: 'Bedingung hinzufügen' })).toHaveFocus();
});

test('Gruppe anlegen und „eine davon“ verbinden', async () => {
  const { queries } = api();
  await openWith({ field: 'title', op: 'contains', value: 'x' });
  await userEvent.click(await screen.findByRole('button', { name: 'Gruppe hinzufügen' }));
  const row = await condition('Bedingung 2.1');
  const field = within(row).getByLabelText('Feld');
  expect(field).toHaveFocus();
  await userEvent.selectOptions(field, 'Verantwortlicher');
  await userEvent.selectOptions(within(row).getByLabelText('Vergleich'), 'ist leer');
  const group = screen.getByRole('group', { name: 'Gruppe 2' });
  await userEvent.click(
    within(group).getByRole('button', { name: 'Bedingung hinzufügen: Gruppe 2' }),
  );
  const second = await condition('Bedingung 2.2');
  await userEvent.selectOptions(within(second).getByLabelText('Feld'), 'Verantwortlicher');
  await userEvent.click(within(second).getByRole('checkbox', { name: 'Ich' }));
  await submit();
  await waitFor(() =>
    expect(queries().at(-1)?.body).toMatchObject({
      where: {
        and: [
          { field: 'title', op: 'contains', value: 'x' },
          {
            or: [
              { field: 'owner', op: 'empty' },
              { field: 'owner', op: 'eq', value: 'me' },
            ],
          },
        ],
      },
    }),
  );
});

test('gelöschtes Feld und gelöschter Auswahlwert: Seite lädt, nennt die Zeilen, sucht nicht; der Rest bleibt bearbeitbar', async () => {
  const { queries } = api();
  await openWith({
    and: [
      { field: 'title', op: 'contains', value: 'Papier' },
      { field: 'custom:gone', op: 'eq', value: 'x' },
      { field: 'custom:color', op: 'in', value: ['o-red', 'o-gone'] },
    ],
  });
  const gone = await condition('Bedingung 2');
  expect(gone).toHaveTextContent('Dieses Feld gibt es nicht mehr, oder Sie dürfen es nicht sehen.');
  const color = await condition('Bedingung 3');
  expect(color).toHaveTextContent('Einen gewählten Auswahlwert gibt es nicht mehr.');
  expect(await screen.findByRole('alert')).toHaveTextContent('Nicht gesucht');
  expect(queries()).toHaveLength(0);
  await userEvent.click(within(color).getByRole('checkbox', { name: 'unbekannter Auswahlwert' }));
  expect(color).not.toHaveTextContent('gibt es nicht mehr');
  const title = within(await condition('Bedingung 1')).getByLabelText('Wert');
  await userEvent.type(title, 'e');
  await userEvent.click(screen.getByRole('button', { name: 'Entfernen: Bedingung 2' }));
  await submit();
  await waitFor(() =>
    expect(queries().at(-1)?.body).toMatchObject({
      where: {
        and: [
          { field: 'title', op: 'contains', value: 'Papiere' },
          { field: 'custom:color', op: 'eq', value: 'o-red' },
        ],
      },
    }),
  );
});

test('gelöschter Status und gelöschtes Konto: Hinweis an der Zeile, gesucht wird mit dem unveränderten Filter', async () => {
  const { queries } = api();
  const where = {
    and: [
      { field: 'status', op: 'eq', value: 's-gone' },
      { field: 'owner', op: 'ne', value: 'u-gone' },
    ],
  };
  await openWith(where);
  expect(await condition('Bedingung 1')).toHaveTextContent('Einen gewählten Status gibt es nicht');
  await waitFor(async () =>
    expect(await condition('Bedingung 2')).toHaveTextContent('Ein gewähltes Konto gibt es nicht'),
  );
  await waitFor(() => expect(queries().at(-1)?.body).toEqual({ where, count: true }));
});

test('Fehler des Servers steht an der Zeile, auch bei zusammengefassten Status, bis sie sich ändert', async () => {
  api((call) =>
    isQuery(call)
      ? failure(400, 'query.invalid', { path: 'where.and[1].value[1]', problem: 'invalidValue' })
      : undefined,
  );
  await openWith({
    and: [
      { field: 'owner', op: 'empty' },
      { field: 'status', op: 'in', value: ['s-open-1', 's-open-2'] },
    ],
  });
  const row = await condition('Bedingung 2');
  await waitFor(() => expect(row).toHaveTextContent('Der Wert passt nicht zum Feld.'));
  expect(within(row).getByLabelText('Feld')).toBeInvalid();
  expect(await condition('Bedingung 1')).not.toHaveTextContent('Der Wert passt nicht');
  expect(screen.getByRole('alert')).toHaveTextContent(
    'Bedingung 2: Der Wert passt nicht zum Feld.',
  );
  expect(screen.queryByRole('button', { name: 'Erneut versuchen' })).toBeNull();
  await userEvent.click(within(row).getByRole('checkbox', { name: 'Erledigt' }));
  expect(row).not.toHaveTextContent('Der Wert passt nicht');
});

test('Suchtext ohne Wort: der Fehler steht am Suchfeld', async () => {
  api((call) =>
    isQuery(call) && call.body !== undefined && 'where' in (call.body as object)
      ? failure(400, 'query.textEmpty', { path: 'where.value' })
      : undefined,
  );
  await open();
  const input = await screen.findByRole('searchbox');
  await userEvent.type(input, '-toner{Enter}');
  await waitFor(() => expect(input).toBeInvalid());
  expect(input).toHaveAccessibleDescription(/braucht mindestens ein gesuchtes Wort/);
});

test.each([hashOf({ where: { xor: [] } }), '#q=%7B', '#quatsch'])(
  'nicht lesbare Adresse %s: klare Meldung, keine Suche, neu beginnen geht',
  async (hash) => {
    const { queries } = api();
    await open(`/suche${hash}`);
    expect(await screen.findByRole('alert')).toHaveTextContent(
      'Der Filter in der Adresse ist nicht lesbar.',
    );
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(queries()).toHaveLength(0);
    await submit();
    await result('1 Treffer');
    expect(screen.queryByRole('alert')).toBeNull();
    expect(screen.getByTestId('address')).toHaveTextContent(/^\/suche$/);
  },
);

test('ein tieferer Baum steht als Text da und geht unverändert hinaus, auch mit neuer Sortierung', async () => {
  const { queries } = api();
  const where = { and: [{ not: { field: 'owner', op: 'eq', value: 'me' } }] };
  await openWith(where);
  const text = await screen.findByRole('region', { name: 'Filter als Text' });
  expect(text).toHaveTextContent('"not"');
  expect(screen.queryByRole('button', { name: 'Bedingung hinzufügen' })).toBeNull();
  await waitFor(() => expect(queries().at(-1)?.body).toEqual({ where, count: true }));
  await userEvent.click(screen.getByRole('button', { name: 'Sortierung hinzufügen' }));
  const sort = await condition('Sortierung 1');
  await userEvent.selectOptions(within(sort).getByLabelText('Sortieren nach'), 'Priorität');
  await userEvent.selectOptions(within(sort).getByLabelText('Richtung'), 'absteigend');
  await submit();
  await waitFor(() =>
    expect(queries().at(-1)?.body).toEqual({
      where,
      sort: [{ field: 'priority', direction: 'desc' }],
      count: true,
    }),
  );
  await userEvent.click(screen.getByRole('button', { name: 'Filter zurücksetzen' }));
  await waitFor(() => expect(queries().at(-1)?.body).toEqual({ count: true }));
  expect(screen.getByRole('searchbox')).toHaveFocus();
});

test('Relevanz hat keine Richtung; ein Fehler der Sortierung steht an ihrer Zeile', async () => {
  const { queries } = api((call) =>
    isQuery(call) && call.body !== undefined && 'sort' in (call.body as object)
      ? failure(400, 'query.invalid', { path: 'sort[0].field', problem: 'relevanceNotAllowed' })
      : undefined,
  );
  await open();
  await userEvent.click(await screen.findByRole('button', { name: 'Sortierung hinzufügen' }));
  const sort = await condition('Sortierung 1');
  expect(within(sort).getByLabelText('Sortieren nach')).toHaveFocus();
  await userEvent.selectOptions(within(sort).getByLabelText('Sortieren nach'), 'Relevanz');
  expect(within(sort).queryByLabelText('Richtung')).toBeNull();
  await submit();
  await waitFor(() => expect(sort).toHaveTextContent('Nach Relevanz lässt sich nur'));
  expect(queries().at(-1)?.body).toMatchObject({
    sort: [{ field: 'relevance', direction: 'desc' }],
  });
});

test('Schnellfilter schalten eine Zeile an und aus und suchen sofort', async () => {
  const { queries } = api();
  await open();
  const mine = await screen.findByRole('button', { name: 'Mir zugewiesen' });
  expect(mine).toHaveAttribute('aria-pressed', 'false');
  await userEvent.click(mine);
  const own = { field: 'owner', op: 'eq', value: 'me' };
  await waitFor(() => expect(queries().at(-1)?.body).toMatchObject({ where: { and: [own] } }));
  expect(mine).toHaveAttribute('aria-pressed', 'true');
  await userEvent.click(screen.getByRole('button', { name: 'Offen' }));
  await userEvent.click(screen.getByRole('button', { name: 'Durch Agenten geändert' }));
  await waitFor(() =>
    expect(queries().at(-1)?.body).toMatchObject({
      where: {
        and: [
          own,
          { field: 'statusCategory', op: 'eq', value: 'open' },
          { field: 'changed', op: 'matches', value: { by: 'agent' } },
        ],
      },
    }),
  );
  await userEvent.click(mine);
  expect(mine).toHaveAttribute('aria-pressed', 'false');
  expect(mine).toHaveFocus();
  await waitFor(() =>
    expect((queries().at(-1)?.body as { where: { and: unknown[] } }).where.and).toHaveLength(2),
  );
});

test('Schnellfilter sind gesperrt, solange eine der Bedingungen genügt', async () => {
  const { queries } = api();
  await openWith({
    or: [
      { field: 'priority', op: 'empty' },
      { field: 'owner', op: 'empty' },
    ],
  });
  await result('1 Treffer');
  const before = queries().length;
  const mine = screen.getByRole('button', { name: 'Mir zugewiesen' });
  expect(mine).toHaveAttribute('aria-disabled', 'true');
  expect(mine).toHaveAccessibleDescription(/alle Bedingungen/);
  await userEvent.click(mine);
  expect(queries()).toHaveLength(before);
});

test('„Weitere laden“ hängt an, sagt die neue Zahl an und verliert den Fokus nicht', async () => {
  const { queries } = api((call) => {
    if (!isQuery(call)) return undefined;
    return 'after' in (call.body as object)
      ? page([ticket(2, { title: 'neu gelesen' }), ticket(3)], { count: null })
      : page([ticket(1), ticket(2)], { next: 'c1', count: { value: 3, more: false } });
  });
  const where = { field: 'owner', op: 'empty' };
  await openWith(where);
  await result('3 Treffer, 2 davon gezeigt');
  await userEvent.click(screen.getByRole('button', { name: 'Weitere laden' }));
  await result('3 Treffer');
  expect(queries().at(-1)?.body).toEqual({ where, after: 'c1' });
  // Ein Ticket, das zwischen den Seiten gewandert ist, steht nur einmal da.
  expect(screen.getAllByRole('rowheader').map((c) => c.textContent)).toEqual([
    'PT-1',
    'PT-2',
    'PT-3',
  ]);
  expect(screen.getByText('neu gelesen')).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Weitere laden' })).toBeNull();
  expect(screen.getByRole('region', { name: 'Trefferliste' })).toHaveFocus();
});

test('Zahl der Treffer: keine und mehr als 10 000', async () => {
  let reply = page([]);
  api((call) => (isQuery(call) ? reply : undefined));
  await open();
  await result('Keine Treffer');
  reply = page([ticket(1)], { next: 'c', count: { value: 10000, more: true } });
  await submit();
  await result('Mehr als 10 000 Treffer, 1 davon gezeigt');
});

test('Fehler bei „Weitere laden“ lässt die Liste stehen; ein ungültiger Cursor beginnt von vorn', async () => {
  let reply: MockReply = failure(422, 'query.tooSlow');
  const { queries } = api((call) => {
    if (!isQuery(call)) return undefined;
    return 'after' in (call.body as object) ? reply : page([ticket(1)], { next: 'c1' });
  });
  await open();
  await userEvent.click(await screen.findByRole('button', { name: 'Weitere laden' }));
  expect(await screen.findByRole('alert')).toHaveTextContent('Die Suche dauert zu lange');
  expect(screen.getAllByRole('rowheader')).toHaveLength(1);
  reply = failure(400, 'query.cursorInvalid', { path: 'after' });
  await userEvent.click(screen.getByRole('button', { name: 'Weitere laden' }));
  await waitFor(() => expect(screen.getByRole('alert')).toHaveTextContent('beginnt von vorn'));
  await userEvent.click(screen.getByRole('button', { name: 'Von vorn laden' }));
  await waitFor(() => expect(queries().at(-1)?.body).toEqual({ count: true }));
  await waitFor(() => expect(screen.queryByRole('alert')).toBeNull());
});

test.each([
  [422, 'query.tooSlow', 'Die Suche dauert zu lange'],
  [429, 'query.tooMany', 'Gerade laufen zu viele Suchen'],
])('%d zeigt einen verständlichen Text und einen neuen Versuch', async (status, key, text) => {
  let down = true;
  const { queries } = api((call) => (isQuery(call) && down ? failure(status, key) : undefined));
  const where = { field: 'owner', op: 'empty' };
  await openWith(where);
  expect(await screen.findByRole('alert')).toHaveTextContent(text);
  down = false;
  await userEvent.click(screen.getByRole('button', { name: 'Erneut versuchen' }));
  await result('1 Treffer');
  expect(queries().at(-1)?.body).toEqual({ where, count: true });
});

test('eine alte Antwort überholt keine neue', async () => {
  const open_: Record<string, (reply: MockReply) => void> = {};
  api((call) => {
    if (!isQuery(call)) return undefined;
    const { where } = call.body as { where?: { value: string } };
    if (where === undefined) return page([]);
    return new Promise((resolve) => (open_[where.value] = resolve));
  });
  await open();
  const input = await screen.findByRole('searchbox');
  await userEvent.type(input, 'alt{Enter}');
  await waitFor(() => expect(open_['alt']).toBeDefined());
  await userEvent.clear(input);
  await userEvent.type(input, 'neu{Enter}');
  await waitFor(() => expect(open_['neu']).toBeDefined());
  open_['neu']!(page([ticket(2, { title: 'neuer Treffer' })]));
  expect(await screen.findByText('neuer Treffer')).toBeInTheDocument();
  open_['alt']!(page([ticket(1, { title: 'alter Treffer' })]));
  await act(() => new Promise((resolve) => setTimeout(resolve, 20)));
  expect(screen.queryByText('alter Treffer')).toBeNull();
  expect(screen.getByText('neuer Treffer')).toBeInTheDocument();
});

test('Konten suchen: gebündelt nach der Eingabe, Enter sucht keine Tickets, Gewähltes bleibt stehen', async () => {
  const { calls, queries } = api((call) =>
    call.path.includes('query-people?text=Zo')
      ? { json: [{ id: 'u-9', displayName: 'Zoe' }] }
      : undefined,
  );
  await open();
  await result('1 Treffer');
  await userEvent.click(screen.getByRole('button', { name: 'Bedingung hinzufügen' }));
  const row = await condition('Bedingung 1');
  await userEvent.selectOptions(within(row).getByLabelText('Feld'), 'Ersteller');
  await userEvent.click(await within(row).findByRole('checkbox', { name: 'Mia' }));
  const before = queries().length;
  await userEvent.type(within(row).getByLabelText('Konto suchen'), 'Zoe{Enter}');
  await userEvent.click(await within(row).findByRole('checkbox', { name: 'Zoe' }));
  expect(calls.filter((c) => /text=Zo?e?$/.test(c.path)).map((c) => c.path)).toEqual([
    '/api/v1/work-items/query-people?text=Zoe',
  ]);
  expect(queries()).toHaveLength(before);
  expect(within(row).getByRole('checkbox', { name: 'Mia' })).toBeChecked();
  await submit();
  await waitFor(() =>
    expect(queries().at(-1)?.body).toMatchObject({
      where: { and: [{ field: 'reporter', op: 'in', value: ['u-1', 'u-9'] }] },
    }),
  );
});

test('Elternteil über die Nummer: nachgeschlagen, mit Titel gezeigt, unbekannte Nummer gemeldet', async () => {
  const { calls, queries } = api((call) => {
    if (call.path === '/api/v1/projects/PT/work-items/12')
      return { json: { id: 'w-12', number: 12, title: 'Phase 1' } };
    if (call.path === '/api/v1/projects/PT/work-items/13') return problem(404, 'workItem.notFound');
    return undefined;
  });
  await open('/projekte/PT/suche');
  await userEvent.click(await screen.findByRole('button', { name: 'Bedingung hinzufügen' }));
  const row = await condition('Bedingung 1');
  await userEvent.selectOptions(within(row).getByLabelText('Feld'), 'Elternteil');
  await userEvent.selectOptions(
    within(row).getByLabelText('Vergleich'),
    'ist, auch über mehrere Ebenen',
  );
  const input = within(row).getByLabelText('Ticketnummer');
  await userEvent.type(input, 'x{Enter}');
  expect(row).toHaveTextContent('Das ist keine Ticketnummer.');
  await userEvent.clear(input);
  await userEvent.type(input, '13{Enter}');
  await waitFor(() => expect(row).toHaveTextContent('Das Ticket wurde nicht gefunden.'));
  await userEvent.clear(input);
  await userEvent.type(input, 'pt-12{Enter}');
  await waitFor(() => expect(row).toHaveTextContent('Gewählt: PT-12 Phase 1'));
  expect(calls.some((c) => c.path.endsWith('/work-items/x'))).toBe(false);
  await submit();
  await waitFor(() =>
    expect(queries().at(-1)?.body).toMatchObject({
      where: { and: [{ field: 'parent', op: 'under', value: 'w-12' }] },
    }),
  );
});

test('Zahl, Datum, Ja/Nein und Änderung gehen in der Form des Servers hinaus', async () => {
  const { queries } = api();
  await open();
  const add = await screen.findByRole('button', { name: 'Bedingung hinzufügen' });
  async function row(n: number, name: string) {
    await userEvent.click(add);
    const group = await condition(`Bedingung ${n}`);
    await userEvent.selectOptions(within(group).getByLabelText('Feld'), name);
    return within(group);
  }
  const effort = await row(1, 'Aufwand');
  await userEvent.selectOptions(effort.getByLabelText('Vergleich'), 'mindestens');
  await userEvent.type(effort.getByLabelText('Wert'), '1,50');
  const due = await row(2, 'Abnahme');
  await userEvent.selectOptions(due.getByLabelText('Vergleich'), 'liegt vor');
  await userEvent.selectOptions(due.getByLabelText('Art des Datums'), 'Tage ab heute');
  await userEvent.type(due.getByLabelText('Tage ab heute'), '-7');
  expect(await condition('Bedingung 2')).toHaveTextContent('heute vor 7 Tagen');
  const paid = await row(3, 'Bezahlt');
  await userEvent.selectOptions(paid.getByLabelText('Wert'), 'nein');
  const changed = await row(4, 'Änderung');
  await userEvent.selectOptions(changed.getByLabelText('Geändert durch'), 'Agenten');
  const from = '2026-12-01T08:30';
  fireEvent.change(changed.getByLabelText('Ab (einschließlich)'), { target: { value: from } });
  await submit();
  await waitFor(() =>
    expect(queries().at(-1)?.body).toMatchObject({
      where: {
        and: [
          { field: 'custom:effort', op: 'ge', value: 1.5 },
          { field: 'custom:due', op: 'lt', value: { today: -7 } },
          { field: 'custom:paid', op: 'eq', value: false },
          {
            field: 'changed',
            op: 'matches',
            value: { by: 'agent', from: new Date(from).toISOString() },
          },
        ],
      },
    }),
  );
});

test('ein sehr langer Filter bleibt nur im Verlauf, mit Hinweis, und Zurück findet ihn wieder', async () => {
  const { queries } = api();
  await open();
  const input = await screen.findByRole('searchbox');
  const long = 'ä'.repeat(1100);
  fireEvent.change(input, { target: { value: long } });
  await submit();
  const where = { field: 'text', op: 'matches', value: long };
  await waitFor(() => expect(queries().at(-1)?.body).toEqual({ where, count: true }));
  expect(screen.getByTestId('address')).toHaveTextContent(/^\/suche$/);
  expect(screen.getByText(/zu lang für die Adresse/)).toBeInTheDocument();
  fireEvent.change(input, { target: { value: 'kurz' } });
  await submit();
  await waitFor(() => expect(queries().at(-1)?.body).toMatchObject({ where: { value: 'kurz' } }));
  expect(screen.queryByText(/zu lang für die Adresse/)).toBeNull();
  await userEvent.click(screen.getByText('Browser zurück'));
  await waitFor(() => expect(screen.getByRole('searchbox')).toHaveValue(long));
});

test('Änderungen ohne Suche: Hinweis, dass die Treffer noch zum vorigen Filter gehören', async () => {
  api();
  await open();
  await result('1 Treffer');
  expect(screen.queryByText(/noch nicht gesucht/)).toBeNull();
  await userEvent.type(screen.getByRole('searchbox'), 'x');
  expect(screen.getByText(/noch nicht gesucht/)).toBeInTheDocument();
  await submit();
  await waitFor(() => expect(screen.queryByText(/noch nicht gesucht/)).toBeNull());
});

test('nach einer abgelehnten Suche räumt Zurück auch die Meldung weg', async () => {
  api();
  await open();
  await userEvent.type(await screen.findByRole('searchbox'), 'x{Enter}');
  await waitFor(() => expect(filterInAddress()).not.toBeNull());
  await userEvent.click(screen.getByRole('button', { name: 'Bedingung hinzufügen' }));
  await submit();
  expect(screen.getByRole('alert')).toHaveTextContent('Nicht gesucht');
  await userEvent.click(screen.getByText('Browser zurück'));
  await waitFor(() => expect(screen.getByRole('searchbox')).toHaveValue(''));
  expect(screen.queryByRole('alert')).toBeNull();
});

test('Konten nicht geladen: Meldung an der Auswahl und neuer Versuch', async () => {
  let down = true;
  api((call) =>
    call.path.includes('/query-people') && down ? failure(429, 'query.tooMany') : undefined,
  );
  await openWith({ field: 'owner', op: 'eq', value: 'u-1' });
  const row = await condition('Bedingung 1');
  expect(await within(row).findByRole('alert')).toHaveTextContent('Gerade laufen zu viele Suchen');
  expect(within(row).getByRole('checkbox', { name: 'Konto ohne bekannten Namen' })).toBeChecked();
  down = false;
  await userEvent.click(within(row).getByRole('button', { name: 'Erneut versuchen' }));
  expect(await within(row).findByRole('checkbox', { name: 'Mia' })).toBeChecked();
  expect(within(row).getByLabelText('Konto suchen')).toHaveFocus();
});

test('ein abgewähltes Konto, das die Liste nicht führt, nimmt den Fokus nicht mit', async () => {
  api();
  await openWith({ field: 'owner', op: 'in', value: ['u-1', 'u-gone'] });
  const row = await condition('Bedingung 1');
  await within(row).findByRole('checkbox', { name: 'Mia' });
  await userEvent.click(within(row).getByRole('checkbox', { name: 'Konto ohne bekannten Namen' }));
  expect(within(row).queryByRole('checkbox', { name: 'Konto ohne bekannten Namen' })).toBeNull();
  expect(within(row).getByRole('group', { name: 'Werte' })).toHaveFocus();
});
