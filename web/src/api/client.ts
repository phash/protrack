import { toJson } from './decimal';
import { UNKNOWN_ERROR_KEY } from './errorKeys';

export type HttpMethod = 'GET' | 'POST' | 'PUT' | 'PATCH' | 'DELETE';

/** Fehler der API: HTTP-Status und Katalogschlüssel aus `problem+json`. */
export class ApiError extends Error {
  readonly status: number;
  readonly key: string;
  /** Alle Angaben der Antwort, zum Beispiel `violations`; leer ohne `problem+json`. */
  readonly problem: Readonly<Record<string, unknown>>;

  constructor(status: number, key: string, problem: Record<string, unknown> = {}) {
    super(`${status} ${key}`);
    this.name = 'ApiError';
    this.status = status;
    this.key = key;
    this.problem = problem;
  }
}

const SESSION_PATH = '/api/v1/session';

const sessionRequiredListeners = new Set<() => void>();

/**
 * Meldet jede Antwort 401 `auth.required` (Sitzung abgelaufen, Konto gesperrt, Passwort über Link gesetzt).
 * Der `SessionProvider` meldet sich hier an und vergisst daraufhin das Konto; gibt die Abmeldung zurück.
 */
export function onSessionRequired(listener: () => void): () => void {
  sessionRequiredListeners.add(listener);
  return () => {
    sessionRequiredListeners.delete(listener);
  };
}

function readCookie(name: string): string | undefined {
  const prefix = `${name}=`;
  const entry = document.cookie.split('; ').find((part) => part.startsWith(prefix));
  return entry === undefined ? undefined : decodeURIComponent(entry.slice(prefix.length));
}

async function send(
  method: HttpMethod,
  path: string,
  body: unknown,
  token?: string,
  ifMatch?: string,
): Promise<Response> {
  const headers: Record<string, string> = { Accept: 'application/json' };
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (token !== undefined) headers['X-XSRF-TOKEN'] = token;
  if (ifMatch !== undefined) headers['If-Match'] = ifMatch;
  try {
    return await fetch(path, {
      method,
      headers,
      credentials: 'same-origin',
      body: body === undefined ? undefined : toJson(body),
    });
  } catch {
    throw new ApiError(0, UNKNOWN_ERROR_KEY);
  }
}

/** Ein GET auf die Sitzung lässt den Server das Cookie `XSRF-TOKEN` setzen (auch bei 401). */
async function fetchToken(): Promise<string | undefined> {
  await send('GET', SESSION_PATH, undefined).catch(() => undefined);
  return readCookie('XSRF-TOKEN');
}

async function toError(response: Response): Promise<ApiError> {
  const body: unknown = await response.json().catch(() => undefined);
  const problem = typeof body === 'object' && body !== null ? { ...body } : {};
  const key = 'key' in problem && typeof problem.key === 'string' ? problem.key : UNKNOWN_ERROR_KEY;
  return new ApiError(response.status, key, problem);
}

/**
 * Ruft die API auf. Bei nicht-GET geht das CSRF-Token aus dem Cookie `XSRF-TOKEN` in `X-XSRF-TOKEN`;
 * fehlt das Cookie (nach Anmeldung und Abmeldung löscht der Server es), wird es zuerst per `GET /api/v1/session`
 * geholt. Lehnt der Server mit 403 `auth.forbidden` ab, wird einmal mit frischem Token wiederholt, aber nur, wenn sich das Token nach erneutem Holen geändert hat.
 * `ifMatch` ist das `ETag` des Stands, auf dem die Änderung beruht.
 */
export async function apiFetch<T>(
  method: HttpMethod,
  path: string,
  body?: unknown,
  ifMatch?: string,
): Promise<T> {
  let response: Response;
  if (method === 'GET') {
    response = await send(method, path, body);
  } else {
    const sent = readCookie('XSRF-TOKEN') ?? (await fetchToken());
    response = await send(method, path, body, sent, ifMatch);
    if (response.status === 403 && (await toError(response.clone())).key === 'auth.forbidden') {
      // Nur wiederholen, wenn das Token veraltet war; ein echtes 403 wird nie noch einmal gesendet.
      const fresh = await fetchToken();
      if (fresh !== undefined && fresh !== sent) {
        response = await send(method, path, body, fresh, ifMatch);
      }
    }
  }
  if (!response.ok) {
    const error = await toError(response);
    if (error.status === 401 && error.key === 'auth.required') {
      sessionRequiredListeners.forEach((listener) => listener());
    }
    throw error;
  }
  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}
