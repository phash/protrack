import { screen } from '@testing-library/react';
import { afterEach, expect, test, vi } from 'vitest';
import { Route, Routes } from 'react-router';
import { mockFetch } from '../test/mockFetch';
import { renderApp } from '../test/renderApp';
import { ProjectsPage } from './ProjectsPage';

afterEach(() => vi.unstubAllGlobals());

const ADA = { id: 'u1', login: 'ada', displayName: 'Ada', isAdmin: false };
const project = (
  key: string,
  name: string,
  canAdminister: boolean,
  canDeployWorkflows = false,
) => ({
  id: key,
  key,
  name,
  timeZone: 'Europe/Berlin',
  permissionSchemeId: 'a',
  securitySchemeId: 'b',
  defaultLevelId: 'c',
  canAdminister,
  canDeployWorkflows,
});

test('listet sichtbare Projekte; Einstellungen nur mit einem Recht darin', async () => {
  const { calls } = mockFetch((call) =>
    call.path === '/api/v1/session'
      ? { json: ADA }
      : {
          json: [
            project('AA', 'Alpha', true),
            project('BB', 'Beta', false),
            project('CC', 'Gamma', false, true),
          ],
        },
  );
  await renderApp(
    <Routes>
      <Route path="/projekte" element={<ProjectsPage />} />
    </Routes>,
    '/projekte',
  );
  expect(await screen.findByText('Alpha')).toBeInTheDocument();
  expect(screen.getByText('Beta')).toBeInTheDocument();
  expect(calls.some((c) => c.path === '/api/v1/projects')).toBe(true);
  const links = screen.getAllByRole('link', { name: /Einstellungen/ });
  expect(links.map((link) => link.getAttribute('href'))).toEqual([
    '/projekte/AA/einstellungen',
    '/projekte/CC/einstellungen',
  ]);
});

test('zeigt einen Hinweis, wenn es keine Projekte gibt', async () => {
  mockFetch((call) => (call.path === '/api/v1/session' ? { json: ADA } : { json: [] }));
  await renderApp(
    <Routes>
      <Route path="/projekte" element={<ProjectsPage />} />
    </Routes>,
    '/projekte',
  );
  expect(await screen.findByText('Es gibt noch keine Projekte.')).toBeInTheDocument();
});

test('jedes sichtbare Projekt hat eine Suche', async () => {
  mockFetch((call) =>
    call.path === '/api/v1/session' ? { json: ADA } : { json: [project('BB', 'Beta', false)] },
  );
  await renderApp(
    <Routes>
      <Route path="/projekte" element={<ProjectsPage />} />
    </Routes>,
    '/projekte',
  );
  expect(await screen.findByRole('link', { name: 'Suche: Beta' })).toHaveAttribute(
    'href',
    '/projekte/BB/suche',
  );
});
