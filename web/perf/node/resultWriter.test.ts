// @vitest-environment node
import { mkdtempSync, readFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { expect, test } from 'vitest';
import type { MeasurementResult } from '../result';
import { resultsRoot, writeResult } from './resultWriter';

function sample(state: 'cold' | 'warm', run: number, startedAt: string): MeasurementResult {
  return {
    schemaVersion: 1,
    suite: 'gantt',
    task: 'S0-9',
    gitCommit: 'a'.repeat(40),
    startedAt,
    durationSec: 12.5,
    hardwareProfile: 'browser',
    state,
    run,
    dataset: { name: 'gantt-5000', seed: 1, openWorkItems: 5000, networkTasks: 5000 },
    environment: {
      host: 'testbox',
      cpuLimit: 'none',
      memoryLimit: 'none',
      thresholdsSha256: '0'.repeat(64),
    },
    operations: [
      {
        name: 'gantt.initial_render',
        unit: 'ms',
        samples: 20,
        errors: 0,
        min: 800,
        p50: 900,
        p95: 1000,
        p99: 1000,
        max: 1000,
      },
    ],
    gauges: [],
  };
}

test('Dateiname folgt suite-profil-zustand-lauf unter dem Datum von startedAt', () => {
  const root = mkdtempSync(join(tmpdir(), 'gantt-results-'));
  const result = sample('cold', 1, '2026-12-18T09:30:00Z');
  const path = writeResult(result, root);
  expect(path).toBe(join(root, '2026-12-18', 'gantt-browser-cold-1.json'));
  expect(JSON.parse(readFileSync(path, 'utf8'))).toEqual(result);
});

test('eine vorhandene Datei wird nie überschrieben', () => {
  const root = mkdtempSync(join(tmpdir(), 'gantt-results-'));
  writeResult(sample('warm', 1, '2026-12-18T09:30:00Z'), root);
  expect(() => writeResult(sample('warm', 1, '2026-12-18T11:00:00Z'), root)).toThrow(/exists/i);
});

test('ohne GANTT_RESULTS_ROOT liegt das Ziel im Repository, ein leerer Wert zählt als nicht gesetzt', () => {
  expect(resultsRoot({}, '/repo')).toBe('/repo/perf/results');
  expect(resultsRoot({ GANTT_RESULTS_ROOT: '' }, '/repo')).toBe('/repo/perf/results');
});

test('mit GANTT_RESULTS_ROOT ist das Ziel genau dieser Pfad', () => {
  expect(resultsRoot({ GANTT_RESULTS_ROOT: '/tmp/x' }, '/repo')).toBe('/tmp/x');
});
