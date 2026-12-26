import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { ApiError, apiFetch, apiQuery, onSessionRequired } from './client';
import { Decimal } from './decimal';
import { mockFetch, problem } from '../test/mockFetch';

function clearCookies(): void {
  document.cookie = 'XSRF-TOKEN=; Max-Age=0; path=/';
}

beforeEach(clearCookies);
afterEach(() => {
  clearCookies();
  vi.unstubAllGlobals();
});

test('apiFetch sends xsrf header on post', async () => {
  document.cookie = 'XSRF-TOKEN=abc123; path=/';
  const { calls } = mockFetch(() => ({ status: 204 }));
  await apiFetch('POST', '/api/v1/session', { login: 'ada' });
  expect(calls).toHaveLength(1);
  expect(calls[0]?.headers['X-XSRF-TOKEN']).toBe('abc123');
  expect(calls[0]?.body).toEqual({ login: 'ada' });
});

test('apiFetch sendet bei GET keine xsrf-Kopfzeile', async () => {
  document.cookie = 'XSRF-TOKEN=abc123; path=/';
  const { calls } = mockFetch(() => ({ json: { ok: true } }));
  await expect(apiFetch('GET', '/api/v1/session')).resolves.toEqual({ ok: true });
  expect(calls[0]?.headers['X-XSRF-TOKEN']).toBeUndefined();
});

test('apiFetch holt bei fehlendem Cookie zuerst GET /api/v1/session', async () => {
  const { calls } = mockFetch((call) => {
    if (call.method === 'GET') {
      document.cookie = 'XSRF-TOKEN=frisch; path=/';
      return problem(401, 'auth.required');
    }
    return { status: 204 };
  });
  await apiFetch('DELETE', '/api/v1/session');
  expect(calls.map((c) => `${c.method} ${c.path}`)).toEqual([
    'GET /api/v1/session',
    'DELETE /api/v1/session',
  ]);
  expect(calls[1]?.headers['X-XSRF-TOKEN']).toBe('frisch');
});

test('apiFetch maps problem json to ApiError key', async () => {
  mockFetch(() => problem(409, 'user.loginTaken'));
  const error = await apiFetch('GET', '/api/v1/x').catch((e: unknown) => e);
  expect(error).toBeInstanceOf(ApiError);
  expect(error).toMatchObject({ status: 409, key: 'user.loginTaken' });
});

test('apiFetch meldet eine Antwort ohne problem json als client.unknown', async () => {
  vi.stubGlobal(
    'fetch',
    vi.fn(() => Promise.resolve(new Response('<html>', { status: 502 }))),
  );
  await expect(apiFetch('GET', '/api/v1/x')).rejects.toMatchObject({
    status: 502,
    key: 'client.unknown',
  });
});

test('apiFetch wiederholt einmal mit neuem Token, wenn CSRF mit 403 abgelehnt wird', async () => {
  document.cookie = 'XSRF-TOKEN=alt; path=/';
  let posts = 0;
  const { calls } = mockFetch((call) => {
    if (call.method === 'GET') {
      document.cookie = 'XSRF-TOKEN=neu; path=/';
      return { json: {} };
    }
    posts += 1;
    return posts === 1 ? problem(403, 'auth.forbidden') : { status: 204 };
  });
  await apiFetch('POST', '/api/v1/x', {});
  expect(calls.map((c) => c.method)).toEqual(['POST', 'GET', 'POST']);
  expect(calls[2]?.headers['X-XSRF-TOKEN']).toBe('neu');
});

test('apiFetch wiederholt nicht, wenn das Token nach erneutem Holen unverändert ist (echtes 403)', async () => {
  document.cookie = 'XSRF-TOKEN=gleich; path=/';
  const { calls } = mockFetch((call) => {
    if (call.method === 'GET') {
      document.cookie = 'XSRF-TOKEN=gleich; path=/';
      return { json: {} };
    }
    return problem(403, 'auth.forbidden');
  });
  await expect(apiFetch('POST', '/api/v1/x', {})).rejects.toMatchObject({
    status: 403,
    key: 'auth.forbidden',
  });
  expect(calls.filter((c) => c.method === 'POST')).toHaveLength(1);
});

test('apiFetch wiederholt nach fehlendem Cookie nicht, wenn das frische Token schon gesendet wurde', async () => {
  const { calls } = mockFetch((call) => {
    if (call.method === 'GET') {
      document.cookie = 'XSRF-TOKEN=frisch; path=/';
      return { json: {} };
    }
    return problem(403, 'auth.forbidden');
  });
  await expect(apiFetch('POST', '/api/v1/x', {})).rejects.toMatchObject({ status: 403 });
  expect(calls.filter((c) => c.method === 'POST')).toHaveLength(1);
});

test('onSessionRequired meldet 401 auth.required, nicht andere Fehler, und lässt sich abmelden', async () => {
  const listener = vi.fn();
  const unsubscribe = onSessionRequired(listener);
  mockFetch((call) =>
    call.path === '/required' ? problem(401, 'auth.required') : problem(401, 'auth.invalid'),
  );
  await expect(apiFetch('GET', '/invalid')).rejects.toBeInstanceOf(ApiError);
  expect(listener).not.toHaveBeenCalled();
  await expect(apiFetch('GET', '/required')).rejects.toMatchObject({ status: 401 });
  expect(listener).toHaveBeenCalledTimes(1);
  unsubscribe();
  await expect(apiFetch('GET', '/required')).rejects.toMatchObject({ status: 401 });
  expect(listener).toHaveBeenCalledTimes(1);
});

test('lebt die Sitzung nach 401 weiter, wird nur eine Abfrage wiederholt, mit dem neuen CSRF-Token', async () => {
  document.cookie = 'XSRF-TOKEN=alt; path=/';
  const unsubscribe = onSessionRequired(() => {
    document.cookie = 'XSRF-TOKEN=neu; path=/';
    return Promise.resolve(true);
  });
  const { calls } = mockFetch((call) =>
    call.headers['X-XSRF-TOKEN'] === 'neu' ? { json: { rows: [] } } : problem(401, 'auth.required'),
  );
  await expect(apiQuery('/query', { count: true })).resolves.toEqual({ rows: [] });
  expect(calls.map((c) => [c.method, c.body])).toEqual([
    ['POST', { count: true }],
    ['POST', { count: true }],
  ]);
  document.cookie = 'XSRF-TOKEN=alt; path=/';
  await expect(apiFetch('POST', '/x', {})).rejects.toMatchObject({
    status: 401,
    key: 'client.notSaved',
  });
  expect(calls).toHaveLength(3);
  unsubscribe();
});

test('ist die Sitzung zu Ende, behält auch eine Abfrage ihr 401 und wird nicht wiederholt', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  const unsubscribe = onSessionRequired(() => Promise.resolve(false));
  const { calls } = mockFetch(() => problem(401, 'auth.required'));
  await expect(apiQuery('/query', {})).rejects.toMatchObject({ key: 'auth.required' });
  await expect(apiFetch('PUT', '/x', {})).rejects.toMatchObject({ key: 'auth.required' });
  expect(calls).toHaveLength(2);
  unsubscribe();
});

test('If-Match und Dezimalzahlen gehen unverändert hinaus', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  const { fetch } = mockFetch(() => ({ json: {} }));
  const body = { min: new Decimal('0.30000000000000001'), list: [new Decimal('-7')], x: undefined };
  await apiFetch('PATCH', '/api/v1/x', body, '"3"');
  const init = fetch.mock.calls[0]?.[1] as RequestInit;
  expect(init.headers).toMatchObject({ 'If-Match': '"3"' });
  expect(init.body).toBe('{"min":0.30000000000000001,"list":[-7]}');
});

test('apiFetch gibt mit dem Fehler alle Angaben aus problem json weiter', async () => {
  const violations = [{ rule: 'no_end_status' }];
  mockFetch(() => ({ status: 400, json: { key: 'workflow.modelInvalid', violations } }));
  const error = await apiFetch('GET', '/api/v1/x').catch((e: unknown) => e);
  expect(error).toMatchObject({ key: 'workflow.modelInvalid', problem: { violations } });
});
