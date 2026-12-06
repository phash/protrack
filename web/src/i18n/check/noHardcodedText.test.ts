import { expect, test } from 'vitest';
import indexHtml from '../../../index.html?raw';
import { ALLOWED_FILES, findHardcodedText, findHardcodedTextInHtml } from './hardcodedText';

const sources = import.meta.glob('/src/**/*.{ts,tsx}', {
  eager: true,
  query: '?raw',
  import: 'default',
}) as Record<string, string>;
const checked = Object.entries(sources).filter(
  ([file]) =>
    !/\.test\.tsx?$/.test(file) &&
    !file.startsWith('/src/test/') &&
    !file.startsWith('/src/locales/') &&
    !ALLOWED_FILES.includes(file),
);

test('die Prüfung sieht die Quelldateien der Anwendung', () => {
  expect(checked.map(([file]) => file)).toEqual(
    expect.arrayContaining(['/src/App.tsx', '/src/main.tsx']),
  );
});
test('web/src enthält keinen festen Text', () => {
  expect(checked.flatMap(([file, source]) => findHardcodedText(file, source))).toEqual([]);
});
test('index.html enthält keinen festen Text', () => {
  expect(findHardcodedTextInHtml('/index.html', indexHtml)).toEqual([]);
});
