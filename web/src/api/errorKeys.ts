/**
 * Alle Fehlerschlüssel, die der Server in `problem+json` liefert: jede `IdentityException("…")` unter
 * `org.protrack.identity` plus die Schlüssel aus `web/Problems.kt` (`auth.*`, `request.invalid`).
 * `errorKeys.test.ts` prüft, dass jeder Schlüssel einen Text in `errors.json` hat.
 */
export const API_ERROR_KEYS = [
  'auth.forbidden',
  'auth.invalid',
  'auth.required',
  'group.keyInvalid',
  'group.keyTaken',
  'group.notFound',
  'link.invalid',
  'password.tooLong',
  'password.tooShort',
  'password.wrongOld',
  'request.invalid',
  'user.invalidTransition',
  'user.lastAdmin',
  'user.loginTaken',
  'user.notFound',
] as const;

/** Schlüssel, den nur die Oberfläche erzeugt (Netzfehler, Antwort ohne `problem+json`). */
export const UNKNOWN_ERROR_KEY = 'client.unknown';
