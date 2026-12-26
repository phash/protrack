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
const RELEVANCE = [{ field: 'relevance', direction: 'desc' }];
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
  await waitFor(() =>
    expect(queries().at(-1)?.body).toEqual({ where, sort: RELEVANCE, count: true }),
  );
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
  const sort = await condition('Sortierung 1');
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
  await userEvent.click(screen.getByRole('button', { name: 'Nicht erledigt' }));
  await userEvent.click(screen.getByRole('button', { name: 'Durch Agenten geändert' }));
  await waitFor(() =>
    expect(queries().at(-1)?.body).toMatchObject({
      where: {
        and: [
          own,
          { field: 'statusCategory', op: 'in', value: ['open', 'in_progress'] },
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
  await waitFor(() => expect(queries().at(-1)?.body).toMatchObject({ where }));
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

const ticketAnswers = () => {
  const open_: Record<string, (reply: MockReply) => void> = {};
  const mock = api((call) => {
    const number = /\/work-items\/(\d+)$/.exec(call.path)?.[1];
    if (number === undefined) return undefined;
    return new Promise((resolve) => (open_[number] = resolve));
  });
  const answer = async (number: string) => {
    await waitFor(() => expect(open_[number]).toBeDefined());
    await act(async () =>
      open_[number]!({ json: { id: `w-${number}`, number: Number(number), title: 'Phase' } }),
    );
  };
  return { ...mock, open_, answer };
};
const PARENT = { field: 'parent', op: 'eq', value: 'w-1' };

test('späte Antwort der Ticketsuche: andere Änderungen bleiben', async () => {
  const { queries, answer } = ticketAnswers();
  const where = { and: [PARENT, { field: 'priority', op: 'empty' }] };
  await openWith(where, '/projekte/PT/suche');
  const row = await condition('Bedingung 1');
  await userEvent.type(within(row).getByLabelText('Ticketnummer'), '12{Enter}');
  await userEvent.type(screen.getByRole('searchbox'), 'neu');
  await userEvent.click(screen.getByRole('button', { name: 'Entfernen: Bedingung 2' }));
  await answer('12');
  expect(row).toHaveTextContent('Gewählt: PT-12 Phase');
  expect(screen.getByRole('searchbox')).toHaveValue('neu');
  expect(screen.queryByRole('group', { name: 'Bedingung 2' })).toBeNull();
  await submit();
  await waitFor(() =>
    expect(queries().at(-1)?.body).toMatchObject({
      where: {
        and: [
          { field: 'text', value: 'neu' },
          { ...PARENT, value: 'w-12' },
        ],
      },
    }),
  );
});

test.each(['12{Enter}', '12'])(
  '„Suchen“ wartet auf die Ticketnummer und nimmt nie das alte Ticket: %s',
  async (typed) => {
    const { calls, queries, answer } = ticketAnswers();
    await openWith(PARENT, '/projekte/PT/suche');
    await result('1 Treffer');
    const before = queries().length;
    const row = await condition('Bedingung 1');
    await userEvent.type(within(row).getByLabelText('Ticketnummer'), typed);
    await submit();
    expect(screen.getByText(/Die Suche wartet auf die Ticketnummer/)).toBeInTheDocument();
    expect(queries()).toHaveLength(before);
    await answer('12');
    await waitFor(() => expect(queries()).toHaveLength(before + 1));
    expect(queries().at(-1)?.body).toMatchObject({ where: { and: [{ value: 'w-12' }] } });
    expect(row).toHaveTextContent('Gewählt: PT-12 Phase');
    expect(screen.queryByText(/Die Suche wartet/)).toBeNull();
    expect(calls.filter((c) => c.path.endsWith('/work-items/12'))).toHaveLength(1);
  },
);

test('eine Nummer ohne Ticket sperrt die Suche; eine Änderung beim Warten bricht sie ab', async () => {
  const { queries, open_, answer } = ticketAnswers();
  await openWith(PARENT, '/projekte/PT/suche');
  await result('1 Treffer');
  const before = queries().length;
  const row = await condition('Bedingung 1');
  const input = within(row).getByLabelText('Ticketnummer');
  await userEvent.type(input, 'x');
  await submit();
  await waitFor(() => expect(row).toHaveTextContent('Das ist keine Ticketnummer.'));
  expect(input).toBeInvalid();
  await userEvent.clear(input);
  await userEvent.type(input, '13');
  await submit();
  await waitFor(() => expect(open_['13']).toBeDefined());
  await act(async () => open_['13']!(problem(404, 'workItem.notFound')));
  await waitFor(() => expect(row).toHaveTextContent('Das Ticket wurde nicht gefunden.'));
  expect(screen.getByText(/^Nicht gesucht/)).toBeInTheDocument();
  await userEvent.clear(input);
  await userEvent.type(input, '14');
  await submit();
  await userEvent.type(input, '5');
  await answer('14');
  expect(screen.queryByText(/Die Suche wartet/)).toBeNull();
  expect(input).toHaveValue('145');
  expect(queries()).toHaveLength(before);
});

test('im Projekt: Ein Elternteil aus einem anderen Projekt wird an der Zeile abgelehnt', async () => {
  const { calls, queries, answer } = ticketAnswers();
  await openWith(PARENT, '/projekte/PT/suche');
  await result('1 Treffer');
  const before = queries().length;
  const row = await condition('Bedingung 1');
  const input = within(row).getByLabelText('Ticketnummer');
  await userEvent.type(input, 'ab-12');
  await submit();
  await waitFor(() =>
    expect(row).toHaveTextContent('Gesucht wird nur in PT. Bitte wählen Sie ein Ticket aus PT.'),
  );
  expect(input).toBeInvalid();
  expect(within(row).getByLabelText('Feld')).toHaveFocus();
  expect(calls.filter((c) => c.path.includes('/AB/'))).toHaveLength(0);
  expect(queries()).toHaveLength(before);
  await userEvent.clear(input);
  await userEvent.type(input, 'pt-12{Enter}');
  await answer('12');
  expect(row).toHaveTextContent('Gewählt: PT-12 Phase');
});

test('was die Adresse wählt, steht in der Liste vorn und bleibt beim Ändern dort', async () => {
  api();
  await openWith({ field: 'status', op: 'in', value: ['s-done', 's-gone'] });
  const row = await condition('Bedingung 1');
  const names = () =>
    within(row)
      .getAllByRole('checkbox')
      .map((box) => box.closest('label')?.textContent);
  expect(names()).toEqual(['Erledigt', 'unbekannter Status', 'Offen']);
  await userEvent.click(within(row).getByRole('checkbox', { name: 'Offen' }));
  await userEvent.click(within(row).getByRole('checkbox', { name: 'Erledigt' }));
  expect(names()).toEqual(['Erledigt', 'unbekannter Status', 'Offen']);
});

test('zu viele Bedingungen und eine getippte Ticketnummer: Die Meldung nennt die Grenze', async () => {
  const { calls } = ticketAnswers();
  const others = Array(49).fill({ field: 'owner', op: 'empty' });
  await openWith({ and: [PARENT, ...others] }, '/projekte/PT/suche');
  const row = await condition('Bedingung 1');
  fireEvent.change(within(row).getByLabelText('Ticketnummer'), { target: { value: '12' } });
  fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'x' } });
  await submit();
  expect(screen.getByRole('alert')).toHaveTextContent('Möglich sind 50 Bedingungen');
  expect(calls.filter((c) => c.path.endsWith('/work-items/12'))).toHaveLength(0);
});

test.each([1, 48])(
  'neben einer getippten Ticketnummer bekommt die falsche Zeile den Fokus; weitere Bedingungen: %i',
  async (count) => {
    ticketAnswers();
    const others = Array(count).fill({ field: 'owner', op: 'empty' });
    await openWith({ and: [PARENT, ...others] }, '/projekte/PT/suche');
    const row = await condition('Bedingung 1');
    fireEvent.change(within(row).getByLabelText('Ticketnummer'), { target: { value: '12' } });
    fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'x' } });
    await userEvent.click(screen.getByRole('button', { name: 'Bedingung hinzufügen' }));
    await submit();
    const wrong = await condition(`Bedingung ${count + 2}`);
    expect(within(wrong).getByLabelText('Feld')).toHaveFocus();
    expect(screen.getByText(/prüfen Sie die markierten Bedingungen/)).toBeInTheDocument();
    expect(screen.queryAllByText(/Möglich sind 50 Bedingungen/)).toHaveLength(count === 48 ? 1 : 0);
  },
);

test.each(['Filter zurücksetzen', 'Browser zurück'])(
  'die späte Antwort nach „%s“ behauptet keine Änderung',
  async (button) => {
    const { queries, answer } = ticketAnswers();
    await open('/projekte/PT/suche');
    await userEvent.type(await screen.findByRole('searchbox'), 'x{Enter}');
    await waitFor(() => expect(filterInAddress()).not.toBeNull());
    await userEvent.click(screen.getByRole('button', { name: 'Bedingung hinzufügen' }));
    const row = await condition('Bedingung 1');
    await userEvent.selectOptions(within(row).getByLabelText('Feld'), 'Elternteil');
    await userEvent.type(within(row).getByLabelText('Ticketnummer'), '12{Enter}');
    expect(screen.getByText(/noch nicht gesucht/)).toBeInTheDocument();
    await userEvent.click(screen.getByRole('button', { name: button }));
    await waitFor(() => expect(screen.getByRole('searchbox')).toHaveValue(''));
    await waitFor(() => expect(queries().at(-1)?.body).toEqual({ count: true }));
    expect(screen.queryByText(/noch nicht gesucht/)).toBeNull();
    await answer('12');
    expect(screen.queryByText(/noch nicht gesucht/)).toBeNull();
  },
);

test('gelingt die Nachfrage im zweiten Anlauf, verschwindet „Nicht gesucht“', async () => {
  const { open_, answer } = ticketAnswers();
  await openWith({ and: [PARENT, PARENT] }, '/projekte/PT/suche');
  const first = await condition('Bedingung 1');
  const second = await condition('Bedingung 2');
  await userEvent.type(within(first).getByLabelText('Ticketnummer'), '12');
  await userEvent.type(within(second).getByLabelText('Ticketnummer'), '13');
  await submit();
  for (const number of ['12', '13']) {
    await waitFor(() => expect(open_[number]).toBeDefined());
    await act(async () => open_[number]!({ status: 500, json: { status: 500 } }));
    delete open_[number];
  }
  const refused = () => screen.queryByText(/^Nicht gesucht/);
  await waitFor(() => expect(refused()).toBeInTheDocument());
  await userEvent.click(within(first).getByRole('button', { name: 'Übernehmen' }));
  await answer('12');
  expect(first).toHaveTextContent('Gewählt: PT-12 Phase');
  // Die zweite Zeile ist noch markiert.
  expect(refused()).toBeInTheDocument();
  await userEvent.click(within(second).getByRole('button', { name: 'Übernehmen' }));
  await answer('13');
  expect(second).toHaveTextContent('Gewählt: PT-13 Phase');
  expect(refused()).toBeNull();
  expect(screen.getByText(/noch nicht gesucht/)).toBeInTheDocument();
});

test.each(['__proto__', 'constructor', 'toString'])(
  'die ID „%s“ aus der Adresse ist ein unbekanntes Konto und Ticket',
  async (id) => {
    api();
    await openWith({
      and: [
        { field: 'owner', op: 'eq', value: id },
        { field: 'changed', op: 'matches', value: { principal: id } },
        { field: 'parent', op: 'eq', value: id },
        { field: id, op: id, value: id },
      ],
    });
    for (const name of ['Bedingung 1', 'Bedingung 2']) {
      const row = await condition(name);
      expect(within(row).getByLabelText('Konto ohne bekannten Namen')).toBeChecked();
      await waitFor(() => expect(row).toHaveTextContent('Ein gewähltes Konto gibt es nicht mehr'));
    }
    expect(await condition('Bedingung 3')).toHaveTextContent('dessen Nummer hier nicht bekannt');
    expect(await condition('Bedingung 4')).toHaveTextContent('Dieses Feld gibt es nicht mehr');
  },
);

test('ein Filter jenseits der Grenzen wird nicht gesucht, sein Text bleibt sichtbar', async () => {
  const { queries } = api();
  const where = { and: Array(51).fill({ field: 'owner', op: 'empty' }) };
  await openWith(where);
  expect(await screen.findByRole('alert')).toHaveTextContent('nicht lesbar');
  expect(screen.getByRole('region', { name: 'Text aus der Adresse' })).toHaveTextContent('"owner"');
  expect(screen.queryByRole('group', { name: 'Bedingung 1' })).toBeNull();
  expect(queries()).toHaveLength(0);
});

test('mehr als 50 Bedingungen sperrt schon der Baukasten; die Eingaben bleiben', async () => {
  const { queries } = api();
  await openWith({ and: Array(50).fill({ field: 'owner', op: 'empty' }) });
  await result('1 Treffer');
  const before = queries().length;
  fireEvent.change(screen.getByRole('searchbox'), { target: { value: 'x' } });
  await submit();
  expect(screen.getByRole('alert')).toHaveTextContent('Möglich sind 50 Bedingungen');
  expect(screen.getByRole('searchbox')).toHaveValue('x');
  expect(queries()).toHaveLength(before);
});

test('die Fehlermeldung nennt die Zeile und die Sortierung mit ihrer jetzigen Nummer', async () => {
  let path = 'where.and[1].value';
  api((call) =>
    isQuery(call) ? failure(400, 'query.invalid', { path, problem: 'invalidValue' }) : undefined,
  );
  const filter = {
    where: {
      and: [
        { field: 'priority', op: 'empty' },
        { field: 'title', op: 'eq', value: 'x' },
      ],
    },
    sort: [{ field: 'title' }, { field: 'number' }],
  };
  await open(`/suche${hashOf(filter)}`);
  const alert = () => screen.getByRole('alert').textContent;
  await waitFor(() => expect(alert()).toMatch(/^Bedingung 2: /));
  await userEvent.click(screen.getByRole('button', { name: 'Entfernen: Bedingung 1' }));
  expect(alert()).toMatch(/^Bedingung 1: /);
  path = 'sort[1].field';
  await submit();
  await waitFor(() => expect(alert()).toMatch(/^Sortierung 2: /));
  await userEvent.click(screen.getByRole('button', { name: 'Entfernen: Sortierung 1' }));
  expect(alert()).toMatch(/^Sortierung 1: /);
  await userEvent.click(screen.getByRole('button', { name: 'Entfernen: Sortierung 1' }));
  expect(alert()).toBe('Der Wert passt nicht zum Feld.');
});

test('Sortierung „Automatisch“: Relevanz mit Suchtext, sonst Projekt und Nummer, nie in der Adresse', async () => {
  const { queries } = api();
  await open();
  const sort = await condition('Sortierung 1');
  const choice = within(sort).getByLabelText('Sortieren nach');
  expect(choice).toHaveDisplayValue('Automatisch');
  expect(await screen.findByText('Sortiert nach Projekt und Nummer (automatisch).')).toBeVisible();
  await userEvent.type(screen.getByRole('searchbox'), 'x{Enter}');
  expect(await screen.findByText('Sortiert nach Relevanz (automatisch).')).toBeVisible();
  expect(queries().at(-1)?.body).toMatchObject({ sort: RELEVANCE });
  expect(filterInAddress()).toEqual({ where: { field: 'text', op: 'matches', value: 'x' } });
  expect(choice).toHaveDisplayValue('Automatisch');
  await userEvent.selectOptions(choice, 'Titel');
  await submit();
  await waitFor(() =>
    expect(queries().at(-1)?.body).toMatchObject({ sort: [{ field: 'title', direction: 'asc' }] }),
  );
  await waitFor(() => expect(screen.queryByText(/automatisch/)).toBeNull());
  await userEvent.click(screen.getByRole('button', { name: 'Sortierung hinzufügen' }));
  expect(within(await condition('Sortierung 2')).getByLabelText('Sortieren nach')).toHaveFocus();
  await userEvent.click(screen.getByRole('button', { name: 'Entfernen: Sortierung 2' }));
  await userEvent.selectOptions(choice, 'Automatisch');
  expect(within(sort).queryByLabelText('Richtung')).toBeNull();
});

test('Zeitpunkte nennen ihre Zeitzone', async () => {
  api();
  await openWith({ field: 'changed', op: 'matches', value: { by: 'agent' } });
  const zone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  const row = await condition('Bedingung 1');
  for (const name of ['Ab (einschließlich)', 'Bis (ausschließlich)']) {
    expect(within(row).getByLabelText(name)).toHaveAccessibleDescription(new RegExp(zone));
  }
});

test('leeres Konto in „geändert von“: geht unverändert hinaus, der Fehler steht an der Zeile', async () => {
  const where = {
    and: [{ field: 'changed', op: 'matches', value: { by: 'agent', principal: '' } }],
  };
  const { queries } = api((call) =>
    isQuery(call)
      ? failure(400, 'query.invalid', {
          path: 'where.and[0].value.principal',
          problem: 'invalidValue',
        })
      : undefined,
  );
  await openWith(where);
  await condition('Bedingung 1');
  await submit();
  await waitFor(() => expect(queries().at(-1)?.body).toMatchObject({ where }));
  const row = await condition('Bedingung 1');
  await waitFor(() => expect(row).toHaveTextContent('Der Wert passt nicht zum Feld.'));
});

test('eine Antwort ohne bekannten Schlüssel hat einen Text und einen neuen Versuch', async () => {
  api((call) => (isQuery(call) ? { status: 500, json: { status: 500 } } : undefined));
  await open();
  expect(await screen.findByRole('alert')).toHaveTextContent('unerwarteter Fehler');
  expect(screen.getByRole('button', { name: 'Erneut versuchen' })).toBeInTheDocument();
});

test('200 Zeichen zählt der Server; das Suchfeld kürzt nichts', async () => {
  const { queries } = api();
  await open();
  const text = '😀'.repeat(200);
  fireEvent.change(await screen.findByRole('searchbox'), { target: { value: text } });
  expect(screen.getByRole('searchbox')).not.toHaveAttribute('maxlength');
  await submit();
  await waitFor(() => expect(queries().at(-1)?.body).toMatchObject({ where: { value: text } }));
});
