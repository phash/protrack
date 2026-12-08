// @vitest-environment node
import { createHash } from 'node:crypto';
import { existsSync, readdirSync, readFileSync } from 'node:fs';
import { expect, test } from 'vitest';

// Elternverzeichnis von web/ (Wurzel des Repositorys); kein Aufruf von git.
const ROOT = new URL('../../../', import.meta.url);
const ADR_PATH = new URL('docs/adr/0005-gantt-schwelle-bedienbar.md', ROOT);
const THRESHOLDS_PATH = new URL('web/perf/gantt-thresholds.json', ROOT);
const RESULTS_DIR = new URL('perf/results/', ROOT);

const readAdr = (): string => readFileSync(ADR_PATH, 'utf8');
const readDecidedAt = (): string =>
  (JSON.parse(readFileSync(THRESHOLDS_PATH, 'utf8')) as { decidedAt: string }).decidedAt;

function ganttResultFiles(): URL[] {
  if (!existsSync(RESULTS_DIR)) return [];
  const files: URL[] = [];
  for (const day of readdirSync(RESULTS_DIR, { withFileTypes: true })) {
    if (!day.isDirectory()) continue;
    const dayDir = new URL(`${day.name}/`, RESULTS_DIR);
    for (const name of readdirSync(dayDir)) {
      if (name.startsWith('gantt-') && name.endsWith('.json')) files.push(new URL(name, dayDir));
    }
  }
  return files;
}

test('ADR 0005 ist angenommen', () => {
  expect(readAdr()).toMatch(/^- Status: angenommen$/m);
});

test('Geprüft von ist gefüllt', () => {
  const adr = readAdr();
  expect(adr).toMatch(/^- Geprüft von: \S.+$/m);
  expect(adr).not.toMatch(/Geprüft von: \(Name/);
});

test('das Datum des ADR ist decidedAt', () => {
  const match = /^- Datum: (\d{4}-\d{2}-\d{2})$/m.exec(readAdr());
  expect(match).not.toBeNull();
  expect(readDecidedAt()).toBe(match?.[1]);
});

test('die Schwellendatei hat den bei der Annahme in ADR 0005 festgehaltenen Hash', () => {
  const match = /^- SHA-256 der Schwellendatei: ([0-9a-f]{64})$/m.exec(readAdr());
  expect(match, 'Zeile „- SHA-256 der Schwellendatei: <hex>" im ADR').not.toBeNull();
  expect(createHash('sha256').update(readFileSync(THRESHOLDS_PATH)).digest('hex')).toBe(match?.[1]);
});

test('keine GANTT-Messdatei ist älter als decidedAt, jede trägt den Hash der heutigen Schwelle', () => {
  const decidedAt = readDecidedAt();
  const thresholdsSha256 = createHash('sha256').update(readFileSync(THRESHOLDS_PATH)).digest('hex');
  for (const file of ganttResultFiles()) {
    const result = JSON.parse(readFileSync(file, 'utf8')) as {
      startedAt: string;
      environment: Record<string, string>;
    };
    const day = new Date(result.startedAt).toISOString().slice(0, 10);
    expect(day >= decidedAt, `${file.pathname}: ${day} < ${decidedAt}`).toBe(true);
    expect(result.environment.thresholdsSha256, file.pathname).toBe(thresholdsSha256);
  }
});
