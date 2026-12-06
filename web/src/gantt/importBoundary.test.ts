// @vitest-environment node
import { ESLint } from 'eslint';
import { expect, test } from 'vitest';
import typesSource from './types.ts?raw';

async function restricted(code: string, filePath: string): Promise<boolean> {
  const results = await new ESLint().lintText(`${code};\n`, { filePath });
  return results.some((r) =>
    r.messages.some((m) => m.ruleId?.endsWith('no-restricted-imports') ?? false),
  );
}

test('SVAR-Import ist außerhalb von GanttChart.tsx gesperrt', async () => {
  for (const file of ['src/App.tsx', 'src/gantt/sampleData.ts', 'src/gantt/types.ts']) {
    expect(await restricted("import { Gantt } from '@svar-ui/react-gantt'", file)).toBe(true);
  }
  expect(await restricted("import '@svar-ui/react-gantt/all.css'", 'src/main.tsx')).toBe(true);
  expect(await restricted("import { x } from '@svar-ui/gantt-store'", 'src/App.tsx')).toBe(true);
});

test('GanttChart.tsx darf SVAR importieren', async () => {
  expect(
    await restricted("import { Gantt } from '@svar-ui/react-gantt'", 'src/gantt/GanttChart.tsx'),
  ).toBe(false);
});

test('das abgekündigte GPL-Paket ist überall gesperrt', async () => {
  for (const file of ['src/App.tsx', 'src/gantt/GanttChart.tsx']) {
    expect(await restricted("import { Gantt } from 'wx-react-gantt'", file)).toBe(true);
  }
});

test('types.ts importiert nichts, also auch keinen Typ der Bibliothek', () => {
  expect(typesSource).not.toMatch(/^\s*import\s/m);
  expect(typesSource).not.toMatch(/svar|wx-/i);
});
