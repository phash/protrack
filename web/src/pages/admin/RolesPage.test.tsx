import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { Route, Routes } from 'react-router';
import { mockFetch, problem, type MockCall, type MockReply } from '../../test/mockFetch';
import { renderApp } from '../../test/renderApp';
import { RolesPage } from './RolesPage';

const ROOT = { id: 'r', login: 'root', displayName: 'Root', isAdmin: true };
const DEV = { id: 'r1', key: 'dev', name: 'Entwickler' };

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

function page() {
  return (
    <Routes>
      <Route path="/verwaltung/rollen" element={<RolesPage />} />
    </Routes>
  );
}

function api(roles: unknown[], extra: (call: MockCall) => MockReply | undefined = () => undefined) {
  return mockFetch((call) => {
    const custom = extra(call);
    if (custom !== undefined) return custom;
    if (call.path === '/api/v1/session') return { json: ROOT };
    if (call.path === '/api/v1/admin/roles' && call.method === 'GET') return { json: roles };
    return { status: 204 };
  });
}

test('legt eine Rolle an', async () => {
  const { calls } = api([]);
  await renderApp(page(), '/verwaltung/rollen');
  const user = userEvent.setup();
  await user.type(await screen.findByLabelText('Schlüssel'), 'dev');
  await user.type(screen.getByLabelText('Name'), 'Entwickler');
  await user.click(screen.getByRole('button', { name: 'Anlegen' }));
  expect(calls.find((c) => c.method === 'POST')).toMatchObject({
    path: '/api/v1/admin/roles',
    body: { key: 'dev', name: 'Entwickler' },
  });
});

test('benennt eine Rolle um', async () => {
  const { calls } = api([DEV]);
  await renderApp(page(), '/verwaltung/rollen');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Umbenennen: Entwickler' }));
  const dialog = await screen.findByRole('dialog', { name: 'Rolle umbenennen' });
  const input = within(dialog).getByLabelText('Name');
  await user.clear(input);
  await user.type(input, 'Dev');
  await user.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  expect(calls.find((c) => c.method === 'PATCH')).toMatchObject({
    path: '/api/v1/admin/roles/r1',
    body: { name: 'Dev' },
  });
});

test('Löschen fragt nach; role.inUse erscheint als Katalogtext', async () => {
  const { calls } = api([DEV], (call) =>
    call.method === 'DELETE' ? problem(409, 'role.inUse') : undefined,
  );
  await renderApp(page(), '/verwaltung/rollen');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Löschen: Entwickler' }));
  expect(calls.some((c) => c.method === 'DELETE')).toBe(false);
  await user.click(
    within(await screen.findByRole('dialog')).getByRole('button', { name: 'Endgültig löschen' }),
  );
  expect(calls.find((c) => c.method === 'DELETE')?.path).toBe('/api/v1/admin/roles/r1');
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'Die Rolle wird noch verwendet (Recht, Freigabe oder Mitgliedschaft).',
  );
});
