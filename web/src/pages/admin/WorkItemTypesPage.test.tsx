import { screen } from '@testing-library/react';
import { afterEach, expect, test, vi } from 'vitest';
import { mockFetch } from '../../test/mockFetch';
import { renderApp } from '../../test/renderApp';
import { CHANGE, PHASE } from '../../test/workItemTypes';
import { WorkItemTypesPage } from './WorkItemTypesPage';

afterEach(() => vi.unstubAllGlobals());

test('Seite „Typen“ verwaltet die globalen Typen', async () => {
  const { calls } = mockFetch(() => ({ json: [CHANGE, PHASE] }));
  await renderApp(<WorkItemTypesPage />, '/verwaltung/typen', false);
  expect(screen.getByRole('heading', { name: 'Typen' })).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Zurück zum Konto' })).toHaveAttribute('href', '/konto');
  expect(await screen.findByRole('table', { name: 'Feste Typen' })).toBeInTheDocument();
  expect(calls.map((c) => c.path)).toEqual(['/api/v1/admin/work-item-types']);
});
