// Form der Messdateien; Feldnamen wie `MeasurementResult` in Kotlin (Aufgabe 11),
// Feldtabelle im Kopf des Plans, Abschnitt „Messdateien".

export interface OperationStats {
  name: string;
  unit: 'ms';
  samples: number;
  errors: number;
  min: number;
  p50: number;
  p95: number;
  p99: number;
  max: number;
}

export interface Gauge {
  name: string;
  unit: 'rows' | 'bytes' | 'ratio' | 'count';
  value: number;
}

export interface Dataset {
  name: 'ci-small' | 'arch-1m' | 'net' | 'gantt-5000';
  seed: number;
  openWorkItems: number;
  networkTasks?: number;
}

/** GANTT files use suite 'gantt', task 'S0-9', hardwareProfile 'browser', dataset 'gantt-5000', gauges []. */
export interface MeasurementResult {
  schemaVersion: 1;
  suite: 'baseline' | 'runtime-a' | 'runtime-b' | 'rechenkern' | 'gantt';
  task: 'S0-4' | 'S0-6b' | 'S0-8' | 'S0-9';
  gitCommit: string;
  startedAt: string;
  durationSec: number;
  hardwareProfile: 'S' | 'M' | 'browser';
  state: 'cold' | 'warm';
  run: number;
  dataset: Dataset;
  environment: Record<string, string>;
  operations: OperationStats[];
  gauges: Gauge[];
}
