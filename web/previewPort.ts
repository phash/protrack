// Typ statt @types/node: Gebraucht wird nur die Umgebung.
declare const process: { env: Record<string, string | undefined> };

/**
 * Port des Vorschau-Servers je Lauf. Ein fester Port (4173) gehört auf der testbox oft einem anderen Projekt. Der Wert steht
 * in der Umgebung, weil Playwright die Konfiguration in jedem Arbeiter neu lädt. Bereich unterhalb der flüchtigen Ports.
 */
export function previewPort(): number {
  process.env.PROTRACK_PREVIEW_PORT ??= String(20_000 + Math.floor(Math.random() * 10_000));
  return Number(process.env.PROTRACK_PREVIEW_PORT);
}
