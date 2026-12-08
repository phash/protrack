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

test('DHTMLX-Import ist außerhalb von GanttChart.tsx gesperrt', async () => {
  for (const file of ['src/App.tsx', 'src/gantt/sampleData.ts', 'src/gantt/types.ts']) {
    expect(await restricted("import { Gantt } from 'dhtmlx-gantt'", file)).toBe(true);
  }
  expect(await restricted("import 'dhtmlx-gantt/codebase/dhtmlxgantt.css'", 'src/main.tsx')).toBe(
    true,
  );
});

test('GanttChart.tsx darf DHTMLX importieren', async () => {
  const file = 'src/gantt/GanttChart.tsx';
  expect(await restricted("import { Gantt } from 'dhtmlx-gantt'", file)).toBe(false);
  expect(await restricted("import 'dhtmlx-gantt/codebase/dhtmlxgantt.css'", file)).toBe(false);
});

test('SVAR, das GPL-Paket und Test- oder PRO-Pakete von DHTMLX sind überall gesperrt', async () => {
  for (const file of ['src/App.tsx', 'src/gantt/GanttChart.tsx']) {
    expect(await restricted("import { Gantt } from '@svar-ui/react-gantt'", file)).toBe(true);
    expect(await restricted("import { Gantt } from 'wx-react-gantt'", file)).toBe(true);
    expect(await restricted("import { gantt } from '@dhx/trial-gantt'", file)).toBe(true);
  }
});

test('types.ts importiert nichts, also auch keinen Typ der Bibliothek', () => {
  expect(typesSource).not.toMatch(/^\s*import\s/m);
  expect(typesSource).not.toMatch(/svar|wx-|dhtmlx|dhx/i);
});
