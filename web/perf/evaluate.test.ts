import { expect, test } from 'vitest';
import { evaluateGantt, groupSeries, type GanttThresholds, type GanttVerdict } from './evaluate';
import type { MeasurementResult, OperationStats } from './result';

// Feste Kopie der Zahlen aus Aufgabe 35 (ADR 0005); eine geänderte Produktivdatei zieht diese Tests nicht mit.
const T: GanttThresholds = {
  schemaVersion: 1,
  adr: '0005',
  decidedAt: '2026-12-10',
  dataset: { name: 'gantt-5000', tasks: 5000, links: 7500, seed: 1 },
  runs: { cold: 3, warm: 3 },
  maxInvalidSeries: 2,
  idleFrameMs: { min: 16.0, max: 17.5 },
  operations: {
    'gantt.initial_render': { minSamples: 20, p95Ms: 2000, maxMs: 3000 },
    'gantt.scroll_frame': { minSamples: 1800, p50Ms: 18, p95Ms: 34, p99Ms: 51, maxMs: 100 },
    'gantt.drag_frame': { minSamples: 1000, p50Ms: 18, p95Ms: 34, p99Ms: 51, maxMs: 100 },
    'gantt.drag_drop': { minSamples: 20, p95Ms: 200, maxMs: 500 },
  },
};

const NO_LIMIT = 9999;

function op(
  name: string,
  samples: number,
  p50: number,
  p95: number,
  p99: number,
  max: number,
): OperationStats {
  return { name, unit: 'ms', samples, errors: 0, min: 1, p50, p95, p99, max };
}

function run(state: 'cold' | 'warm', n: number, commit = 'a'): MeasurementResult {
  return {
    schemaVersion: 1,
    suite: 'gantt',
    task: 'S0-9',
    gitCommit: commit.repeat(40),
    startedAt: `2026-12-18T09:0${n}:00Z`,
    durationSec: 60,
    hardwareProfile: 'browser',
    state,
    run: n,
    dataset: { name: 'gantt-5000', seed: 1, openWorkItems: 5000, networkTasks: 5000 },
    environment: {
      host: 'testbox',
      cpuLimit: 'none',
      memoryLimit: 'none',
      thresholdsSha256: '0'.repeat(64),
      idleFrameMs: '16.7',
    },
    operations: [
      op('gantt.initial_render', 20, NO_LIMIT, 2000, NO_LIMIT, 3000),
      op('gantt.scroll_frame', 1800, 18, 34, 51, 100),
      op('gantt.drag_frame', 1000, 18, 34, 51, 100),
      op('gantt.drag_drop', 20, NO_LIMIT, 200, NO_LIMIT, 500),
    ],
    gauges: [],
  };
}

function six(commit = 'a'): MeasurementResult[] {
  return [
    run('cold', 1, commit),
    run('cold', 2, commit),
    run('cold', 3, commit),
    run('warm', 1, commit),
    run('warm', 2, commit),
    run('warm', 3, commit),
  ];
}

function find(results: MeasurementResult[], state: 'cold' | 'warm', n: number): MeasurementResult {
  return results.find((r) => r.state === state && r.run === n)!;
}

function operation(result: MeasurementResult, name: string): OperationStats {
  return result.operations.find((o) => o.name === name)!;
}

function keys(verdict: GanttVerdict): string[] {
  return verdict.violations.map((v) => `${v.operation ?? '-'}:${v.metric}`).sort();
}

test('genau auf der Schwelle besteht', () => {
  expect(evaluateGantt(six(), T)).toEqual({ pass: true, violations: [] });
});

test('ein einzelner Lauf über der Schwelle lässt alles durchfallen', () => {
  const results = six();
  operation(find(results, 'warm', 2), 'gantt.scroll_frame').p95 = 34.1;
  const verdict = evaluateGantt(results, T);
  expect(verdict.pass).toBe(false);
  expect(verdict.violations).toEqual([
    {
      state: 'warm',
      run: 2,
      operation: 'gantt.scroll_frame',
      metric: 'p95',
      actual: 34.1,
      limit: 34,
    },
  ]);
});

test('p99, größter Wert, Stichprobenzahl und Fehler werden je Operation geprüft', () => {
  const results = six();
  const cold1 = find(results, 'cold', 1);
  operation(cold1, 'gantt.initial_render').samples = 19;
  operation(cold1, 'gantt.initial_render').max = 3001;
  operation(cold1, 'gantt.scroll_frame').p99 = 52;
  operation(cold1, 'gantt.drag_frame').errors = 1;
  operation(cold1, 'gantt.drag_drop').max = 501;
  const verdict = evaluateGantt(results, T);
  expect(verdict.pass).toBe(false);
  expect(keys(verdict)).toEqual([
    'gantt.drag_drop:max',
    'gantt.drag_frame:errors',
    'gantt.initial_render:max',
    'gantt.initial_render:samples',
    'gantt.scroll_frame:p99',
  ]);
});

test('p50 wird nur geprüft, wo die Schwelle es nennt', () => {
  const results = six();
  operation(find(results, 'warm', 1), 'gantt.scroll_frame').p50 = 18.5;
  expect(evaluateGantt(results, T).violations).toEqual([
    {
      state: 'warm',
      run: 1,
      operation: 'gantt.scroll_frame',
      metric: 'p50',
      actual: 18.5,
      limit: 18,
    },
  ]);
});

test('fehlende Läufe, fehlende Operation, falscher Datensatz und ungültiger Leerlauf fallen durch', () => {
  expect(keys(evaluateGantt(six().slice(0, 5), T))).toEqual(['-:runs']);

  const withoutDragFrame = six();
  const a = find(withoutDragFrame, 'cold', 1);
  a.operations = a.operations.filter((o) => o.name !== 'gantt.drag_frame');
  expect(keys(evaluateGantt(withoutDragFrame, T))).toEqual(['gantt.drag_frame:samples']);
  expect(evaluateGantt(withoutDragFrame, T).violations[0].actual).toBe(0);

  const withoutDragDrop = six();
  const b = find(withoutDragDrop, 'cold', 1);
  b.operations = b.operations.filter((o) => o.name !== 'gantt.drag_drop');
  expect(keys(evaluateGantt(withoutDragDrop, T))).toEqual(['gantt.drag_drop:samples']);

  const smallDataset = six();
  find(smallDataset, 'cold', 1).dataset = {
    name: 'gantt-5000',
    seed: 1,
    openWorkItems: 500,
    networkTasks: 500,
  };
  expect(keys(evaluateGantt(smallDataset, T))).toEqual(['-:dataset']);

  const slowIdle = six();
  find(slowIdle, 'cold', 1).environment.idleFrameMs = '33.3';
  expect(keys(evaluateGantt(slowIdle, T))).toEqual(['-:idleFrame']);
});

test('groupSeries trennt nach Commit und nennt nur Reihen mit ungültigem Leerlauf ungültig', () => {
  const a = six('a');
  const b = six('b');
  find(b, 'warm', 3).environment.idleFrameMs = '33.3';
  const c = six('c');
  for (const r of c) operation(r, 'gantt.initial_render').p95 = 2001;

  const { valid, invalid } = groupSeries([...a, ...b, ...c], T);

  expect(invalid.map((series) => series[0].gitCommit)).toEqual(['b'.repeat(40)]);
  expect(valid.map((series) => series[0].gitCommit)).toEqual(['a'.repeat(40), 'c'.repeat(40)]);
  expect(valid.every((series) => series.length === 6)).toBe(true);
  expect(evaluateGantt(valid[1], T).pass).toBe(false);
});
