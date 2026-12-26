import { screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { Link, Route, Routes } from 'react-router';
import { mockFetch, problem, type MockCall, type MockReply } from '../test/mockFetch';
import { renderApp } from '../test/renderApp';
import { COLOR, CUSTOMER } from '../test/fields';
import { usedToken } from '../test/tokens';
import { CHANGE, RISK } from '../test/workItemTypes';
import { DEFAULT, OWN, workflowBinding } from '../test/workflows';
import { AGENT_BLOCKED_ACTIONS } from './agentLimit';
import { ProjectSettingsPage } from './ProjectSettingsPage';

const ADA = { id: 'u1', login: 'ada', displayName: 'Ada', isAdmin: false };
const PROJECT = {
  id: 'p1',
  key: 'PT',
  name: 'Pilot',
  timeZone: 'Europe/Berlin',
  permissionSchemeId: 'ps',
  securitySchemeId: 'ss',
  defaultLevelId: 'l0',
  canAdminister: true,
  canDeployWorkflows: true,
};
const LEVELS = [
  { id: 'l0', key: 'open', name: 'Offen', rank: 0 },
  { id: 'l1', key: 'secret', name: 'Geheim', rank: 1 },
];
const ROLES = [
  { id: 'r1', key: 'lead', name: 'Leitung' },
  { id: 'r2', key: 'dev', name: 'Entwickler' },
];
const GROUPS = [
  { id: 'g1', key: 'team', name: 'Team' },
  { id: 'g2', key: 'qa', name: 'Qualität' },
];

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

function api(
  options: { project?: unknown; limit?: unknown } = {},
  extra: (call: MockCall) => MockReply | undefined = () => undefined,
) {
  return mockFetch((call) => {
    const custom = extra(call);
    if (custom !== undefined) return custom;
    if (call.method !== 'GET') return { status: 204 };
    switch (call.path) {
      case '/api/v1/session':
        return { json: ADA };
      case '/api/v1/projects/PT':
        return { json: options.project ?? PROJECT };
      case '/api/v1/projects/PT/security-levels':
        return { json: LEVELS };
      case '/api/v1/projects/PT/roles':
        return { json: ROLES };
      case '/api/v1/projects/PT/groups':
        return { json: GROUPS };
      case '/api/v1/projects/PT/members':
        return { json: [{ roleId: 'r2', groupId: 'g2' }] };
      case '/api/v1/projects/PT/agent-limit':
        return { json: options.limit ?? { mode: 'read_write', actions: null } };
      case '/api/v1/projects/PT/work-item-types':
        return { json: [CHANGE, RISK] };
      case '/api/v1/projects/PT/fields':
        return { json: [COLOR, CUSTOMER] };
      case '/api/v1/projects/PT/workflows':
        return { json: [DEFAULT, OWN] };
      case '/api/v1/projects/PT/workflow-bindings':
        return { json: [workflowBinding('t-change', { otherTickets: 0 })] };
      case '/api/v1/projects/PT/tokens':
        return { json: [] };
      default:
        return { status: 404 };
    }
  });
}

function page() {
  return (
    <Routes>
      <Route path="/projekte/:key/einstellungen" element={<ProjectSettingsPage />} />
    </Routes>
  );
}

const SELECTABLE = [
  'Ansehen',
  'Anlegen',
  'Bearbeiten',
  'Statuswechsel',
  'Planen',
  'Basisplan setzen',
  'Version schließen',
];
const BLOCKED = [
  'Freigeben',
  'Release veröffentlichen',
  'Workflow ausrollen',
  'Migration starten',
  'Plugin freigeben',
  'Verwalten',
];

test('Sperrliste hat die sechs harten Sperren', () => {
  expect([...AGENT_BLOCKED_ACTIONS].sort()).toEqual(
    [
      'approve',
      'publish_release',
      'deploy_workflow',
      'start_migration',
      'approve_plugin',
      'administer',
    ].sort(),
  );
});

test('read_write zeigt die sieben wählbaren Aktionen, die gesperrten nicht', async () => {
  const { calls } = api();
  await renderApp(page(), '/projekte/PT/einstellungen');
  const group = await screen.findByRole('group', { name: 'Erlaubte Aktionen' });
  for (const label of SELECTABLE) {
    expect(within(group).getByRole('checkbox', { name: label })).toBeChecked();
  }
  expect(within(group).getAllByRole('checkbox')).toHaveLength(7);
  for (const label of BLOCKED) {
    expect(screen.queryByRole('checkbox', { name: label })).toBeNull();
  }
  expect(calls.some((c) => c.path.startsWith('/api/v1/admin'))).toBe(false);
});

test('Modus read blendet die Aktionsliste aus', async () => {
  api({ limit: { mode: 'read', actions: null } });
  await renderApp(page(), '/projekte/PT/einstellungen');
  const user = userEvent.setup();
  const mode = await screen.findByLabelText('Modus der Agentengrenze');
  expect(screen.queryByRole('group', { name: 'Erlaubte Aktionen' })).toBeNull();
  await user.selectOptions(mode, 'read_write');
  expect(screen.getByRole('group', { name: 'Erlaubte Aktionen' })).toBeInTheDocument();
  await user.selectOptions(mode, 'read');
  expect(screen.queryByRole('group', { name: 'Erlaubte Aktionen' })).toBeNull();
});

test('speichert die Agentengrenze: ohne Einschränkung actions null, sonst Liste', async () => {
  const { calls } = api();
  await renderApp(page(), '/projekte/PT/einstellungen');
  const user = userEvent.setup();
  await screen.findByRole('group', { name: 'Erlaubte Aktionen' });
  await user.click(screen.getByRole('button', { name: 'Agentengrenze speichern' }));
  await user.click(screen.getByRole('checkbox', { name: 'Planen' }));
  await user.click(screen.getByRole('button', { name: 'Agentengrenze speichern' }));
  const puts = calls.filter((c) => c.method === 'PUT');
  expect(puts[0]).toMatchObject({
    path: '/api/v1/projects/PT/agent-limit',
    body: { mode: 'read_write', actions: null },
  });
  expect(puts[1]?.body).toEqual({
    mode: 'read_write',
    actions: ['view', 'create', 'edit', 'transition', 'set_baseline', 'close_version'],
  });
});

test('Modus read sendet actions null', async () => {
  const { calls } = api({ limit: { mode: 'off', actions: null } });
  await renderApp(page(), '/projekte/PT/einstellungen');
  const user = userEvent.setup();
  await user.selectOptions(await screen.findByLabelText('Modus der Agentengrenze'), 'read');
  await user.click(screen.getByRole('button', { name: 'Agentengrenze speichern' }));
  expect(calls.find((c) => c.method === 'PUT')?.body).toEqual({ mode: 'read', actions: null });
});

test('Mitglied hinzufügen schickt POST …/members', async () => {
  const { calls } = api();
  await renderApp(page(), '/projekte/PT/einstellungen');
  const user = userEvent.setup();
  expect(await screen.findByText('Qualität – Entwickler')).toBeInTheDocument();
  await user.selectOptions(screen.getByLabelText('Gruppe'), 'g1');
  await user.selectOptions(screen.getByLabelText('Rolle'), 'r1');
  await user.click(screen.getByRole('button', { name: 'Hinzufügen' }));
  expect(calls.find((c) => c.method === 'POST')).toMatchObject({
    path: '/api/v1/projects/PT/members',
    body: { roleId: 'r1', groupId: 'g1' },
  });
});

test('Mitglied entfernen schickt DELETE mit roleId und groupId', async () => {
  const { calls } = api();
  await renderApp(page(), '/projekte/PT/einstellungen');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Entfernen: Qualität – Entwickler' }));
  expect(calls.find((c) => c.method === 'DELETE')?.path).toBe(
    '/api/v1/projects/PT/members?roleId=r2&groupId=g2',
  );
});

test('Vorgabestufe wählbar aus den Stufen des Schemas', async () => {
  const { calls } = api();
  await renderApp(page(), '/projekte/PT/einstellungen');
  const user = userEvent.setup();
  const select = await screen.findByLabelText('Vorgabestufe');
  expect(select).toHaveValue('l0');
  expect(
    within(select)
      .getAllByRole('option')
      .map((o) => o.textContent),
  ).toEqual(['Offen', 'Geheim']);
  await user.selectOptions(select, 'l1');
  await user.click(screen.getByRole('button', { name: 'Vorgabestufe speichern' }));
  expect(calls.find((c) => c.method === 'PUT')).toMatchObject({
    path: '/api/v1/projects/PT/default-level',
    body: { levelId: 'l1' },
  });
});

test('ohne gewählte Aktion: kein PUT, Hinweis sichtbar, Speichern gesperrt', async () => {
  const { calls } = api();
  await renderApp(page(), '/projekte/PT/einstellungen');
  const user = userEvent.setup();
  await screen.findByRole('group', { name: 'Erlaubte Aktionen' });
  for (const label of SELECTABLE) await user.click(screen.getByRole('checkbox', { name: label }));
  expect(screen.getByText('Wählen Sie mindestens eine Aktion aus.')).toBeInTheDocument();
  const save = screen.getByRole('button', { name: 'Agentengrenze speichern' });
  expect(save).toBeDisabled();
  await user.click(save);
  expect(calls.some((c) => c.method === 'PUT')).toBe(false);
});

test('Wechsel des Projektschlüssels verwirft den alten Stand', async () => {
  mockFetch((call) => {
    if (call.path === '/api/v1/session') return { json: ADA };
    if (call.path.startsWith('/api/v1/projects/XX')) return problem(404, 'project.notFound');
    if (call.path === '/api/v1/projects/PT') return { json: PROJECT };
    if (call.path.endsWith('/security-levels')) return { json: LEVELS };
    if (call.path.endsWith('/agent-limit')) return { json: { mode: 'off', actions: null } };
    return { json: [] };
  });
  await renderApp(
    <>
      <Link to="/projekte/XX/einstellungen">weiter</Link>
      {page()}
    </>,
    '/projekte/PT/einstellungen',
  );
  const user = userEvent.setup();
  expect(await screen.findByLabelText('Vorgabestufe')).toBeInTheDocument();
  await user.click(screen.getByRole('link', { name: 'weiter' }));
  expect(await screen.findByRole('alert')).toHaveTextContent('Das Projekt wurde nicht gefunden.');
  expect(screen.queryByLabelText('Vorgabestufe')).toBeNull();
  expect(screen.queryByRole('heading', { name: 'Einstellungen: Pilot' })).toBeNull();
});

test('ohne Verwalterrecht ein Hinweis statt Formular', async () => {
  const { calls } = api({
    project: { ...PROJECT, canAdminister: false, canDeployWorkflows: false },
  });
  await renderApp(page(), '/projekte/PT/einstellungen');
  expect(await screen.findByText('Dafür fehlt die Berechtigung.')).toBeInTheDocument();
  expect(screen.queryByLabelText('Vorgabestufe')).toBeNull();
  expect(calls.some((c) => c.path.endsWith('/groups'))).toBe(false);
  expect(calls.some((c) => c.path.includes('/members'))).toBe(false);
  expect(calls.some((c) => c.path.includes('/work-item-types'))).toBe(false);
  expect(calls.some((c) => c.path.includes('/fields'))).toBe(false);
  expect(screen.queryByRole('button', { name: 'Feld anlegen' })).toBeNull();
});

test('Abschnitt „Felder“ zeigt eigene Felder änderbar und globale nur lesend', async () => {
  const { calls } = api();
  await renderApp(page(), '/projekte/PT/einstellungen');
  expect(await screen.findByRole('heading', { name: 'Felder' })).toBeInTheDocument();
  expect(await screen.findByRole('button', { name: 'Bearbeiten: Kunde' })).toBeInTheDocument();
  expect(screen.getByRole('table', { name: 'Globale Felder (nur lesend)' })).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Bearbeiten: Farbe' })).toBeNull();
  expect(calls.some((c) => c.path.startsWith('/api/v1/admin'))).toBe(false);
});

test('ein neuer Typ steht ohne Neuladen der Seite bei den Feldern zur Wahl', async () => {
  let created = false;
  const { calls } = api({}, (call) => {
    if (call.path !== '/api/v1/projects/PT/work-item-types') return undefined;
    if (call.method === 'POST') created = true;
    return { json: created ? [CHANGE, { ...RISK, name: 'Gefahr' }] : [CHANGE] };
  });
  await renderApp(page(), '/projekte/PT/einstellungen');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Typ anlegen' }));
  await user.type(within(screen.getByRole('dialog')).getByLabelText('Schlüssel'), 'risk');
  await user.type(within(screen.getByRole('dialog')).getByLabelText('Name'), 'Gefahr{Enter}');
  expect(await screen.findByRole('option', { name: 'Gefahr (risk)' })).toBeInTheDocument();
  expect(calls.some((c) => c.method === 'POST')).toBe(true);
});

test('Abschnitt „Typen“ zeigt eigene Typen änderbar und globale nur lesend', async () => {
  const { calls } = api();
  await renderApp(page(), '/projekte/PT/einstellungen');
  expect(await screen.findByRole('heading', { name: 'Typen' })).toBeInTheDocument();
  expect(await screen.findByRole('button', { name: 'Bearbeiten: Risiko' })).toBeInTheDocument();
  expect(screen.getByRole('table', { name: 'Globale Typen (nur lesend)' })).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Bearbeiten: Änderung' })).toBeNull();
  expect(calls.some((c) => c.path.startsWith('/api/v1/admin'))).toBe(false);
});

test('unbekanntes Projekt zeigt project.notFound', async () => {
  mockFetch((call) =>
    call.path === '/api/v1/session' ? { json: ADA } : problem(404, 'project.notFound'),
  );
  await renderApp(page(), '/projekte/PT/einstellungen');
  expect(await screen.findByRole('alert')).toHaveTextContent('Das Projekt wurde nicht gefunden.');
});

test('nach dem Löschen eines Typs ist ein nur dort zugeordnetes Feld löschbar', async () => {
  let deleted = false;
  api({}, (call) => {
    if (call.method === 'DELETE') deleted = true;
    if (call.path === '/api/v1/projects/PT/work-item-types')
      return { json: deleted ? [CHANGE] : [CHANGE, RISK] };
    if (call.path === '/api/v1/projects/PT/fields')
      return { json: [{ ...CUSTOMER, inUse: !deleted }] };
    return undefined;
  });
  await renderApp(page(), '/projekte/PT/einstellungen');
  expect(await screen.findByRole('button', { name: 'Löschen: Kunde' })).toBeDisabled();
  await userEvent.click(await screen.findByRole('button', { name: 'Löschen: Risiko' }));
  await userEvent.click(await screen.findByRole('button', { name: 'Endgültig löschen' }));
  await waitFor(() => expect(screen.getByRole('button', { name: 'Löschen: Kunde' })).toBeEnabled());
});

test('Abschnitt „Workflows“ zeigt eigene Workflows änderbar und die Zuordnung je Typ', async () => {
  const { calls } = api();
  await renderApp(page(), '/projekte/PT/einstellungen');
  expect(await screen.findByRole('heading', { name: 'Workflows' })).toBeInTheDocument();
  expect(await screen.findByRole('button', { name: 'Bearbeiten: Eigener' })).toBeInTheDocument();
  expect(await screen.findByRole('table', { name: 'Workflow je Typ' })).toBeInTheDocument();
  expect(calls.some((c) => c.path.startsWith('/api/v1/admin'))).toBe(false);
});

test('Administrator ohne „Ansehen“ sieht den Abschnitt „Workflows“ nicht', async () => {
  const { calls } = api({}, (call) =>
    call.path.includes('/workflow') ? problem(404, 'project.notFound') : undefined,
  );
  await renderApp(page(), '/projekte/PT/einstellungen');
  expect(await screen.findByRole('button', { name: 'Bearbeiten: Kunde' })).toBeInTheDocument();
  await waitFor(() => expect(calls.some((c) => c.path.includes('/workflow'))).toBe(true));
  expect(screen.queryByRole('heading', { name: /Workflow/ })).toBeNull();
  expect(screen.queryByRole('alert')).toBeNull();
});

test('nur „Workflow ausrollen“: allein der Abschnitt „Workflows“, ohne Pfade der Verwaltung', async () => {
  const { calls } = api({
    project: { ...PROJECT, canAdminister: false, canDeployWorkflows: true },
  });
  await renderApp(page(), '/projekte/PT/einstellungen');
  expect(await screen.findByRole('button', { name: 'Bearbeiten: Eigener' })).toBeInTheDocument();
  expect(screen.queryByText('Dafür fehlt die Berechtigung.')).toBeNull();
  expect(screen.getAllByRole('heading', { level: 3 }).map((h) => h.textContent)).toEqual([
    'Workflows',
  ]);
  expect(calls.some((c) => /members|groups|agent-limit/.test(c.path))).toBe(false);
});

test('„Verwalten“ ohne „Workflow ausrollen“ zeigt Workflows nur lesend', async () => {
  api({ project: { ...PROJECT, canDeployWorkflows: false } });
  await renderApp(page(), '/projekte/PT/einstellungen');
  expect(await screen.findByText(/fehlt Ihnen .*„Workflow ausrollen“/)).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: /: Eigener$/ })).toBeNull();
  expect(screen.getByRole('button', { name: 'Bearbeiten: Kunde' })).toBeInTheDocument();
});

test('nach einer Änderung der Mitglieder gilt das neue Recht an Workflows ohne Neuladen', async () => {
  let isMember = false;
  // Administrator ohne „ansehen“: Die Workflows des Projekts gibt es für ihn erst als Mitglied.
  const { calls } = api({}, (call) => {
    if (call.method === 'POST' && call.path.endsWith('/members')) isMember = true;
    if (call.path === '/api/v1/projects/PT') {
      return { json: { ...PROJECT, canDeployWorkflows: isMember } };
    }
    return !isMember && call.path.includes('/PT/workflow')
      ? problem(404, 'project.notFound')
      : undefined;
  });
  await renderApp(page(), '/projekte/PT/einstellungen');
  await userEvent.selectOptions(await screen.findByLabelText('Gruppe'), 'g1');
  await userEvent.selectOptions(screen.getByLabelText('Rolle'), 'r1');
  expect(screen.queryByRole('heading', { name: 'Workflows' })).toBeNull();
  await userEvent.click(screen.getByRole('button', { name: 'Hinzufügen' }));
  expect(await screen.findByRole('button', { name: 'Bearbeiten: Eigener' })).toBeInTheDocument();
  expect(calls.filter((c) => c.path === '/api/v1/projects/PT')).toHaveLength(2);
});

test('wer sich das Verwalten selbst nimmt, sieht danach die Einstellungen nicht mehr', async () => {
  let isRemoved = false;
  api({}, (call) => {
    if (call.method === 'DELETE') isRemoved = true;
    if (!isRemoved || call.method !== 'GET') return undefined;
    if (call.path === '/api/v1/projects/PT') {
      return { json: { ...PROJECT, canAdminister: false, canDeployWorkflows: false } };
    }
    return call.path.endsWith('/members') ? problem(403, 'auth.forbidden') : undefined;
  });
  await renderApp(page(), '/projekte/PT/einstellungen');
  await userEvent.click(await screen.findByRole('button', { name: /^Entfernen/ }));
  expect(await screen.findByText('Dafür fehlt die Berechtigung.')).toBeInTheDocument();
  expect(screen.queryByRole('alert')).toBeNull();
  expect(screen.queryByRole('heading', { level: 3 })).toBeNull();
});

const TOKENS = '/api/v1/projects/PT/tokens';

test('Tokens im Projekt: sperren und freigeben, mit Hinweis auf Suchen und Reichweite', async () => {
  let isBlocked = false;
  const { calls } = api({}, (call) => {
    if (call.path === `${TOKENS}/k1/block`) isBlocked = call.method === 'PUT';
    return call.path === TOKENS ? { json: [usedToken({ isBlocked })] } : undefined;
  });
  await renderApp(page(), '/projekte/PT/einstellungen');
  const user = userEvent.setup();
  const section = await screen.findByRole('region', { name: 'Zugangstokens in diesem Projekt' });
  expect(section).toHaveTextContent('Auch reine Suchen zählen');
  expect(section).toHaveTextContent('nur für dieses Projekt');
  const block = await within(section).findByRole('button', {
    name: 'Sperren: Nachtlauf (Ada Lovelace), angelegt am 20.12.2026, 10:30:15',
  });
  await user.click(block);
  expect(await within(section).findByText('„Nachtlauf“ ist hier gesperrt.')).toBeInTheDocument();
  const allow = await within(section).findByRole('button', {
    name: 'Freigeben: Nachtlauf (Ada Lovelace), angelegt am 20.12.2026, 10:30:15',
  });
  expect(allow).toHaveFocus();
  await user.click(allow);
  expect(await within(section).findByText('„Nachtlauf“ ist hier freigegeben.')).toBeInTheDocument();
  expect(calls.filter((c) => c.path.endsWith('/block')).map((c) => c.method)).toEqual([
    'PUT',
    'DELETE',
  ]);
});

test('Tokens im Projekt: leer, und ein Fehler lässt die übrigen Einstellungen stehen', async () => {
  let fails = false;
  api({}, (call) => (call.path === TOKENS && fails ? problem(500, 'server.error') : undefined));
  const { unmount } = await renderApp(page(), '/projekte/PT/einstellungen');
  expect(await screen.findByText(/hat noch kein Zugangstoken/)).toBeInTheDocument();
  unmount();
  fails = true;
  await renderApp(page(), '/projekte/PT/einstellungen');
  const section = await screen.findByRole('region', { name: 'Zugangstokens in diesem Projekt' });
  expect(await within(section).findByRole('alert')).toHaveTextContent('Fehler');
  expect(within(section).queryByText(/hat noch kein Zugangstoken/)).toBeNull();
  expect(screen.getByRole('button', { name: 'Agentengrenze speichern' })).toBeEnabled();
});

test('Tokens im Projekt: scheitert das Sperren, bleibt der Stand und der Fehler steht dort', async () => {
  api({}, (call) => {
    if (call.method === 'PUT' && call.path.endsWith('/block'))
      return problem(404, 'token.notFound');
    return call.path === TOKENS ? { json: [usedToken({})] } : undefined;
  });
  await renderApp(page(), '/projekte/PT/einstellungen');
  const section = await screen.findByRole('region', { name: 'Zugangstokens in diesem Projekt' });
  await userEvent.setup().click(await within(section).findByRole('button', { name: /^Sperren/ }));
  expect(await within(section).findByRole('alert')).toHaveTextContent('nicht gefunden');
  expect(within(section).queryByText(/ist hier gesperrt/)).toBeNull();
});

test('Tokens im Projekt: Stand und Anlagedatum; gleichnamige haben verschiedene Knöpfe', async () => {
  const twin = usedToken({ id: 'k2', createdAt: '2026-12-20T09:30:40Z', valid: false });
  api({}, (call) => (call.path === TOKENS ? { json: [usedToken({}), twin] } : undefined));
  await renderApp(page(), '/projekte/PT/einstellungen');
  const section = await screen.findByRole('region', { name: 'Zugangstokens in diesem Projekt' });
  const [first, second] = await within(section).findAllByRole('listitem');
  expect(first).toHaveTextContent('Angelegt20.12.2026, 10:30:15');
  expect(first).toHaveTextContent('Standgültig, nicht gesperrt');
  expect(second).toHaveTextContent('Standabgelaufen oder widerrufen, nicht gesperrt');
  const names = within(section)
    .getAllByRole('button')
    .map((b) => b.getAttribute('aria-label'));
  expect(new Set(names).size).toBe(2);
  expect(section).not.toHaveTextContent('Darunter können');
});

test('Tokens im Projekt: „Neu laden“ gibt den Fokus an die Überschrift', async () => {
  let fails = true;
  api({}, (call) => (call.path === TOKENS && fails ? problem(500, 'server.error') : undefined));
  await renderApp(page(), '/projekte/PT/einstellungen');
  const section = await screen.findByRole('region', { name: 'Zugangstokens in diesem Projekt' });
  fails = false;
  await userEvent.setup().click(await within(section).findByRole('button', { name: 'Neu laden' }));
  expect(await within(section).findByText(/hat noch kein Zugangstoken/)).toBeInTheDocument();
  expect(
    within(section).getByRole('heading', { name: 'Zugangstokens in diesem Projekt' }),
  ).toHaveFocus();
});
