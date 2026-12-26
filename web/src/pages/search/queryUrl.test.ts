import { expect, test } from 'vitest';
import { toJson } from '../../api/decimal';
import { filterText, MAX_ADDRESS, parseFilter, readAddress, writeAddress } from './queryUrl';

const CONDITION = { field: 'title', op: 'contains', value: 'a "b" & 100 % ä#' };

/** Gültige Bedingung unter [levels] Ebenen `not`. */
const nested = (levels: number): string =>
  `{"where":${'{"not":'.repeat(levels)}{"field":"owner","op":"empty"}${'}'.repeat(levels)}}`;
const wide = (count: number): string =>
  `{"where":{"and":[${Array(count).fill('{"field":"owner","op":"empty"}').join(',')}]}}`;
const sorts = (count: number): string =>
  `{"sort":[${Array(count).fill('{"field":"title"}').join(',')}]}`;

function there(text: string) {
  const { hash, state } = writeAddress(text);
  return readAddress({ hash, state });
}

test('ein Filter kommt über die Adresse unverändert zurück', () => {
  const filter = {
    where: { and: [CONDITION, { or: [{ not: CONDITION }, { field: 'owner', op: 'empty' }] }] },
    sort: [{ field: 'priority', direction: 'desc' as const }],
  };
  const text = filterText(filter);
  expect(writeAddress(text).hash).toMatch(/^#q=%7B/);
  expect(there(text)).toEqual({ text, filter, inHistory: false });
});

test('ohne Filter bleibt die Adresse leer', () => {
  expect(filterText({})).toBe('');
  expect(writeAddress('')).toEqual({ hash: '', state: null });
  expect(readAddress({ hash: '', state: null })).toEqual({
    text: '',
    filter: {},
    inHistory: false,
  });
});

test('Zahlen behalten jede Stelle und ihre Schreibweise', () => {
  const text =
    '{"where":{"field":"custom:x","op":"in","value":[0.30000000000000001,1.0,12345678901234567890]}}';
  const { filter } = there(text);
  expect(toJson(filter)).toBe(text);
});

test('null gilt als nicht angegeben, wie auf dem Server', () => {
  expect(parseFilter('{"where":{"field":"owner","op":"empty","value":null},"sort":null}')).toEqual({
    where: { field: 'owner', op: 'empty' },
  });
});

test.each([
  ['kein JSON', '{'],
  ['kein Objekt', '[]'],
  ['null', 'null'],
  ['unbekannte Angabe', '{"wo":{}}'],
  ['Seite und Zahl gehören nicht in die Adresse', '{"limit":200}'],
  ['Knoten ohne Inhalt', '{"where":{}}'],
  ['zwei Arten in einem Knoten', '{"where":{"and":[],"or":[]}}'],
  ['leere Gruppe', '{"where":{"and":[]}}'],
  ['Gruppe ohne Liste', '{"where":{"and":{"field":"a","op":"eq"}}}'],
  ['unbekannte Art', '{"where":{"xor":[{"field":"a","op":"eq"}]}}'],
  ['Bedingung ohne Vergleich', '{"where":{"field":"title"}}'],
  ['Feld ist kein Text', '{"where":{"field":1,"op":"eq"}}'],
  ['unbekannte Angabe an der Bedingung', '{"where":{"field":"a","op":"eq","x":1}}'],
  ['doppeltes Feld', '{"where":{"field":"title","op":"eq","value":"a","value":"b"}}'],
  ['Zahl als Knoten', '{"where":1.0}'],
  ['Sortierung ohne Feld', '{"sort":[{"direction":"asc"}]}'],
  ['unbekannte Richtung', '{"sort":[{"field":"title","direction":"up"}]}'],
  ['tief über den Stapel hinaus', nested(20_000)],
  ['eine Ebene zu viel', nested(5)],
  ['eine Bedingung zu viel', wide(51)],
  ['eine Sortierung zu viel', sorts(4)],
])('nicht lesbar: %s', (_name, text) => {
  expect(parseFilter(text)).toBeNull();
});

test.each(['#foo', '#q=', '#q=%', '#q=%7B', '#q=%E4', '#x=1&q=%7B%7D'])(
  'die Adresse „%s“ ist nicht lesbar und wirft nichts',
  (hash) => {
    expect(readAddress({ hash, state: null }).filter).toBeNull();
  },
);

test.each([{ filter: 5 }, 'x', 7, { other: 1 }])(
  'fremder Zustand im Verlauf zählt nicht',
  (state) => {
    expect(readAddress({ hash: '', state })).toEqual({ text: '', filter: {}, inHistory: false });
  },
);

test('über 6 000 Zeichen bleibt der Filter nur im Verlauf', () => {
  const of = (length: number) =>
    filterText({ where: { field: 'title', op: 'eq', value: 'a'.repeat(length) } });
  const overhead = writeAddress(of(0)).hash.length;
  const fits = of(MAX_ADDRESS - overhead);
  expect(writeAddress(fits).hash).toHaveLength(MAX_ADDRESS);
  expect(there(fits).inHistory).toBe(false);
  const long = of(MAX_ADDRESS - overhead + 1);
  expect(writeAddress(long)).toEqual({ hash: '', state: { filter: long } });
  expect(there(long)).toMatchObject({ text: long, inHistory: true });
});

test('bis zu den Grenzen des Servers ist ein Filter lesbar', () => {
  for (const text of [nested(4), wide(50), sorts(3)]) expect(parseFilter(text)).not.toBeNull();
});
