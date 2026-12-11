// @vitest-environment node
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { expect, test } from 'vitest';
import { evaluateGantt, groupSeries, type GanttThresholds } from '../evaluate';
import type { MeasurementResult } from '../result';

// Elternverzeichnis von web/ (Wurzel des Repositorys); kein Aufruf von git.
const ROOT = fileURLToPath(new URL('../../../', import.meta.url));
const RESULTS = join(ROOT, 'perf', 'results');
const FILE = /^gantt-browser-(cold|warm)-\d+\.json$/;

const thresholds = JSON.parse(
  readFileSync(join(ROOT, 'web', 'perf', 'gantt-thresholds.json'), 'utf8'),
) as GanttThresholds;

/** perf/results/<datum>/gantt-browser-*.json; Ordner mit FEHLVERSUCH.md zählen nicht (Aufgabe 14). */
function ganttResultFiles(): string[] {
  if (!existsSync(RESULTS)) return [];
  return readdirSync(RESULTS, { withFileTypes: true })
    .filter((d) => d.isDirectory() && !existsSync(join(RESULTS, d.name, 'FEHLVERSUCH.md')))
    .flatMap((d) =>
      readdirSync(join(RESULTS, d.name))
        .filter((f) => FILE.test(f))
        .map((f) => join(RESULTS, d.name, f)),
    );
}

test('jede Messreihe der Bibliothek mit gültigem Messaufbau hält die Schwelle aus ADR 0005 in allen sechs Läufen', () => {
  const all = ganttResultFiles().map(
    (f) => JSON.parse(readFileSync(f, 'utf8')) as MeasurementResult,
  );
  expect(all.length, 'keine GANTT-Messdatei unter perf/results').toBeGreaterThan(0);
  const newest = all.reduce((a, b) => (a.startedAt > b.startedAt ? a : b));
  const { valid, invalid } = groupSeries(
    all.filter((r) => r.environment.library === newest.environment.library),
    thresholds,
  );
  expect(invalid.length, 'Messreihen mit ungültigem Leerlauf').toBeLessThanOrEqual(
    thresholds.maxInvalidSeries,
  );
  expect(valid.length, 'keine Messreihe mit gültigem Messaufbau').toBeGreaterThan(0);
  for (const series of valid) {
    expect(evaluateGantt(series, thresholds), series[0].gitCommit).toEqual({
      pass: true,
      violations: [],
    });
  }
});
