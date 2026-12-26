import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { onSessionRequired } from '../../api/client';
import { mockFetch, problem, type MockReply } from '../../test/mockFetch';
import { MAX_RUNNING, queryApi } from './queryApi';

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

const never = new AbortController().signal;

/** Antworten, die der Test einzeln freigibt. */
function held() {
  const open: ((reply: MockReply) => void)[] = [];
  const { calls } = mockFetch(() => new Promise<MockReply>((resolve) => open.push(resolve)));
  return { calls, answer: (i: number, json: unknown) => open[i]?.({ json }) };
}

test('Pfade je Projekt und über alle Projekte', async () => {
  const { calls } = mockFetch(() => ({ json: [] }));
  await queryApi(null).fields(never);
  await queryApi('PT').fields(never);
  await queryApi('PT').people('Ä b', never);
  await queryApi(null).search({ sort: [{ field: 'title' }] }, { count: true }, never);
  expect(calls.map((c) => `${c.method} ${c.path}`)).toEqual([
    'GET /api/v1/work-items/query-fields',
    'GET /api/v1/projects/PT/work-items/query-fields',
    'GET /api/v1/projects/PT/work-items/query-people?text=%C3%84%20b',
    'POST /api/v1/work-items/query',
  ]);
  expect(calls[3]?.body).toEqual({ sort: [{ field: 'title' }], count: true });
});

test('höchstens zwei Anfragen laufen zugleich, auch wenn eine abgebrochen ist', async () => {
  const { calls, answer } = held();
  const api = queryApi(null);
  const first = new AbortController();
  const a = api.people('a', first.signal);
  const b = api.people('b', never);
  const c = api.people('c', never);
  await vi.waitFor(() => expect(calls).toHaveLength(MAX_RUNNING));
  first.abort();
  await expect(a).rejects.toMatchObject({ name: 'AbortError' });
  // Der Server arbeitet an der abgebrochenen Anfrage weiter und hält ihren Platz.
  await new Promise((resolve) => setTimeout(resolve, 20));
  expect(calls).toHaveLength(MAX_RUNNING);
  answer(0, []);
  await vi.waitFor(() => expect(calls).toHaveLength(3));
  answer(1, [{ id: 'b' }]);
  answer(2, [{ id: 'c' }]);
  expect(await b).toEqual([{ id: 'b' }]);
  expect(await c).toEqual([{ id: 'c' }]);
});

test('eine wartende Anfrage geht nach dem Abbruch nie hinaus', async () => {
  const { calls, answer } = held();
  const api = queryApi(null);
  const running = [api.people('a', never), api.people('b', never)];
  const waiting = new AbortController();
  const dropped = api.people('c', waiting.signal);
  waiting.abort();
  await expect(dropped).rejects.toMatchObject({ name: 'AbortError' });
  await vi.waitFor(() => expect(calls).toHaveLength(2));
  answer(0, []);
  answer(1, []);
  await Promise.all(running);
  await new Promise((resolve) => setTimeout(resolve, 20));
  expect(calls).toHaveLength(2);
});

test('ein Text, der sich nicht in eine Adresse schreiben lässt, belegt keinen Platz', async () => {
  const { calls } = mockFetch(() => ({ json: [] }));
  const api = queryApi(null);
  for (let i = 0; i < MAX_RUNNING; i += 1) {
    await expect(api.people('\ud800', never)).rejects.toBeInstanceOf(URIError);
  }
  await expect(api.people('a', never)).resolves.toEqual([]);
  expect(calls).toHaveLength(1);
});

test('nach einem 401 bei lebender Sitzung sucht die Abfrage einmal neu', async () => {
  const unsubscribe = onSessionRequired(() => Promise.resolve(true));
  const page = { rows: [], next: null, count: null };
  let asked = 0;
  mockFetch(() => (++asked === 1 ? problem(401, 'auth.required') : { json: page }));
  await expect(queryApi('PT').search({}, {}, never)).resolves.toEqual(page);
  expect(asked).toBe(2);
  unsubscribe();
});
