// @vitest-environment node
import { ESLint } from 'eslint';
import { expect, test } from 'vitest';

async function ruleIds(code: string, filePath: string): Promise<(string | null)[]> {
  const results = await new ESLint().lintText(code, { filePath });
  return results.flatMap((r) => r.messages.map((m) => m.ruleId));
}

test('ungenutzte Variable ist ein Fehler', async () => {
  expect(await ruleIds('const unused = 1;\nexport {};\n', 'src/probe.ts')).toContain(
    '@typescript-eslint/no-unused-vars',
  );
});

test('Hook in einer Bedingung ist ein Fehler', async () => {
  const code = [
    "import { useState } from 'react';",
    '',
    'export function Probe(p: { on: boolean }) {',
    '  if (p.on) {',
    '    useState(0);',
    '  }',
    '  return null;',
    '}',
    '',
  ].join('\n');
  expect(await ruleIds(code, 'src/Probe.tsx')).toContain('react-hooks/rules-of-hooks');
});

test('sauberer Code hat keine Meldung', async () => {
  expect(await ruleIds('export const one = 1;\n', 'src/clean.ts')).toEqual([]);
});
