import { screen, within } from '@testing-library/react';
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
const SECURITY_SCHEMES = [
  {
    id: 'ss1',
    key: 'ss1',
    name: 'Offen',
    levels: [{ id: 'a0', key: 'open', name: 'Öffentlich', rank: 0 }],
    clearances: {},
  },
  {
    id: 'ss2',
    key: 'ss2',
    name: 'Streng',
    levels: [
      { id: 'b0', key: 'open', name: 'Grundstufe', rank: 0 },
      { id: 'b1', key: 'secret', name: 'Vertraulich', rank: 1 },
    ],
    clearances: {},
  },
];

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

function api(createReply?: ReturnType<typeof problem>, mutate?: ReturnType<typeof problem>) {
  return mockFetch((call) => {
    if (mutate !== undefined && (call.method === 'PATCH' || call.method === 'PUT')) return mutate;
    if (call.method === 'POST' && call.path === '/api/v1/admin/projects') {
      return createReply ?? { status: 201, json: {} };
    }
    switch (call.path) {
      case '/api/v1/session':
        return { json: ROOT };
      case '/api/v1/admin/projects':
        return {
          json: [
            {
              id: 'p1',
              key: 'PT',
              name: 'Pilot',
              timeZone: 'Europe/Berlin',
              permissionSchemeId: 'ps1',
              securitySchemeId: 'ss1',
              defaultLevelId: 'a0',
            },
          ],
        };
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

async function openEditor() {
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Bearbeiten: Pilot' }));
  const dialog = await screen.findByRole('dialog', { name: 'Projekt bearbeiten' });
  return { user, dialog };
}

test('Bearbeiten: Schlüssel ist schreibgeschützt, Umbenennen sendet PATCH', async () => {
  const { calls } = api();
  await renderApp(page(), '/verwaltung/projekte');
  const { user, dialog } = await openEditor();
  expect(within(dialog).getByLabelText('Schlüssel')).toBeDisabled();
  const name = within(dialog).getByLabelText('Name');
  await user.clear(name);
  await user.type(name, 'Pilot 2');
  const zone = within(dialog).getByLabelText('Zeitzone');
  await user.clear(zone);
  await user.type(zone, 'Europe/Paris');
  await user.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  const writes = calls.filter((c) => c.method !== 'GET');
  expect(writes).toHaveLength(1);
  expect(writes[0]).toMatchObject({
    method: 'PATCH',
    path: '/api/v1/admin/projects/PT',
    body: { name: 'Pilot 2', timeZone: 'Europe/Paris' },
  });
});

test('Bearbeiten: Rechteschema wechseln sendet PUT mit schemeId', async () => {
  const { calls } = api();
  await renderApp(page(), '/verwaltung/projekte');
  const { user, dialog } = await openEditor();
  await user.selectOptions(within(dialog).getByLabelText('Rechteschema'), 'ps2');
  await user.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  const writes = calls.filter((c) => c.method !== 'GET');
  expect(writes).toHaveLength(1);
  expect(writes[0]).toMatchObject({
    method: 'PUT',
    path: '/api/v1/admin/projects/PT/permission-scheme',
    body: { schemeId: 'ps2' },
  });
});

test('Bearbeiten: Sichtbarkeitsschema wechseln sendet schemeId und gewählte Vorgabestufe', async () => {
  const { calls } = api();
  await renderApp(page(), '/verwaltung/projekte');
  const { user, dialog } = await openEditor();
  expect(within(dialog).queryByLabelText('Vorgabestufe im neuen Schema')).toBeNull();
  await user.selectOptions(within(dialog).getByLabelText('Sichtbarkeitsschema'), 'ss2');
  const level = within(dialog).getByLabelText('Vorgabestufe im neuen Schema');
  expect(
    within(level)
      .getAllByRole('option')
      .map((o) => o.textContent),
  ).toEqual(['Grundstufe', 'Vertraulich']);
  await user.selectOptions(level, 'b1');
  await user.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  const writes = calls.filter((c) => c.method !== 'GET');
  expect(writes).toHaveLength(1);
  expect(writes[0]).toMatchObject({
    method: 'PUT',
    path: '/api/v1/admin/projects/PT/security-scheme',
    body: { schemeId: 'ss2', defaultLevelId: 'b1' },
  });
});

test('Bearbeiten: project.hasWorkItems erscheint als Katalogtext', async () => {
  api(undefined, problem(409, 'project.hasWorkItems'));
  await renderApp(page(), '/verwaltung/projekte');
  const { user, dialog } = await openEditor();
  await user.selectOptions(within(dialog).getByLabelText('Sichtbarkeitsschema'), 'ss2');
  await user.click(within(dialog).getByRole('button', { name: 'Speichern' }));
  expect(await screen.findByRole('alert')).toHaveTextContent('Das Projekt hat noch Arbeitspakete.');
});
