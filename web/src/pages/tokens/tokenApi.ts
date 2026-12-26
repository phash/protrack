import { ApiError, apiFetch } from '../../api/client';
import { UNKNOWN_ERROR_KEY } from '../../api/errorKeys';

export interface AccessToken {
  id: string;
  name: string;
  allProjects: boolean;
  /** null, wenn der Token für alle Projekte gilt. */
  projectIds: string[] | null;
  actions: string[];
  createdAt: string;
  expiresAt: string;
  revokedAt: string | null;
}

/** Ein Token, der in einem Projekt gelesen oder geschrieben hat, aus der Sicht des Projekts. */
export interface UsedToken {
  id: string;
  name: string;
  user: { id: string; displayName: string };
  lastUsedAt: string;
  isBlocked: boolean;
}

export interface NewToken {
  name: string;
  allProjects?: true;
  projectIds?: string[];
  actions: string[];
  validDays: number;
}

export interface ProjectRef {
  id: string;
  key: string;
  name: string;
}

export const OWN_TOKENS = '/api/v1/tokens';

/** So viele Tokens liefert der Server je Liste höchstens; weitere Seiten gibt es nicht. */
export const MAX_LISTED = 100;

export function splitTokens(
  tokens: AccessToken[],
  now: number,
): { valid: AccessToken[]; ended: AccessToken[] } {
  const isValid = (token: AccessToken): boolean =>
    token.revokedAt === null && Date.parse(token.expiresAt) > now;
  return { valid: tokens.filter(isValid), ended: tokens.filter((token) => !isValid(token)) };
}

export async function loadTokens(path: string): Promise<ReturnType<typeof splitTokens>> {
  return splitTokens(await apiFetch<AccessToken[]>('GET', path), Date.now());
}

export type CreateResult =
  | { kind: 'created'; token: AccessToken; secret: string }
  /** Der Server hat sicher nichts angelegt. */
  | { kind: 'rejected'; error: ApiError }
  /** Vielleicht ist der Token entstanden, aber niemand kennt seinen Klartext. */
  | { kind: 'lost' };

/**
 * Legt einen Token an. Sicher abgelehnt ist nur, was der Server mit einem eigenen Fehlerschlüssel und 4xx beantwortet. Nach einem
 * Netzfehler, einem Fehler 5xx oder einer unlesbaren Antwort kann der Token entstanden sein. Den Fehler selbst reicht `lost` nicht
 * weiter: Die Meldung über unlesbares JSON zitiert den Anfang der Antwort, und darin kann der Klartext stehen.
 */
export async function createToken(values: NewToken): Promise<CreateResult> {
  try {
    const { token, secret } = await apiFetch<{ token: AccessToken; secret?: string }>(
      'POST',
      OWN_TOKENS,
      values,
    );
    return secret === undefined ? { kind: 'lost' } : { kind: 'created', token, secret };
  } catch (error) {
    const isRejected =
      error instanceof ApiError &&
      error.status >= 400 &&
      error.status < 500 &&
      error.key !== UNKNOWN_ERROR_KEY;
    return isRejected ? { kind: 'rejected', error } : { kind: 'lost' };
  }
}

export const formatDate = (iso: string): string =>
  new Date(iso).toLocaleString('de-DE', { dateStyle: 'medium', timeStyle: 'short' });
