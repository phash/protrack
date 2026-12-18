import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { Route, Routes } from 'react-router';
import { mockFetch, type MockCall, type MockReply } from '../../test/mockFetch';
import { renderApp } from '../../test/renderApp';
import { GroupsPage } from './GroupsPage';

const ROOT = { id: 'r', login: 'root', displayName: 'Root', isAdmin: true };
const ADA = { id: 'u1', login: 'ada', displayName: 'Ada', status: 'ACTIVE', isAdmin: false };
const BOB = { id: 'u2', login: 'bob', displayName: 'Bob', status: 'INVITED', isAdmin: false };
const CLEO = { id: 'u3', login: 'cleo', displayName: 'Cleo', status: 'LOCKED', isAdmin: false };

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

function page() {
  return (
    <Routes>
      <Route path="/verwaltung/gruppen" element={<GroupsPage />} />
    </Routes>
  );
}

function api(
  groups: unknown[],
  extra: (call: MockCall) => MockReply | undefined = () => undefined,
) {
  return mockFetch((call) => {
    const custom = extra(call);
    if (custom !== undefined) return custom;
    if (call.path === '/api/v1/session') return { json: ROOT };
    if (call.path === '/api/v1/admin/users') return { json: [ADA, BOB, CLEO] };
    if (call.path === '/api/v1/admin/groups' && call.method === 'GET') return { json: groups };
    return { status: 204 };
  });
}

test('groups page creates group and adds member', async () => {
  let groups: unknown[] = [];
  const created = { id: 'g1', key: 'planer', name: 'Planer', memberIds: [] as string[] };
  const { calls } = api([], (call) => {
    if (call.method === 'POST' && call.path === '/api/v1/admin/groups') {
      groups = [created];
      return { status: 201, json: created };
    }
    if (call.method === 'PUT') {
      groups = [{ ...created, memberIds: ['u2'] }];
      return { status: 204 };
    }
    if (call.method === 'GET' && call.path === '/api/v1/admin/groups') return { json: groups };
    return undefined;
  });
  await renderApp(page(), '/verwaltung/gruppen');
  const user = userEvent.setup();
  await user.type(await screen.findByLabelText('Schlüssel'), 'planer');
  await user.type(screen.getByLabelText('Name'), 'Planer');
  await user.click(screen.getByRole('button', { name: 'Anlegen' }));
  expect(calls.find((c) => c.method === 'POST')?.body).toEqual({ key: 'planer', name: 'Planer' });
  const select = await screen.findByLabelText('Mitglied hinzufügen');
  // gesperrte Konten stehen nicht zur Auswahl
  expect(within(select).queryByRole('option', { name: /cleo/ })).not.toBeInTheDocument();
  await user.selectOptions(select, 'u2');
  await user.click(screen.getByRole('button', { name: 'Hinzufügen: Planer' }));
  expect(calls.find((c) => c.method === 'PUT')?.path).toBe('/api/v1/admin/groups/g1/members/u2');
  expect(
    await screen.findByRole('button', { name: 'Entfernen: bob aus Planer' }),
  ).toBeInTheDocument();
});

test('removing a member sends DELETE', async () => {
  const { calls } = api([{ id: 'g1', key: 'planer', name: 'Planer', memberIds: ['u1'] }]);
  await renderApp(page(), '/verwaltung/gruppen');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Entfernen: ada aus Planer' }));
  expect(calls.find((c) => c.method === 'DELETE')?.path).toBe('/api/v1/admin/groups/g1/members/u1');
});

test('rename group sends PATCH', async () => {
  const { calls } = api([{ id: 'g1', key: 'planer', name: 'Planer', memberIds: [] }]);
  await renderApp(page(), '/verwaltung/gruppen');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Umbenennen: Planer' }));
  const dialog = await screen.findByRole('dialog', { name: 'Gruppe umbenennen' });
  const input = within(dialog).getByLabelText('Name');
  await user.clear(input);
  await user.type(input, 'Planung');
  await user.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  expect(calls.find((c) => c.method === 'PATCH')).toMatchObject({
    path: '/api/v1/admin/groups/g1',
    body: { name: 'Planung' },
  });
});

test('delete group asks in dialog before DELETE', async () => {
  const confirm = vi.spyOn(window, 'confirm');
  const { calls } = api([{ id: 'g1', key: 'planer', name: 'Planer', memberIds: [] }]);
  await renderApp(page(), '/verwaltung/gruppen');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Löschen: Planer' }));
  const dialog = await screen.findByRole('dialog', { name: 'Gruppe löschen?' });
  expect(calls.some((c) => c.method === 'DELETE')).toBe(false);
  // Abbrechen löscht nichts
  await user.click(within(dialog).getByRole('button', { name: 'Abbrechen' }));
  expect(calls.some((c) => c.method === 'DELETE')).toBe(false);
  await user.click(screen.getByRole('button', { name: 'Löschen: Planer' }));
  await user.click(
    within(await screen.findByRole('dialog')).getByRole('button', { name: 'Endgültig löschen' }),
  );
  expect(calls.find((c) => c.method === 'DELETE')?.path).toBe('/api/v1/admin/groups/g1');
  expect(confirm).not.toHaveBeenCalled();
});
