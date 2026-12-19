import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { Route, Routes } from 'react-router';
import { mockFetch, problem } from '../../test/mockFetch';
import { renderApp } from '../../test/renderApp';
import { ProjectsAdminPage } from './ProjectsAdminPage';

const ROOT = { id: 'r', login: 'root', displayName: 'Root', isAdmin: true };
const ROLES = [
  { id: 'r1', key: 'lead', name: 'Leitung' },
  { id: 'r2', key: 'dev', name: 'Entwickler' },
];
const GROUPS = [{ id: 'g1', key: 'team', name: 'Team' }];
const SCHEME = (id: string, name: string, grants: Record<string, string[]>) => ({
  id,
  key: id,
  name,
  agentLimitDefault: 'off',
  grants,
});
const PERMISSION_SCHEMES = [
  SCHEME('ps1', 'Standard', { r1: ['view', 'administer'], r2: ['view'] }),
  SCHEME('ps2', 'Zwei Verwalter', { r1: ['administer'], r2: ['administer'] }),
];
const SECURITY_SCHEMES = [{ id: 'ss1', key: 'ss1', name: 'Offen', levels: [], clearances: {} }];

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

function api(createReply?: ReturnType<typeof problem>) {
  return mockFetch((call) => {
    if (call.method === 'POST' && call.path === '/api/v1/admin/projects') {
      return createReply ?? { status: 201, json: {} };
    }
    switch (call.path) {
      case '/api/v1/session':
        return { json: ROOT };
      case '/api/v1/admin/projects':
        return { json: [{ id: 'p1', key: 'PT', name: 'Pilot', timeZone: 'Europe/Berlin' }] };
      case '/api/v1/admin/roles':
        return { json: ROLES };
      case '/api/v1/admin/groups':
        return { json: GROUPS };
      case '/api/v1/admin/permission-schemes':
        return { json: PERMISSION_SCHEMES };
      case '/api/v1/admin/security-schemes':
        return { json: SECURITY_SCHEMES };
      default:
        return { status: 204 };
    }
  });
}

function page() {
  return (
    <Routes>
      <Route path="/verwaltung/projekte" element={<ProjectsAdminPage />} />
    </Routes>
  );
}

test('Schlüssel "pt" zeigt den Katalogtext zu project.keyInvalid', async () => {
  const { calls } = api(problem(400, 'project.keyInvalid'));
  await renderApp(page(), '/verwaltung/projekte');
  const user = userEvent.setup();
  await user.type(await screen.findByLabelText('Schlüssel'), 'pt');
  await user.type(screen.getByLabelText('Name'), 'Pilot');
  await user.click(screen.getByRole('button', { name: 'Anlegen' }));
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'Der Projektschlüssel ist ungültig (2 bis 10 Zeichen',
  );
  expect(calls.find((c) => c.method === 'POST')).toMatchObject({
    path: '/api/v1/admin/projects',
    body: { key: 'pt', name: 'Pilot', permissionSchemeId: 'ps1', securitySchemeId: 'ss1' },
  });
});

test('wählt die Rolle der Startgruppe vor, wenn das Rechteschema genau eine Verwalterrolle hat', async () => {
  const { calls } = api();
  await renderApp(page(), '/verwaltung/projekte');
  const user = userEvent.setup();
  await user.type(await screen.findByLabelText('Schlüssel'), 'PT2');
  await user.type(screen.getByLabelText('Name'), 'Zwei');
  await user.selectOptions(screen.getByLabelText('Startgruppe'), 'g1');
  expect(screen.getByLabelText('Rolle der Startgruppe')).toHaveValue('r1');
  await user.click(screen.getByRole('button', { name: 'Anlegen' }));
  expect(calls.find((c) => c.method === 'POST')?.body).toMatchObject({
    key: 'PT2',
    lead: { groupId: 'g1', roleId: 'r1' },
  });
});

test('wählt keine Rolle vor, wenn mehrere Rollen verwalten dürfen', async () => {
  api();
  await renderApp(page(), '/verwaltung/projekte');
  const user = userEvent.setup();
  await user.selectOptions(await screen.findByLabelText('Rechteschema'), 'ps2');
  await user.selectOptions(screen.getByLabelText('Startgruppe'), 'g1');
  expect(screen.getByLabelText('Rolle der Startgruppe')).toHaveValue('');
});

test('listet die Projekte mit Link zu den Einstellungen', async () => {
  api();
  await renderApp(page(), '/verwaltung/projekte');
  expect(await screen.findByText('Pilot')).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Einstellungen: Pilot' })).toHaveAttribute(
    'href',
    '/projekte/PT/einstellungen',
  );
});
