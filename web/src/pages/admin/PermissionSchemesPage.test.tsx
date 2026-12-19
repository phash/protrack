import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { Route, Routes } from 'react-router';
import { mockFetch } from '../../test/mockFetch';
import { renderApp } from '../../test/renderApp';
import { PermissionSchemesPage } from './PermissionSchemesPage';

const ROOT = { id: 'r', login: 'root', displayName: 'Root', isAdmin: true };
const ROLES = [
  { id: 'r1', key: 'dev', name: 'Entwickler' },
  { id: 'r2', key: 'lead', name: 'Leitung' },
];
const SCHEME = {
  id: 's1',
  key: 'std',
  name: 'Standard',
  agentLimitDefault: 'off',
  grants: { r1: ['view', 'edit'] },
};

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

function setup() {
  return mockFetch((call) => {
    if (call.path === '/api/v1/session') return { json: ROOT };
    if (call.path === '/api/v1/admin/roles') return { json: ROLES };
    if (call.path === '/api/v1/admin/permission-schemes' && call.method === 'GET')
      return { json: [SCHEME] };
    return { json: SCHEME };
  });
}

function page() {
  return (
    <Routes>
      <Route path="/verwaltung/rechteschemata" element={<PermissionSchemesPage />} />
    </Routes>
  );
}

test('Matrix zeigt 13 Aktionsspalten je Rolle', async () => {
  setup();
  await renderApp(page(), '/verwaltung/rechteschemata');
  const table = await screen.findByRole('table');
  expect(within(table).getAllByRole('columnheader')).toHaveLength(14);
  const row = within(table).getByRole('row', { name: /Entwickler/ });
  expect(within(row).getAllByRole('checkbox')).toHaveLength(13);
  expect(screen.getByRole('checkbox', { name: 'Ansehen: Entwickler in Standard' })).toBeChecked();
  expect(
    screen.getByRole('checkbox', { name: 'Planen: Entwickler in Standard' }),
  ).not.toBeChecked();
});

test('Häkchen schickt PUT mit der neuen Menge', async () => {
  const { calls } = setup();
  await renderApp(page(), '/verwaltung/rechteschemata');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('checkbox', { name: 'Planen: Entwickler in Standard' }));
  expect(calls.find((c) => c.method === 'PUT')).toMatchObject({
    path: '/api/v1/admin/permission-schemes/s1/grants/r1',
    body: { actions: ['view', 'edit', 'plan'] },
  });
});

test('Vorgabe der Agentengrenze schickt PATCH', async () => {
  const { calls } = setup();
  await renderApp(page(), '/verwaltung/rechteschemata');
  const user = userEvent.setup();
  await user.selectOptions(
    await screen.findByLabelText('Vorgabe der Agentengrenze: Standard'),
    'read_write',
  );
  expect(calls.find((c) => c.method === 'PATCH')).toMatchObject({
    path: '/api/v1/admin/permission-schemes/s1',
    body: { agentLimitDefault: 'read_write' },
  });
});
