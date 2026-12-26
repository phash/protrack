import { render, screen, waitFor } from '@testing-library/react';
import { I18nextProvider } from 'react-i18next';
import { MemoryRouter, useLocation } from 'react-router';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, test, vi } from 'vitest';
import { initI18n } from './i18n';
import { AppRoutes } from './routes';
import { mockFetch, problem } from './test/mockFetch';
import { FIELDS } from './test/query';

vi.mock('./gantt/GanttSpikePage', () => ({
  GanttSpikePage: () => <p>Gantt-Spike</p>,
}));

afterEach(() => vi.unstubAllGlobals());

function Probe() {
  const { pathname, search } = useLocation();
  return <span data-testid="location">{pathname + search}</span>;
}

async function renderAt(path: string | { pathname: string; state: unknown }) {
  const i18n = await initI18n('de');
  return render(
    <I18nextProvider i18n={i18n}>
      <MemoryRouter initialEntries={[path]}>
        <AppRoutes />
        <Probe />
      </MemoryRouter>
    </I18nextProvider>,
  );
}

const ADA = { id: 'u1', login: 'ada', displayName: 'Ada', isAdmin: false };
const ROOT = { ...ADA, isAdmin: true };
/** Nach 401 fragt die Oberfläche zweimal nach der Sitzung, im Abstand von etwa einer Sekunde. */
const SESSION_CHECK = { timeout: 3000 };

test('root route renders gantt spike without calling fetch', async () => {
  const { fetch } = mockFetch(() => ({ json: {} }));
  await renderAt('/');
  expect(await screen.findByText('Gantt-Spike')).toBeInTheDocument();
  expect(fetch).not.toHaveBeenCalled();
});

test('protected route without session redirects to /anmelden?weiter=/konto', async () => {
  mockFetch(() => problem(401, 'auth.required'));
  await renderAt('/konto');
  expect(await screen.findByRole('button', { name: 'Anmelden' })).toBeInTheDocument();
  const location = new URL(screen.getByTestId('location').textContent, 'http://x');
  expect(location.pathname).toBe('/anmelden');
  expect(location.searchParams.get('weiter')).toBe('/konto');
});

test('geschützte Seite mit Sitzung wird angezeigt', async () => {
  mockFetch(() => ({ json: ADA }));
  await renderAt('/konto');
  expect(await screen.findByRole('heading', { name: 'Mein Konto' })).toBeInTheDocument();
});

test('Verwaltung ohne Admin zeigt Kein Zugriff', async () => {
  mockFetch(() => ({ json: ADA }));
  await renderAt('/verwaltung/konten');
  expect(await screen.findByRole('heading', { name: 'Kein Zugriff' })).toBeInTheDocument();
});

test('Verwaltung mit Admin zeigt die Seite', async () => {
  mockFetch((call) => ({ json: call.path === '/api/v1/session' ? ROOT : [] }));
  await renderAt('/verwaltung/gruppen');
  expect(await screen.findByRole('heading', { name: 'Gruppen' })).toBeInTheDocument();
});

test('401 während einer Aktion führt zu /anmelden?weiter=…', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  let expired = false;
  mockFetch((call) => {
    if (call.method === 'PUT') expired = true;
    return expired ? problem(401, 'auth.required') : { json: ADA };
  });
  await renderAt('/konto');
  const user = userEvent.setup();
  await user.type(await screen.findByLabelText('Bisheriges Passwort'), 'altes-passwort-12');
  await user.type(screen.getByLabelText('Neues Passwort'), 'neues-passwort-123');
  await user.type(screen.getByLabelText('Neues Passwort wiederholen'), 'neues-passwort-123');
  await user.click(screen.getByRole('button', { name: 'Passwort ändern' }));
  expect(
    await screen.findByRole('button', { name: 'Anmelden' }, SESSION_CHECK),
  ).toBeInTheDocument();
  const location = new URL(screen.getByTestId('location').textContent, 'http://x');
  expect(location.pathname).toBe('/anmelden');
  expect(location.searchParams.get('weiter')).toBe('/konto');
});

test('Anmeldeseite ist nach Ablauf der Sitzung erreichbar und führt nach der Anmeldung zurück', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  let expired = false;
  const { calls } = mockFetch((call) => {
    if (call.path === '/api/v1/session' && call.method === 'POST') return { json: ROOT };
    if (call.path === '/api/v1/session')
      return expired ? problem(401, 'auth.required') : { json: ROOT };
    if (call.method === 'PATCH') {
      expired = true;
      return problem(401, 'auth.required');
    }
    return {
      json: [{ id: 'u1', login: 'ada', displayName: 'Ada', status: 'ACTIVE', isAdmin: false }],
    };
  });
  await renderAt('/verwaltung/konten');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Sperren: ada' }));
  expect(
    await screen.findByRole('heading', { name: 'Anmelden' }, SESSION_CHECK),
  ).toBeInTheDocument();
  const login = screen.getByLabelText('Anmeldename');
  const location = new URL(screen.getByTestId('location').textContent, 'http://x');
  expect(location.pathname).toBe('/anmelden');
  expect(location.searchParams.get('weiter')).toBe('/verwaltung/konten');
  await user.type(login, 'root');
  await user.type(screen.getByLabelText('Passwort'), 'passwort-123456');
  await user.click(screen.getByRole('button', { name: 'Anmelden' }));
  expect(await screen.findByRole('heading', { name: 'Konten' })).toBeInTheDocument();
  expect(calls.some((c) => c.method === 'POST' && c.path === '/api/v1/session')).toBe(true);
});

test('Fehler beim Prüfen der Sitzung (500) zeigt einen Fehler statt der Anmeldung', async () => {
  mockFetch(() => problem(500, 'client.unknown'));
  await renderAt('/konto');
  expect(await screen.findByRole('alert')).toHaveTextContent('unerwarteter Fehler');
  expect(screen.getByTestId('location').textContent).toBe('/konto');
});

test('Projektliste ist für jeden Angemeldeten erreichbar', async () => {
  mockFetch((call) => ({ json: call.path === '/api/v1/session' ? ADA : [] }));
  await renderAt('/projekte');
  expect(await screen.findByRole('heading', { name: 'Projekte' })).toBeInTheDocument();
});

test('Projektverwaltung ohne Admin zeigt Kein Zugriff', async () => {
  mockFetch(() => ({ json: ADA }));
  await renderAt('/verwaltung/projekte');
  expect(await screen.findByRole('heading', { name: 'Kein Zugriff' })).toBeInTheDocument();
});

test('Projekteinstellungen sind für Angemeldete erreichbar', async () => {
  mockFetch((call) =>
    call.path === '/api/v1/session' ? { json: ADA } : problem(404, 'project.notFound'),
  );
  await renderAt('/projekte/PT/einstellungen');
  expect(await screen.findByRole('alert')).toHaveTextContent('Das Projekt wurde nicht gefunden.');
});

test('Typen: für Administratoren erreichbar, sonst Kein Zugriff', async () => {
  mockFetch((call) => ({ json: call.path === '/api/v1/session' ? ROOT : [] }));
  const { unmount } = await renderAt('/verwaltung/typen');
  expect(await screen.findByRole('heading', { name: 'Typen' })).toBeInTheDocument();
  unmount();
  mockFetch(() => ({ json: ADA }));
  await renderAt('/verwaltung/typen');
  expect(await screen.findByRole('heading', { name: 'Kein Zugriff' })).toBeInTheDocument();
});

test('Felder: für Administratoren erreichbar, sonst Kein Zugriff', async () => {
  mockFetch((call) => ({ json: call.path === '/api/v1/session' ? ROOT : [] }));
  const { unmount } = await renderAt('/verwaltung/felder');
  expect(await screen.findByRole('heading', { name: 'Felder' })).toBeInTheDocument();
  unmount();
  mockFetch(() => ({ json: ADA }));
  await renderAt('/verwaltung/felder');
  expect(await screen.findByRole('heading', { name: 'Kein Zugriff' })).toBeInTheDocument();
});

test('Workflows: für Administratoren erreichbar, sonst Kein Zugriff', async () => {
  mockFetch((call) => ({ json: call.path === '/api/v1/session' ? ROOT : [] }));
  const { unmount } = await renderAt('/verwaltung/workflows');
  expect(await screen.findByRole('heading', { name: 'Workflows' })).toBeInTheDocument();
  unmount();
  mockFetch(() => ({ json: ADA }));
  await renderAt('/verwaltung/workflows');
  expect(await screen.findByRole('heading', { name: 'Kein Zugriff' })).toBeInTheDocument();
});

test('Suche: ohne Sitzung bleibt der Filter hinter # bis nach der Anmeldung erhalten, nie in der Anfrage', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  const filter = { where: { field: 'text', op: 'matches', value: 'geheim' } };
  const hash = `#q=${encodeURIComponent(JSON.stringify(filter))}`;
  const { calls } = mockFetch((call) => {
    if (call.path === '/api/v1/session') {
      return call.method === 'POST' ? { json: ADA } : problem(401, 'auth.required');
    }
    if (call.path.endsWith('/query')) return { json: { rows: [], next: null, count: null } };
    return { json: [] };
  });
  await renderAt(`/projekte/PT/suche${hash}`);
  const user = userEvent.setup();
  await user.type(await screen.findByLabelText('Anmeldename'), 'ada');
  expect(screen.getByTestId('location')).toHaveTextContent(
    '/anmelden?weiter=%2Fprojekte%2FPT%2Fsuche',
  );
  expect(screen.getByTestId('location')).not.toHaveTextContent('geheim');
  await user.type(screen.getByLabelText('Passwort'), 'passwort-123456');
  await user.click(screen.getByRole('button', { name: 'Anmelden' }));
  expect(await screen.findByRole('heading', { name: 'Suche im Projekt PT' })).toBeInTheDocument();
  await waitFor(() =>
    expect(calls.find((c) => c.path === '/api/v1/projects/PT/work-items/query')?.body).toEqual({
      ...filter,
      sort: [{ field: 'relevance', direction: 'desc' }],
      count: true,
    }),
  );
});

test('Suche: ein langer Filter aus dem Verlauf übersteht die Anmeldung', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  const where = { field: 'title', op: 'eq', value: 'x'.repeat(7000) };
  const { calls } = mockFetch((call) => {
    if (call.path === '/api/v1/session') {
      return call.method === 'POST' ? { json: ADA } : problem(401, 'auth.required');
    }
    if (call.path.endsWith('/query')) return { json: { rows: [], next: null, count: null } };
    return { json: call.path.endsWith('/query-fields') ? FIELDS : [] };
  });
  await renderAt({ pathname: '/suche', state: { filter: JSON.stringify({ where }) } });
  const user = userEvent.setup();
  await user.type(await screen.findByLabelText('Anmeldename'), 'ada');
  await user.type(screen.getByLabelText('Passwort'), 'passwort-123456');
  await user.click(screen.getByRole('button', { name: 'Anmelden' }));
  await waitFor(() =>
    expect(calls.find((c) => c.path === '/api/v1/work-items/query')?.body).toMatchObject({ where }),
  );
});

test('Zugangstokens: eigene für jeden Angemeldeten, die eines Kontos nur für Administratoren', async () => {
  mockFetch((call) => ({ json: call.path === '/api/v1/session' ? ADA : [] }));
  const { unmount } = await renderAt('/konto/tokens');
  expect(await screen.findByRole('heading', { name: 'Zugangstokens' })).toBeInTheDocument();
  unmount();
  await renderAt('/verwaltung/konten/u1/tokens');
  expect(await screen.findByRole('heading', { name: 'Kein Zugriff' })).toBeInTheDocument();
});
