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
  /** [REVOKED_JUST_NOW], bis die Liste nach einem Widerruf neu geladen ist. */
  revokedAt: string | null;
  /** Späteste Nutzung in einem Projekt. */
  lastUsedAt: string | null;
  /** Nach der Uhr des Servers; die des Geräts kann falsch gehen. */
  valid: boolean;
}

/** Ein Token, der in einem Projekt gelesen oder geschrieben hat, aus der Sicht des Projekts. */
export interface UsedToken {
  id: string;
  name: string;
  user: { id: string; displayName: string };
  createdAt: string;
  lastUsedAt: string;
  isBlocked: boolean;
  /** Weder abgelaufen noch widerrufen, nach der Uhr des Servers. */
  valid: boolean;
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

/** Widerrufen, der Zeitpunkt steht erst nach dem Neuladen fest. */
export const REVOKED_JUST_NOW = '';

/** So viele Tokens liefert der Server je Liste höchstens; weitere Seiten gibt es nicht. */
export const MAX_LISTED = 100;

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

/** Mit Sekunden: Unterscheidet gleichnamige Tokens, die kurz nacheinander entstanden sind. */
export const formatCreated = (iso: string): string =>
  new Date(iso).toLocaleString('de-DE', { dateStyle: 'medium', timeStyle: 'medium' });
