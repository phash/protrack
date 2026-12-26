import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { Route, Routes } from 'react-router';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { mockFetch } from '../../test/mockFetch';
import { FIELDS } from '../../test/query';
import { renderApp } from '../../test/renderApp';
import type { Draft } from './filterModel';
import { SearchPage } from './SearchPage';

vi.mock('./FilterBuilder', async (original) => ({
  ...(await original<object>()),
  FilterBuilder: ({ draft }: { draft: Draft }) => {
    if (draft.text === 'krach') throw new Error('krach');
    return null;
  },
}));

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  vi.spyOn(console, 'error').mockImplementation(() => undefined);
});
afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

test('scheitert die Anzeige an einem Filter, lässt er sich verwerfen', async () => {
  mockFetch((call) => {
    if (call.path.endsWith('/query-fields')) return { json: FIELDS };
    return { json: { rows: [], next: null, count: { value: 0, more: false } } };
  });
  const filter = { where: { field: 'text', op: 'matches', value: 'krach' } };
  await renderApp(
    <Routes>
      <Route path="/suche" element={<SearchPage />} />
    </Routes>,
    `/suche#q=${encodeURIComponent(JSON.stringify(filter))}`,
    false,
  );
  expect(await screen.findByRole('alert')).toHaveTextContent('lässt sich nicht anzeigen');
  await userEvent.click(screen.getByRole('button', { name: 'Filter verwerfen' }));
  expect(await screen.findByRole('searchbox')).toHaveValue('');
  expect(screen.getByRole('heading', { name: 'Suche' })).toHaveFocus();
  await waitFor(() =>
    expect(screen.getByTestId('result-status')).toHaveTextContent('Keine Treffer.'),
  );
});
