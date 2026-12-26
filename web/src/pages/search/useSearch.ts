import { useEffect, useRef, useState } from 'react';
import type { QueryApi, SearchCount, SearchRow } from './queryApi';
import type { Filter } from './queryUrl';

interface Results {
  run: string;
  rows: SearchRow[];
  next: string | null;
  count: SearchCount | null;
  /** Fehler der ersten Seite; dann gibt es keine Zeilen. */
  error?: unknown;
  isLoadingMore: boolean;
  moreError?: unknown;
}

export interface Search {
  /** null: nichts gesucht oder noch keine Antwort. */
  results: Results | null;
  isSearching: boolean;
  loadMore(): void;
}

/** Hängt eine Seite an; ein Ticket, das inzwischen nach hinten gewandert ist, steht dann nicht doppelt da. */
function append(old: SearchRow[], added: SearchRow[]): SearchRow[] {
  const rows = new Map(old.map((row) => [row.id, row]));
  for (const row of added) rows.set(row.id, row);
  return [...rows.values()];
}

/**
 * Sucht mit [filter] für jeden neuen Wert von [run]; bei null gar nicht. Nur die Antwort auf den letzten Lauf zählt, auch beim
 * Nachladen. [onRows] bekommt jede geladene Seite.
 */
export function useSearch(
  api: QueryApi,
  filter: Filter | null,
  run: string,
  onRows: (rows: SearchRow[]) => void,
): Search {
  const [results, setResults] = useState<Results | null>(null);
  const controller = useRef<AbortController | null>(null);

  useEffect(() => {
    if (filter === null) return;
    const current = new AbortController();
    controller.current = current;
    api
      .search(filter, { count: true }, current.signal)
      .then((page) => {
        if (current.signal.aborted) return;
        onRows(page.rows);
        setResults({ ...page, run, isLoadingMore: false });
      })
      .catch((error: unknown) => {
        if (current.signal.aborted) return;
        setResults({ run, rows: [], next: null, count: null, error, isLoadingMore: false });
      });
    return () => current.abort();
  }, [api, filter, run, onRows]);

  const shown = filter !== null && results?.run === run ? results : null;

  function loadMore(): void {
    const current = controller.current;
    if (filter === null || current === null) return;
    if (shown === null || shown.next === null || shown.isLoadingMore) return;
    setResults({ ...shown, isLoadingMore: true, moreError: undefined });
    api
      .search(filter, { after: shown.next }, current.signal)
      .then((page) => {
        if (current.signal.aborted) return;
        onRows(page.rows);
        setResults({
          ...shown,
          rows: append(shown.rows, page.rows),
          next: page.next,
          isLoadingMore: false,
          moreError: undefined,
        });
      })
      .catch((moreError: unknown) => {
        if (!current.signal.aborted) setResults({ ...shown, isLoadingMore: false, moreError });
      });
  }

  return { results: shown, isSearching: filter !== null && shown === null, loadMore };
}
