import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { ApiError, apiFetch } from './client';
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
