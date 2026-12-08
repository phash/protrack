import type { OperationStats } from './result';

/** Nearest Rank: rank ceil(p / 100 * n) of the sorted sample. */
export function percentile(samples: readonly number[], p: number): number {
  if (samples.length === 0) throw new RangeError('percentile of an empty sample');
  const sorted = [...samples].sort((a, b) => a - b);
  const rank = Math.max(1, Math.ceil((p / 100) * sorted.length));
  return sorted[rank - 1];
}

export function operationStats(
  name: string,
  samplesMs: readonly number[],
  errors: number,
): OperationStats {
  return {
    name,
    unit: 'ms',
    samples: samplesMs.length,
    errors,
    min: Math.min(...samplesMs),
    p50: percentile(samplesMs, 50),
    p95: percentile(samplesMs, 95),
    p99: percentile(samplesMs, 99),
    max: Math.max(...samplesMs),
  };
}
