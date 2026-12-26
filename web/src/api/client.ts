import { toJson } from './decimal';
import { NOT_SAVED_KEY, UNKNOWN_ERROR_KEY } from './errorKeys';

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

/** Prüft, ob die Sitzung noch lebt; `true` heißt: dasselbe Konto ist weiter angemeldet. */
type SessionRequiredListener = () => Promise<boolean> | void;

const sessionRequiredListeners = new Set<SessionRequiredListener>();

/**
 * Meldet jede Antwort 401 `auth.required` (Sitzung abgelaufen, Konto gesperrt, Passwort über Link gesetzt).
 * Der `SessionProvider` meldet sich hier an und prüft daraufhin die Sitzung; gibt die Abmeldung zurück. Die Frage nach der
 * Sitzung selbst meldet nie etwas: Ihr 401 ist eine Antwort und kein Fehler, und die Prüfung löste sich sonst selbst aus.
 */
export function onSessionRequired(listener: SessionRequiredListener): () => void {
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

/** Meldet das 401 allen und wartet auf ihre Prüfung. */
async function sessionLivesOn(): Promise<boolean> {
  const checks = await Promise.all([...sessionRequiredListeners].map((listener) => listener()));
  return checks.includes(true);
}

/** Sendet mit CSRF-Token und wiederholt einmal, wenn es veraltet war. */
async function sendWithCsrf(
  method: HttpMethod,
  path: string,
  body: unknown,
  ifMatch?: string,
): Promise<Response> {
  const sent = readCookie('XSRF-TOKEN') ?? (await fetchToken());
  const response = await send(method, path, body, sent, ifMatch);
  if (response.status !== 403 || (await toError(response.clone())).key !== 'auth.forbidden') {
    return response;
  }
  // Nur wiederholen, wenn das Token veraltet war; ein echtes 403 wird nie noch einmal gesendet.
  const fresh = await fetchToken();
  if (fresh === undefined || fresh === sent) return response;
  return send(method, path, body, fresh, ifMatch);
}

async function request<T>(
  method: HttpMethod,
  path: string,
  body: unknown,
  ifMatch: string | undefined,
  onlyReads: boolean,
): Promise<T> {
  const attempt = () =>
    method === 'GET' ? send(method, path, body) : sendWithCsrf(method, path, body, ifMatch);
  let response = await attempt();
  if (!response.ok) {
    const error = await toError(response);
    const isSessionQuery = method === 'GET' && path === SESSION_PATH;
    if (error.status !== 401 || error.key !== 'auth.required' || isSessionQuery) throw error;
    if (!(await sessionLivesOn())) throw error;
    if (!onlyReads) throw new ApiError(error.status, NOT_SAVED_KEY, error.problem);
    response = await attempt();
    if (!response.ok) throw await toError(response);
  }
  if (response.status === 204) return undefined as T;
  return (await response.json()) as T;
}

/**
 * Ruft die API auf. Bei nicht-GET geht das CSRF-Token aus dem Cookie `XSRF-TOKEN` in `X-XSRF-TOKEN`;
 * fehlt das Cookie (nach Anmeldung und Abmeldung löscht der Server es), wird es zuerst per `GET /api/v1/session`
 * geholt. Lehnt der Server mit 403 `auth.forbidden` ab, wird einmal mit frischem Token wiederholt, aber nur, wenn sich das Token nach erneutem Holen geändert hat.
 * Nach 401 `auth.required` prüft der `SessionProvider` die Sitzung. Lebt sie weiter (etwa neben dem eigenen Passwortwechsel), wird ein GET
 * einmal wiederholt; Schreiben nie, denn ob es wiederholt werden soll, entscheidet der Mensch: Es scheitert mit [NOT_SAVED_KEY].
 * `ifMatch` ist das `ETag` des Stands, auf dem die Änderung beruht.
 */
export function apiFetch<T>(
  method: HttpMethod,
  path: string,
  body?: unknown,
  ifMatch?: string,
): Promise<T> {
  return request(method, path, body, ifMatch, method === 'GET');
}

/** Ein POST, der nur liest (Abfragen mit Filter im Körper); wird nach einem 401 wie ein GET wiederholt. */
export function apiQuery<T>(path: string, body: unknown): Promise<T> {
  return request('POST', path, body, undefined, true);
}
