export interface RankedLevel {
  id: string;
  rank: number;
}

/** Rang der Freigabe; ohne (oder mit unbekannter) Freigabe sieht eine Rolle genau Rang 0. */
function clearanceRank(levels: RankedLevel[], clearanceLevelId: string | null): number {
  return levels.find((level) => level.id === clearanceLevelId)?.rank ?? 0;
}

/** Stufen, die eine Rolle sieht: Rang 0 immer, dazu alle Ränge bis zum Rang der Freigabe. */
export function checkedLevels(levels: RankedLevel[], clearanceLevelId: string | null): Set<string> {
  const rank = clearanceRank(levels, clearanceLevelId);
  return new Set(levels.filter((level) => level.rank <= rank).map((level) => level.id));
}

/**
 * Neue Freigabe nach einem Klick auf die Stufe: Klick auf eine Stufe setzt die Freigabe auf sie; Klick auf die aktuelle
 * strengste Stufe senkt auf die nächstoffenere, bei Rang 0 auf `null` (die Rolle sieht dann genau Rang 0).
 */
export function clearanceForClick(
  levels: RankedLevel[],
  clickedLevelId: string,
  current: string | null,
): string | null {
  const clicked = levels.find((level) => level.id === clickedLevelId);
  if (clicked === undefined) return current;
  if (current === null && clicked.rank === 0) return null;
  const strictest = current !== null && clearanceRank(levels, current) === clicked.rank;
  if (!strictest) return clickedLevelId;
  const lower = levels
    .filter((level) => level.rank < clicked.rank)
    .reduce<RankedLevel | null>(
      (best, l) => (best === null || l.rank > best.rank ? l : best),
      null,
    );
  return lower?.id ?? null;
}
