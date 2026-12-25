import { vi, type Mock } from 'vitest';

export interface MockReply {
  status?: number;
  json?: unknown;
}

export interface MockCall {
  method: string;
  path: string;
  body: unknown;
  headers: Record<string, string>;
}

/** Ersetzt `fetch` durch einen Mock; `reply` bekommt jede Anfrage und liefert die Antwort, bei Bedarf später. */
export function mockFetch(reply: (call: MockCall) => MockReply | Promise<MockReply>): {
  fetch: Mock;
  calls: MockCall[];
} {
  const calls: MockCall[] = [];
  const fn = vi.fn(async (input: RequestInfo | URL, init?: RequestInit) => {
    const call: MockCall = {
      method: init?.method ?? 'GET',
      path: String(input),
      body: typeof init?.body === 'string' ? JSON.parse(init.body) : undefined,
      headers: (init?.headers ?? {}) as Record<string, string>,
    };
    calls.push(call);
    const { status = 200, json } = await reply(call);
    const hasBody = json !== undefined && status !== 204;
    return new Response(hasBody ? JSON.stringify(json) : null, {
      status,
      headers: hasBody
        ? { 'Content-Type': status >= 400 ? 'application/problem+json' : 'application/json' }
        : {},
    });
  });
  vi.stubGlobal('fetch', fn);
  return { fetch: fn, calls };
}

export function problem(status: number, key: string): MockReply {
  return { status, json: { type: 'about:blank', title: 'x', status, key } };
}
