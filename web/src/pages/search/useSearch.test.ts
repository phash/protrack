import { act, renderHook } from '@testing-library/react';
import { expect, test } from 'vitest';
import { ticket } from '../../test/query';
import type { QueryApi, SearchPageResult } from './queryApi';
import { useSearch } from './useSearch';

test('eine Seite, die nach Beginn einer neuen Suche ankommt, ändert nichts', async () => {
  // Anders als `queryApi` beachtet diese Schnittstelle den Abbruch nicht; der Schutz muss hier liegen.
  const open: ((page: SearchPageResult) => void)[] = [];
  const api = {
    search: () => new Promise<SearchPageResult>((resolve) => open.push(resolve)),
  } as unknown as QueryApi;
  const learned: number[] = [];
  const onRows = (rows: { number: number }[]) => void learned.push(...rows.map((r) => r.number));
  const filter = {};
  const { result, rerender } = renderHook(({ run }) => useSearch(api, filter, run, onRows), {
    initialProps: { run: 'a' },
  });
  const answer = (i: number, number: number, next: string | null) =>
    act(async () => open[i]?.({ rows: [ticket(number)], next, count: null }));
  await answer(0, 1, 'c');
  act(() => result.current.loadMore());
  rerender({ run: 'b' });
  await answer(1, 2, null);
  expect(result.current.isSearching).toBe(true);
  await answer(2, 3, null);
  expect(result.current.results?.rows.map((row) => row.number)).toEqual([3]);
  expect(learned).toEqual([1, 3]);
});
