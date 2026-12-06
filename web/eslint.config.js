import js from '@eslint/js';
import { defineConfig, globalIgnores } from 'eslint/config';
import reactHooks from 'eslint-plugin-react-hooks';
import globals from 'globals';
import tseslint from 'typescript-eslint';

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
            { group: ['@svar-ui/*'], message: 'Only src/gantt/GanttChart.tsx may import SVAR.' },
            { group: ['wx-react-gantt'], message: 'wx-react-gantt is deprecated and GPL.' },
          ],
        },
      ],
    },
  },
  {
    files: ['src/gantt/GanttChart.tsx'],
    rules: {
      'no-restricted-imports': [
        'error',
        {
          patterns: [
            { group: ['wx-react-gantt'], message: 'wx-react-gantt is deprecated and GPL.' },
          ],
        },
      ],
    },
  },
]);
