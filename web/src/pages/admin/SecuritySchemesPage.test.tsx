import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { Route, Routes } from 'react-router';
import { mockFetch, problem } from '../../test/mockFetch';
import { renderApp } from '../../test/renderApp';
import { SecuritySchemesPage } from './SecuritySchemesPage';

const ROOT = { id: 'r', login: 'root', displayName: 'Root', isAdmin: true };
const ROLES = [{ id: 'r1', key: 'dev', name: 'Entwickler' }];
const SCHEME = {
  id: 's1',
  key: 'std',
  name: 'Standard',
  levels: [
    { id: 'l0', key: 'public', name: 'Öffentlich', rank: 0 },
    { id: 'l1', key: 'intern', name: 'Intern', rank: 1 },
    { id: 'l2', key: 'geheim', name: 'Geheim', rank: 2 },
  ],
  clearances: { r1: 'l2' },
};

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

function setup(failDeleteLevel = false, scheme = SCHEME) {
  return mockFetch((call) => {
    if (call.path === '/api/v1/session') return { json: ROOT };
    if (call.path === '/api/v1/admin/roles') return { json: ROLES };
    if (call.path === '/api/v1/admin/security-schemes' && call.method === 'GET')
      return { json: [scheme] };
    if (failDeleteLevel && call.method === 'DELETE') return problem(409, 'level.inUse');
    return { json: SCHEME };
  });
}

function page() {
  return (
    <Routes>
      <Route path="/verwaltung/sichtbarkeitsschemata" element={<SecuritySchemesPage />} />
    </Routes>
  );
}

test('Stufe nach X einfügen schickt afterLevelId', async () => {
  const { calls } = setup();
  await renderApp(page(), '/verwaltung/sichtbarkeitsschemata');
  const user = userEvent.setup();
  await user.click(
    await screen.findByRole('button', { name: 'Stufe nach Intern einfügen (Standard)' }),
  );
  const dialog = await screen.findByRole('dialog', { name: 'Stufe nach Intern einfügen' });
  await user.type(within(dialog).getByLabelText('Schlüssel'), 'vertraulich');
  await user.type(within(dialog).getByLabelText('Name'), 'Vertraulich');
  await user.click(within(dialog).getByRole('button', { name: 'Einfügen' }));
  expect(calls.find((c) => c.method === 'POST')).toMatchObject({
    path: '/api/v1/admin/security-schemes/s1/levels',
    body: { key: 'vertraulich', name: 'Vertraulich', afterLevelId: 'l1' },
  });
});

test('Rang-0-Stufe hat keinen Löschknopf', async () => {
  setup();
  await renderApp(page(), '/verwaltung/sichtbarkeitsschemata');
  expect(await screen.findByRole('button', { name: 'Löschen: Intern' })).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Löschen: Öffentlich' })).not.toBeInTheDocument();
});

test('level.inUse erscheint als Katalogtext', async () => {
  setup(true);
  await renderApp(page(), '/verwaltung/sichtbarkeitsschemata');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Löschen: Intern' }));
  await user.click(
    within(await screen.findByRole('dialog')).getByRole('button', { name: 'Endgültig löschen' }),
  );
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'Die Stufe wird noch verwendet (Arbeitspaket, Freigabe oder Projekt-Vorgabe).',
  );
});

test('Freigabe-Matrix: Klick setzt die Freigabe', async () => {
  const { calls } = setup();
  await renderApp(page(), '/verwaltung/sichtbarkeitsschemata');
  const user = userEvent.setup();
  expect(
    await screen.findByRole('checkbox', { name: 'Entwickler sieht Geheim (Standard)' }),
  ).toBeChecked();
  await user.click(screen.getByRole('checkbox', { name: 'Entwickler sieht Intern (Standard)' }));
  expect(calls.find((c) => c.method === 'PUT')).toMatchObject({
    path: '/api/v1/admin/security-schemes/s1/clearances/r1',
    body: { levelId: 'l1' },
  });
});

test('Freigabe-Matrix: eine gelöschte Freigabe geht ausdrücklich als null an den Server', async () => {
  const { calls } = setup(false, { ...SCHEME, clearances: { r1: 'l0' } });
  await renderApp(page(), '/verwaltung/sichtbarkeitsschemata');
  const user = userEvent.setup();
  await user.click(
    await screen.findByRole('checkbox', { name: 'Entwickler sieht Öffentlich (Standard)' }),
  );
  expect(calls.find((c) => c.method === 'PUT')?.body).toStrictEqual({ levelId: null });
});
