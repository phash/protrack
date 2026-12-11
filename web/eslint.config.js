import js from '@eslint/js';
import { defineConfig, globalIgnores } from 'eslint/config';
import reactHooks from 'eslint-plugin-react-hooks';
import globals from 'globals';
import tseslint from 'typescript-eslint';

// Gantt packages no file may import: SVAR (replaced, ADR 0006), the GPL package and the
// trial or PRO packages of DHTMLX.
const FOREIGN_GANTT_PATTERNS = [
  { group: ['@svar-ui/*'], message: 'SVAR React Gantt was replaced by DHTMLX Gantt (ADR 0006).' },
  { group: ['wx-react-gantt'], message: 'wx-react-gantt is deprecated and GPL.' },
  { group: ['@dhx/*', '@dhtmlx/*'], message: 'Only the MIT package dhtmlx-gantt is allowed.' },
];

export default defineConfig([
  globalIgnores(['dist', 'test-results', 'playwright-report']),
  js.configs.recommended,
  tseslint.configs.recommended,
  reactHooks.configs.flat.recommended,
  {
    files: ['src/**'],
    languageOptions: { globals: globals.browser },
  },
  {
    files: ['perf/node/**', 'scripts/**', '*.config.*'],
    languageOptions: { globals: globals.node },
  },
  {
    rules: {
      'no-restricted-imports': [
        'error',
        {
          patterns: [
            ...FOREIGN_GANTT_PATTERNS,
            {
              group: ['dhtmlx-gantt', 'dhtmlx-gantt/*'],
              message: 'Only src/gantt/GanttChart.tsx may import DHTMLX Gantt.',
            },
          ],
        },
      ],
    },
  },
  {
    files: ['src/gantt/GanttChart.tsx'],
    rules: {
      'no-restricted-imports': ['error', { patterns: FOREIGN_GANTT_PATTERNS }],
    },
  },
]);
