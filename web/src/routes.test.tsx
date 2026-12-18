import { render, screen } from '@testing-library/react';
import { I18nextProvider } from 'react-i18next';
import { MemoryRouter, useLocation } from 'react-router';
import { afterEach, expect, test, vi } from 'vitest';
import { initI18n } from './i18n';
import { AppRoutes } from './routes';
import { mockFetch, problem } from './test/mockFetch';

vi.mock('./gantt/GanttSpikePage', () => ({
  GanttSpikePage: () => <p>Gantt-Spike</p>,
}));

afterEach(() => vi.unstubAllGlobals());

function Probe() {
  const { pathname, search } = useLocation();
  return <span data-testid="location">{pathname + search}</span>;
}

async function renderAt(path: string) {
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
