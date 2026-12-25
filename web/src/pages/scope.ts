/** Bereich einer Verwaltung: global (Administrator) oder ein Projekt (Projektverwalter). */
export type Scope = 'global' | { projectKey: string };

/** Anfang der API-Pfade eines Bereichs; dahinter sind die Pfade in beiden Bereichen gleich. */
export function scopeBase(scope: Scope): string {
  return scope === 'global'
    ? '/api/v1/admin'
    : `/api/v1/projects/${encodeURIComponent(scope.projectKey)}`;
}
