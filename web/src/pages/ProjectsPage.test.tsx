import { screen } from '@testing-library/react';
import { afterEach, expect, test, vi } from 'vitest';
import { Route, Routes } from 'react-router';
import { mockFetch } from '../test/mockFetch';
import { renderApp } from '../test/renderApp';
import { ProjectsPage } from './ProjectsPage';

afterEach(() => vi.unstubAllGlobals());

const ADA = { id: 'u1', login: 'ada', displayName: 'Ada', isAdmin: false };
const project = (key: string, name: string, canAdminister: boolean) => ({
  id: key,
  key,
  name,
  timeZone: 'Europe/Berlin',
  permissionSchemeId: 'a',
  securitySchemeId: 'b',
  defaultLevelId: 'c',
  canAdminister,
});

test('listet sichtbare Projekte; Einstellungen nur bei canAdminister', async () => {
  const { calls } = mockFetch((call) =>
    call.path === '/api/v1/session'
      ? { json: ADA }
      : { json: [project('AA', 'Alpha', true), project('BB', 'Beta', false)] },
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
  expect(links).toHaveLength(1);
  expect(links[0]).toHaveAttribute('href', '/projekte/AA/einstellungen');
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
