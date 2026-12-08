// @vitest-environment node
import { readFileSync } from 'node:fs';
import { expect, test } from 'vitest';

// Elternverzeichnis von web/ (Wurzel des Repositorys); kein Aufruf von git.
const ROOT = new URL('../../../', import.meta.url);
const ADR_PATH = new URL('docs/adr/0005-gantt-schwelle-bedienbar.md', ROOT);
const THRESHOLDS_PATH = new URL('web/perf/gantt-thresholds.json', ROOT);

interface OperationThreshold {
  minSamples: number;
  p50Ms?: number;
  p95Ms: number;
  p99Ms?: number;
  maxMs: number;
}

interface Thresholds {
  maxInvalidSeries: number;
  idleFrameMs: { min: number; max: number };
  operations: Record<string, OperationThreshold>;
}

const readThresholds = (): Thresholds =>
  JSON.parse(readFileSync(THRESHOLDS_PATH, 'utf8')) as Thresholds;
const readOperations = (): Record<string, OperationThreshold> => readThresholds().operations;

// Nearest Rank wie `percentile` in Aufgabe 38: Rang ceil(p / 100 * n) der sortierten Stichprobe.
const nearestRank = (p: number, n: number): number => Math.ceil((p / 100) * n);

test('bei minSamples ist kein Perzentil der Schwelle der größte Wert', () => {
  for (const [name, op] of Object.entries(readOperations())) {
    const percentiles = [
      ...(op.p50Ms === undefined ? [] : [50]),
      95,
      ...(op.p99Ms === undefined ? [] : [99]),
    ];
    for (const p of percentiles) {
      expect(
        nearestRank(p, op.minSamples),
        `${name}: p${p} bei ${op.minSamples} Stichproben`,
      ).toBeLessThan(op.minSamples);
    }
  }
});

test('die Zahl der Ladevorgänge je Lauf in ADR 0005 ist minSamples der ersten Darstellung', () => {
  const match = /Je Lauf (\d+) Ladevorgänge/.exec(readFileSync(ADR_PATH, 'utf8'));
  expect(match, 'Satz „Je Lauf <n> Ladevorgänge" im ADR').not.toBeNull();
  expect(Number(match?.[1])).toBe(readOperations()['gantt.initial_render']?.minSamples);
});

// Tabellenform aus Aufgabe 35, Schritt 3 (Nachtrag 2026-12-08: Spalte p50Ms).
test('die Tabelle in ADR 0005 nennt genau die Zahlen der Schwellendatei', () => {
  const adr = readFileSync(ADR_PATH, 'utf8');
  const thresholds = readThresholds();
  const rows = Object.entries(thresholds.operations).map(
    ([name, op]) =>
      `| ${name} | ${op.minSamples} | ${op.p50Ms ?? '-'} | ${op.p95Ms} | ${op.p99Ms ?? '-'} | ${op.maxMs} |`,
  );
  rows.push(`| idleFrameMs | ${thresholds.idleFrameMs.min} | ${thresholds.idleFrameMs.max} |`);
  rows.push(`| maxInvalidSeries | ${thresholds.maxInvalidSeries} |`);
  const table = adr
    .split('\n')
    .filter((line) => /^\| (gantt\.|idleFrameMs |maxInvalidSeries )/.test(line));
  expect(table).toEqual(rows);
});
