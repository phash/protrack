import { screen, waitFor } from '@testing-library/react';
import { afterEach, expect, test, vi } from 'vitest';
import { mockFetch } from '../../test/mockFetch';
import { renderApp } from '../../test/renderApp';
import { DELIVERY } from '../../test/workflows';
import { WorkflowsPage } from './WorkflowsPage';

afterEach(() => vi.unstubAllGlobals());

test('Seite „Workflows“ verwaltet die globalen Workflows', async () => {
  const { calls } = mockFetch((call) => ({
    json: call.path.endsWith('/workflows') ? [DELIVERY] : [],
  }));
  await renderApp(<WorkflowsPage />, '/verwaltung/workflows', false);
  expect(screen.getByRole('heading', { name: 'Workflows' })).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Zurück zum Konto' })).toHaveAttribute('href', '/konto');
  expect(await screen.findByRole('rowheader', { name: /Lieferung/ })).toBeInTheDocument();
  await waitFor(() =>
    expect(calls.map((c) => c.path).sort()).toEqual([
      '/api/v1/admin/work-item-types',
      '/api/v1/admin/workflow-bindings',
      '/api/v1/admin/workflows',
    ]),
  );
});
