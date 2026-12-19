/**
 * Alle Fehlerschlüssel, die der Server in `problem+json` liefert: jede `IdentityException("…")` unter
 * `org.protrack.identity`, jede `ProjectException("…")` unter `org.protrack.project` plus die Schlüssel aus `web/Problems.kt` (`auth.*`, `request.invalid`).
 * `errorKeys.test.ts` prüft, dass jeder Schlüssel einen Text in `errors.json` hat.
 */
export const API_ERROR_KEYS = [
  'agentLimit.actionBlocked',
  'agentLimit.actionsEmpty',
  'agentLimit.actionsOnlyReadWrite',
  'auth.forbidden',
  'auth.invalid',
  'auth.required',
  'group.keyInvalid',
  'group.keyTaken',
  'group.notFound',
  'level.firstFixed',
  'level.inUse',
  'level.keyInvalid',
  'level.keyTaken',
  'level.notFound',
  'link.invalid',
  'member.roleNotInScheme',
  'password.tooLong',
  'password.tooShort',
  'password.wrongOld',
  'project.hasWorkItems',
  'project.keyInvalid',
  'project.keyTaken',
  'project.leadRoleNotAdmin',
  'project.levelNotInScheme',
  'project.notFound',
  'project.timeZoneInvalid',
  'request.invalid',
  'role.inUse',
  'role.keyInvalid',
  'role.keyTaken',
  'role.notFound',
  'scheme.inUse',
  'scheme.keyInvalid',
  'scheme.keyTaken',
  'scheme.notFound',
  'user.invalidTransition',
  'user.lastAdmin',
  'user.loginTaken',
  'user.notFound',
] as const;

/** Schlüssel, den nur die Oberfläche erzeugt (Netzfehler, Antwort ohne `problem+json`). */
export const UNKNOWN_ERROR_KEY = 'client.unknown';
