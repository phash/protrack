import { mkdirSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import type { MeasurementResult } from '../result';

/** Target directory for GANTT result files: GANTT_RESULTS_ROOT if set and not empty, else perf/results. */
export function resultsRoot(env: Record<string, string | undefined>, repoRoot: string): string {
  const fromEnv = env.GANTT_RESULTS_ROOT;
  return fromEnv !== undefined && fromEnv !== '' ? fromEnv : join(repoRoot, 'perf', 'results');
}

/** Writes `<root>/<yyyy-mm-dd>/<suite>-<profile>-<state>-<run>.json`; never overwrites a file. */
export function writeResult(result: MeasurementResult, resultsRoot: string): string {
  const day = new Date(result.startedAt).toISOString().slice(0, 10);
  const dir = join(resultsRoot, day);
  const path = join(
    dir,
    `${result.suite}-${result.hardwareProfile}-${result.state}-${result.run}.json`,
  );
  mkdirSync(dir, { recursive: true });
  try {
    writeFileSync(path, `${JSON.stringify(result, null, 2)}\n`, { flag: 'wx' });
  } catch (error) {
    if ((error as { code?: string }).code === 'EEXIST') {
      throw new Error(`result file already exists: ${path}`, { cause: error });
    }
    throw error;
  }
  return path;
}
