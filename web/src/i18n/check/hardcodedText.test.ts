import { expect, test } from 'vitest';
import indexHtml from '../../../index.html?raw';
import { ALLOWED_FILES, findHardcodedText, findHardcodedTextInHtml } from './hardcodedText';

function rules(jsx: string): string[] {
  const source = `export const P = (p: { ok: boolean; n: number; t: (key: string) => string }) => (\n  ${jsx}\n);\n`;
  return findHardcodedText('/src/Probe.tsx', source).map((finding) => finding.rule);
}

function htmlRules(html: string): string[] {
  return findHardcodedTextInHtml('/index.html', html).map((finding) => finding.rule);
}

test('Text als JSX-Kind wird gemeldet, mit Zeile und Wortlaut', () => {
  const findings = findHardcodedText(
    '/src/Probe.tsx',
    'export const P = () => (\n  <p>Speichern</p>\n);\n',
  );
  expect(findings).toEqual([
    { file: '/src/Probe.tsx', line: 2, rule: 'jsx-text', text: 'Speichern' },
  ]);
});

test('Literal als JSX-Ausdruck wird gemeldet, auch in Zweigen', () => {
  expect(rules("<p>{'Speichern'}</p>")).toEqual(['jsx-expression']);
  expect(rules('<p>{`Speichern`}</p>')).toEqual(['jsx-expression']);
  expect(rules("<p>{p.ok && 'Fertig'}</p>")).toEqual(['jsx-expression']);
  expect(rules("<p>{p.ok ? 'Ja' : 'Nein'}</p>")).toEqual(['jsx-expression', 'jsx-expression']);
});

test('Literal in Verkettung und Template-Einschub wird gemeldet', () => {
  expect(rules("<p>{'Speichern' + p.n}</p>")).toEqual(['jsx-expression']);
  expect(rules("<p>{p.n + ' Stück'}</p>")).toEqual(['jsx-expression']);
  expect(rules("<p>{`${'Speichern'}`}</p>")).toEqual(['jsx-expression']);
  expect(rules("<img alt={'Logo ' + p.n} />")).toEqual(['jsx-attribute']);
  expect(rules('<p>{p.n + 1}</p>')).toEqual([]);
  expect(rules("<p>{`${p.t('common:app.title')}`}</p>")).toEqual([]);
});

test('Textattribute werden gemeldet', () => {
  expect(rules('<img alt="Logo" />')).toEqual(['jsx-attribute']);
  expect(rules("<button aria-label={'Schließen'} />")).toEqual(['jsx-attribute']);
  expect(rules('<input placeholder="Suche" />')).toEqual(['jsx-attribute']);
});

test('erlaubte Formen ergeben keinen Befund', () => {
  expect(rules("<p>{p.t('common:app.title')}</p>")).toEqual([]);
  expect(rules('<p>{p.n} / 100 %</p>')).toEqual([]);
  expect(rules('<div className="row" data-testid="row" id="a" />')).toEqual([]);
});

test('HTML: Text in title und body wird gemeldet, leeres Gerüst nicht', () => {
  expect(
    htmlRules('<!doctype html><html><head><title>ProTrack</title></head><body></body></html>'),
  ).toEqual(['jsx-text']);
  expect(
    findHardcodedTextInHtml(
      '/index.html',
      '<!doctype html><html><head><title></title></head><body><noscript>Bitte JavaScript</noscript></body></html>',
    ),
  ).toHaveLength(1);
  expect(htmlRules(indexHtml)).toEqual([]);
});

test('die Ausnahmeliste enthält genau die erzeugten Testdaten', () => {
  expect(ALLOWED_FILES).toEqual(['/src/gantt/sampleData.ts']);
});
