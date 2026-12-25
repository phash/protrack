import { screen, waitFor } from '@testing-library/react';
import { afterEach, expect, test, vi } from 'vitest';
import { mockFetch } from '../../test/mockFetch';
import { renderApp } from '../../test/renderApp';
import { NOTE } from '../../test/fields';
import { FieldsPage } from './FieldsPage';

afterEach(() => vi.unstubAllGlobals());

test('Seite „Felder“ verwaltet die globalen Felder', async () => {
  const { calls } = mockFetch((call) => ({ json: call.path.endsWith('/fields') ? [NOTE] : [] }));
  await renderApp(<FieldsPage />, '/verwaltung/felder', false);
  expect(screen.getByRole('heading', { name: 'Felder' })).toBeInTheDocument();
  expect(screen.getByRole('link', { name: 'Zurück zum Konto' })).toHaveAttribute('href', '/konto');
  expect(await screen.findByRole('rowheader', { name: /Notiz/ })).toBeInTheDocument();
  await waitFor(() =>
    expect(calls.map((c) => c.path).sort()).toEqual([
      '/api/v1/admin/fields',
      '/api/v1/admin/work-item-types',
    ]),
  );
});
