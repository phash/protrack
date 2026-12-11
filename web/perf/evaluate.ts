import type { MeasurementResult } from './result';

export interface GanttOperationThreshold {
  minSamples: number;
  p50Ms?: number;
  p95Ms: number;
  p99Ms?: number;
  maxMs: number;
}

/** Form of web/perf/gantt-thresholds.json (ADR 0005). */
export interface GanttThresholds {
  schemaVersion: number;
  adr: string;
  decidedAt: string;
  dataset: { name: string; tasks: number; links: number; seed: number };
  runs: { cold: number; warm: number };
  maxInvalidSeries: number;
  idleFrameMs: { min: number; max: number };
  operations: Record<string, GanttOperationThreshold>;
}

export type ViolationMetric =
  'runs' | 'dataset' | 'idleFrame' | 'errors' | 'samples' | 'p50' | 'p95' | 'p99' | 'max';

export interface GanttViolation {
  state: 'cold' | 'warm' | null;
  run: number | null;
  operation: string | null;
  metric: ViolationMetric;
  actual: number;
  limit: number;
}

export interface GanttVerdict {
  pass: boolean;
  violations: GanttViolation[];
}

const STATES = ['cold', 'warm'] as const;

function datasetMatches(result: MeasurementResult, thresholds: GanttThresholds): boolean {
  const expected = thresholds.dataset;
  const actual = result.dataset;
  return (
    actual.name === expected.name &&
    actual.seed === expected.seed &&
    actual.openWorkItems === expected.tasks &&
    actual.networkTasks === expected.tasks
  );
}

function checkRun(result: MeasurementResult, thresholds: GanttThresholds): GanttViolation[] {
  const violations: GanttViolation[] = [];
  const at = { state: result.state, run: result.run };
  const add = (operation: string | null, metric: ViolationMetric, actual: number, limit: number) =>
    violations.push({ ...at, operation, metric, actual, limit });

  if (!datasetMatches(result, thresholds)) {
    add(null, 'dataset', result.dataset.openWorkItems, thresholds.dataset.tasks);
  }

  const idle = Number.parseFloat(result.environment.idleFrameMs ?? '');
  const { min, max } = thresholds.idleFrameMs;
  if (!(idle >= min && idle <= max)) {
    add(null, 'idleFrame', Number.isFinite(idle) ? idle : 0, idle > max ? max : min);
  }

  for (const [name, limit] of Object.entries(thresholds.operations)) {
    const stats = result.operations.find((o) => o.name === name);
    if (stats === undefined) {
      add(name, 'samples', 0, limit.minSamples);
      continue;
    }
    if (stats.samples < limit.minSamples) add(name, 'samples', stats.samples, limit.minSamples);
    if (stats.errors > 0) add(name, 'errors', stats.errors, 0);
    if (limit.p50Ms !== undefined && stats.p50 > limit.p50Ms)
      add(name, 'p50', stats.p50, limit.p50Ms);
    if (stats.p95 > limit.p95Ms) add(name, 'p95', stats.p95, limit.p95Ms);
    if (limit.p99Ms !== undefined && stats.p99 > limit.p99Ms)
      add(name, 'p99', stats.p99, limit.p99Ms);
    if (stats.max > limit.maxMs) add(name, 'max', stats.max, limit.maxMs);
  }
  return violations;
}

/**
 * Checks one series of runs against the thresholds of ADR 0005: number of runs per state first
 * (and nothing else if that fails), then per run dataset, idle frame and every operation.
 */
export function evaluateGantt(
  results: readonly MeasurementResult[],
  thresholds: GanttThresholds,
): GanttVerdict {
  const runViolations: GanttViolation[] = [];
  for (const state of STATES) {
    const count = results.filter((r) => r.state === state).length;
    if (count !== thresholds.runs[state]) {
      runViolations.push({
        state,
        run: null,
        operation: null,
        metric: 'runs',
        actual: count,
        limit: thresholds.runs[state],
      });
    }
  }
  if (runViolations.length > 0) return { pass: false, violations: runViolations };

  const ordered = [...results].sort(
    (a, b) => STATES.indexOf(a.state) - STATES.indexOf(b.state) || a.run - b.run,
  );
  const violations = ordered.flatMap((result) => checkRun(result, thresholds));
  return { pass: violations.length === 0, violations };
}

/**
 * A series is all runs with the same gitCommit. It is invalid only if its idle frame is out of
 * range; every valid series counts, a failing one cannot be replaced by a repetition.
 */
export function groupSeries(
  results: readonly MeasurementResult[],
  thresholds: GanttThresholds,
): { valid: MeasurementResult[][]; invalid: MeasurementResult[][] } {
  const byCommit = new Map<string, MeasurementResult[]>();
  for (const result of results) {
    const series = byCommit.get(result.gitCommit) ?? [];
    series.push(result);
    byCommit.set(result.gitCommit, series);
  }
  const valid: MeasurementResult[][] = [];
  const invalid: MeasurementResult[][] = [];
  for (const series of byCommit.values()) {
    const idleInvalid = evaluateGantt(series, thresholds).violations.some(
      (v) => v.metric === 'idleFrame',
    );
    (idleInvalid ? invalid : valid).push(series);
  }
  return { valid, invalid };
}
