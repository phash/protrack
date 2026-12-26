import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { Route, Routes } from 'react-router';
import { mockFetch, problem, type MockCall, type MockReply } from '../../test/mockFetch';
import { renderApp } from '../../test/renderApp';
import { ADA, EXPIRED, PROJECTS, VALID } from '../../test/tokens';
import { UserTokensPage } from './UserTokensPage';

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

async function open(extra: (call: MockCall) => MockReply | undefined = () => undefined) {
  const { calls } = mockFetch((call) => {
    const custom = extra(call);
    if (custom !== undefined) return custom;
    if (call.path === '/api/v1/session') return { json: { ...ADA, id: 'r', isAdmin: true } };
    if (call.path === '/api/v1/admin/users') return { json: [ADA] };
    if (call.path === '/api/v1/admin/projects') return { json: PROJECTS };
    if (call.path === '/api/v1/admin/users/u1/tokens') return { json: [VALID, EXPIRED] };
    return { status: 204 };
  });
  await renderApp(
    <Routes>
      <Route path="/verwaltung/konten/:id/tokens" element={<UserTokensPage />} />
    </Routes>,
    '/verwaltung/konten/u1/tokens',
  );
  return { calls, user: userEvent.setup() };
}

test('zeigt die Tokens des Kontos ohne Anlegen und widerruft über den Pfad der Verwaltung', async () => {
  const { calls, user } = await open();
  expect(await screen.findByRole('heading', { name: 'Zugangstokens von ada' })).toBeInTheDocument();
  const valid = await screen.findByRole('list', { name: 'Gültig' });
  await waitFor(() => expect(valid).toHaveTextContent('Pilot (PT)'));
  expect(screen.getByRole('list', { name: 'Abgelaufen oder widerrufen' })).toHaveTextContent(
    'Alle Projekte, in denen das Konto Mitglied ist',
  );
  expect(screen.queryByRole('button', { name: 'Token anlegen' })).toBeNull();
  await user.click(within(valid).getByRole('button', { name: 'Widerrufen: Nachtlauf' }));
  expect(screen.getByRole('alertdialog')).toHaveAccessibleDescription(/„Nachtlauf“/);
  await user.click(screen.getByRole('button', { name: 'Endgültig widerrufen' }));
  expect(await screen.findByText('„Nachtlauf“ ist widerrufen.')).toBeInTheDocument();
  expect(calls.filter((c) => c.method === 'DELETE').map((c) => c.path)).toEqual([
    '/api/v1/admin/tokens/k1',
  ]);
  expect(calls.some((c) => c.path.startsWith('/api/v1/tokens'))).toBe(false);
});

test('unbekanntes Konto zeigt den Fehler', async () => {
  await open((call) => (call.path.endsWith('/tokens') ? problem(404, 'user.notFound') : undefined));
  expect(await screen.findByRole('alert')).toHaveTextContent('Das Konto wurde nicht gefunden.');
});
