import { expect, test } from 'vitest';

const EXPECTED = [
  '../locales/de/common.json',
  '../locales/de/gantt.json',
  '../locales/de/auth.json',
  '../locales/de/errors.json',
  '../locales/de/admin.json',
  '../locales/de/project.json',
  '../locales/de/workitem.json',
  '../locales/de/workflow.json',
  '../locales/de/search.json',
  '../locales/de/token.json',
];
const files = import.meta.glob('../locales/de/*.json', {
  eager: true,
  import: 'default',
}) as Record<string, Record<string, Record<string, unknown>>>;

test('je Namensraum genau eine Katalogdatei, keine weitere', () => {
  expect(Object.keys(files)).toEqual(expect.arrayContaining(EXPECTED));
  expect(Object.keys(files)).toHaveLength(EXPECTED.length);
});

test('Schlüssel haben die Form bereich.name in camelCase, Werte sind nichtleere Texte', () => {
  const segment = /^[a-z][a-zA-Z0-9]*$/;
  for (const [file, catalog] of Object.entries(files)) {
    expect(Object.keys(catalog).length, file).toBeGreaterThan(0);
    for (const [area, entries] of Object.entries(catalog)) {
      expect(area, file).toMatch(segment);
      for (const [name, value] of Object.entries(entries)) {
        expect(name, `${file}:${area}`).toMatch(segment);
        expect(typeof value, `${file}:${area}.${name}`).toBe('string');
        expect((value as string).trim(), `${file}:${area}.${name}`).not.toBe('');
      }
    }
  }
});
