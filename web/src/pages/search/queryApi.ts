import { apiFetch, apiQuery } from '../../api/client';
import type { Filter } from './queryUrl';

export interface QueryOption {
  id: string;
  name: string;
  archived: boolean;
  /** Nur bei `status`. */
  category: string | null;
  workflow: string | null;
  /** Projekt eines projekteigenen Typs oder Status; null: global. */
  project: string | null;
}

export interface QueryField {
  field: string;
  /** Nur bei freien Feldern. */
  name: string | null;
  dataType: string;
  ops: string[];
  options: QueryOption[];
}

export interface Person {
  id: string;
  displayName: string;
}

export interface SearchRow {
  id: string;
  projectKey: string;
  number: number;
  title: string;
  type: { id: string; name: string };
  parent: { id: string; number: number } | null;
  status: { id: string; name: string; category: string };
  priority: number | null;
  owner: Person | null;
}

export interface SearchCount {
  value: number;
  /** Es sind mehr als [value]. */
  more: boolean;
}

export interface SearchPageResult {
  rows: SearchRow[];
  /** null: letzte Seite. */
  next: string | null;
  count: SearchCount | null;
}

/** So viele Konten liefert `query-people` höchstens. */
export const MAX_PEOPLE = 50;

/** Der Server führt je Konto 3 Abfragen zugleich aus; ein Platz bleibt für ein zweites Fenster. */
export const MAX_RUNNING = 2;

let running = 0;
const waiting: (() => void)[] = [];

function startNext(): void {
  while (running < MAX_RUNNING) {
    const start = waiting.shift();
    if (start === undefined) return;
    start();
  }
}

/**
 * Sendet, sobald ein Platz frei ist. Ein Abbruch verwirft eine wartende Anfrage ganz. Eine schon gesendete trennt er nicht: Der
 * Server rechnete trotzdem weiter und hielte ihren Platz, die nächste Anfrage liefe dann in ein 429. Der Aufrufer ist sofort
 * frei, der Platz erst mit der Antwort.
 */
function enqueue<T>(send: () => Promise<T>, signal: AbortSignal): Promise<T> {
  return new Promise<T>((resolve, reject) => {
    const aborted = (): void => reject(new DOMException('aborted', 'AbortError'));
    if (signal.aborted) return aborted();
    const start = (): void => {
      running += 1;
      // Wirft `send` selbst, muss der Platz ebenso frei werden.
      void Promise.resolve()
        .then(send)
        .then(resolve, reject)
        .finally(() => {
          running -= 1;
          startNext();
        });
    };
    signal.addEventListener('abort', () => {
      const place = waiting.indexOf(start);
      if (place !== -1) waiting.splice(place, 1);
      aborted();
    });
    waiting.push(start);
    startNext();
  });
}

export interface QueryApi {
  fields(signal: AbortSignal): Promise<QueryField[]>;
  people(text: string, signal: AbortSignal): Promise<Person[]>;
  search(
    filter: Filter,
    page: { after?: string; count?: boolean },
    signal: AbortSignal,
  ): Promise<SearchPageResult>;
}

/** Aufrufe der Abfragen in einem Projekt oder, bei null, über alle sichtbaren Projekte. */
export function queryApi(projectKey: string | null): QueryApi {
  const project = projectKey === null ? '' : `/projects/${encodeURIComponent(projectKey)}`;
  const base = `/api/v1${project}/work-items`;
  return {
    fields: (signal) => enqueue(() => apiFetch('GET', `${base}/query-fields`), signal),
    people: (text, signal) =>
      enqueue(
        () => apiFetch('GET', `${base}/query-people?text=${encodeURIComponent(text)}`),
        signal,
      ),
    search: (filter, page, signal) =>
      enqueue(() => apiQuery(`${base}/query`, { ...filter, ...page }), signal),
  };
}

/** Ein Ticket über Projektschlüssel und Nummer; zählt nicht zu den Abfragen. */
export const findTicket = (
  projectKey: string,
  number: string,
): Promise<{ id: string; number: number; title: string }> =>
  apiFetch('GET', `/api/v1/projects/${encodeURIComponent(projectKey)}/work-items/${number}`);
