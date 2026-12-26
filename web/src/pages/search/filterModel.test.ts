import { expect, test } from 'vitest';
import { toJson } from '../../api/decimal';
import { customField, FIELDS } from '../../test/query';
import {
  check,
  choicesOf,
  emptyDraft,
  isGroup,
  keyAt,
  newRow,
  operatorsOf,
  readDraft,
  rowsOf,
  TEXT_KEY,
  withAutoSort,
  withField,
  writeDraft,
  type Row,
} from './filterModel';
import { parseFilter, type Filter } from './queryUrl';

const parse = (where: unknown): Filter => parseFilter(JSON.stringify({ where }))!;
const read = (where: unknown, fields = FIELDS) => readDraft(parse(where), fields);
const back = (where: unknown) => writeDraft(read(where).draft, FIELDS).filter.where;
const info = (name: string) => FIELDS.find((f) => f.field === name)!;
const only = (where: unknown, fields = FIELDS): Row => rowsOf(read(where, fields).draft)[0]!;

const OWN = { field: 'owner', op: 'eq', value: 'me' };
const NO_OWNER = { field: 'owner', op: 'empty' };
const TEXT = { field: 'text', op: 'matches', value: 'drucker -toner' };

test.each([
  { field: 'type', op: 'eq', value: 't-bug' },
  { field: 'type', op: 'notIn', value: ['t-bug', 't-story'] },
  { field: 'statusCategory', op: 'in', value: ['open', 'in_progress'] },
  { field: 'owner', op: 'ne', value: 'me' },
  { field: 'owner', op: 'in', value: ['me', 'u-1'] },
  NO_OWNER,
  { field: 'number', op: 'in', value: [1, 2, 30] },
  { field: 'priority', op: 'ge', value: 3 },
  { field: 'title', op: 'contains', value: ' 50 % ' },
  { field: 'parent', op: 'under', value: 'w-1' },
  { field: 'changed', op: 'matches', value: { by: 'agent' } },
  {
    field: 'changed',
    op: 'matches',
    value: { principal: 'u-1', from: '2026-12-01T00:00:00.5+01:00', to: '2026-12-02T00:00:00Z' },
  },
  { field: 'custom:color', op: 'ne', value: 'o-red' },
  { field: 'custom:tags', op: 'hasNone', value: ['o-a', 'o-b'] },
  { field: 'custom:effort', op: 'lt', value: -1.5 },
  { field: 'custom:due', op: 'in', value: ['2026-12-31', { today: -7 }] },
  { field: 'custom:paid', op: 'eq', value: false },
  { field: 'custom:note', op: 'eq', value: 'x' },
])('jeder Datentyp geht durch den Baukasten hin und zurück: $field $op', (condition) => {
  expect(back({ and: [condition] })).toEqual({ and: [condition] });
});

test('Suchtext, Verknüpfung und Gruppen gehen hin und zurück', () => {
  const group = { or: [OWN, NO_OWNER] };
  expect(back(TEXT)).toEqual(TEXT);
  expect(back({ and: [TEXT, OWN, group] })).toEqual({ and: [TEXT, OWN, group] });
  expect(back({ or: [OWN, { and: [NO_OWNER, TEXT] }] })).toEqual({
    or: [OWN, { and: [NO_OWNER, TEXT] }],
  });
  const either = read({ and: [TEXT, group] }).draft;
  expect(either).toMatchObject({ text: 'drucker -toner', combine: 'or' });
  expect(either.items.some(isGroup)).toBe(false);
  expect(writeDraft(either, FIELDS).filter.where).toEqual({ and: [TEXT, group] });
});

test('der Suchtext wandert nur aus „alle“ in das Suchfeld, nie aus „eine davon“', () => {
  const { draft } = read({ or: [TEXT, OWN] });
  expect(draft.text).toBe('');
  expect(draft.items).toHaveLength(2);
  expect(read({ and: [OWN, TEXT, TEXT] }).draft).toMatchObject({ text: 'drucker -toner' });
});

test.each([
  { not: OWN },
  { and: [{ not: OWN }] },
  { and: [{ or: [{ and: [OWN, OWN] }, OWN] }, OWN] },
])('ein Baum, den der Baukasten nicht zeigt, bleibt unverändert', (where) => {
  const { draft } = read(where);
  expect(draft.items).toEqual([]);
  expect(toJson(draft.tree)).toBe(JSON.stringify(where));
  expect(writeDraft(draft, FIELDS).filter.where).toEqual(where);
});

test('gleichnamige Status sind eine Wahl und werden mit allen IDs gesendet', () => {
  const status = info('status');
  expect(choicesOf(status, []).map((c) => c.ids)).toEqual([['s-open-1', 's-open-2'], ['s-done']]);
  const row = { ...withField(newRow(), status), checked: true };
  const draft = {
    ...emptyDraft(),
    items: [
      { ...row, op: 'notIn', input: { kind: 'ids' as const, ids: ['s-open-1', 's-open-2'] } },
    ],
  };
  expect(writeDraft(draft, FIELDS).filter.where).toEqual({
    and: [{ field: 'status', op: 'notIn', value: ['s-open-1', 's-open-2'] }],
  });
});

test('nennt die Adresse nur einen von zwei gleichnamigen Status, bleibt es bei dem einen', () => {
  const row = only({ field: 'status', op: 'eq', value: 's-open-2' });
  const extra = choicesOf(info('status'), ['s-open-2']).find((c) => c.detail !== null);
  expect(extra).toMatchObject({ ids: ['s-open-2'], name: 'Offen', detail: 'Lieferung' });
  expect(row.input).toEqual({ kind: 'ids', ids: ['s-open-2'] });
});

test('gleichnamige Projekte und Auswahlwerte bleiben getrennt', () => {
  const twins = [...info('type').options, { ...info('type').options[0]!, id: 't-2' }];
  expect(choicesOf({ ...info('project'), options: twins }, [])).toHaveLength(3);
  expect(choicesOf({ ...info('type'), options: twins }, [])).toHaveLength(2);
});

test.each([
  ['fieldGone', true, { field: 'custom:gone', op: 'eq', value: 'x' }],
  ['operatorGone', true, { field: 'reporter', op: 'empty' }],
  ['optionGone', true, { field: 'custom:color', op: 'in', value: ['o-red', 'o-gone'] }],
  ['statusGone', false, { field: 'status', op: 'eq', value: 's-gone' }],
  ['typeGone', false, { field: 'type', op: 'eq', value: 't-gone' }],
  ['projectGone', false, { field: 'project', op: 'eq', value: 'p-gone' }],
  ['accountGone', false, { field: 'owner', op: 'eq', value: 'u-gone' }],
  ['notEditable', false, { field: 'changed', op: 'matches', value: { token: 'x' } }],
  [
    'notEditable',
    false,
    { field: 'changed', op: 'matches', value: { by: 'agent', principal: '' } },
  ],
  ['accountGone', false, { field: 'owner', op: 'eq', value: '__proto__' }],
  ['accountGone', false, { field: 'changed', op: 'matches', value: { principal: 'constructor' } }],
  ['operatorGone', true, { field: 'owner', op: 'constructor', value: 'me' }],
  ['notEditable', false, { field: 'custom:due', op: 'eq', value: '2026-02-30' }],
  ['notEditable', false, { field: 'priority', op: 'eq', value: 'x' }],
])('%s an der Zeile, sperrt die Suche: %s', (code, blocks, condition) => {
  const people = { names: new Map(), complete: true };
  expect(check(only(condition), FIELDS, people)).toEqual({ code, blocks });
  // Was hier nicht darstellbar ist, geht unverändert hinaus.
  expect(back({ and: [condition] })).toEqual({ and: [condition] });
});

test('ein Konto außerhalb der ersten 50 heißt unbekannt, nicht gelöscht; ein bekanntes gar nichts', () => {
  const row = only({ field: 'owner', op: 'eq', value: 'u-1' });
  expect(check(row, FIELDS, { names: new Map(), complete: false })?.code).toBe('accountUnknown');
  expect(check(row, FIELDS, { names: new Map(), complete: null })).toBeNull();
  expect(check(row, FIELDS, { names: new Map([['u-1', 'Mia']]), complete: true })).toBeNull();
});

test('unfertige und falsche Eingaben sperren die Suche', () => {
  const people = { names: new Map(), complete: true };
  const row = (name: string, input: Row['input'], op?: string): Row => {
    const base = withField(newRow(), info(name));
    return { ...base, input, op: op ?? base.op };
  };
  const code = (r: Row) => check(r, FIELDS, people)?.code;
  expect(code(newRow())).toBe('chooseField');
  expect(code(withField(newRow(), info('type')))).toBe('missing');
  expect(code(row('title', { kind: 'text', text: ' ' }))).toBe('missing');
  expect(code(row('custom:effort', { kind: 'numbers', text: '1.000' }))).toBe('numberInvalid');
  expect(code(row('custom:effort', { kind: 'numbers', text: '1; 2' }))).toBe('numberInvalid');
  expect(code(row('custom:effort', { kind: 'numbers', text: '1,5; 2' }, 'in'))).toBeUndefined();
  expect(code(row('priority', { kind: 'numbers', text: '1,5' }))).toBe('integerInvalid');
  expect(code(row('custom:due', { kind: 'days', days: [{ mode: 'today', days: 'x' }] }))).toBe(
    'daysInvalid',
  );
  expect(code(row('changed', { kind: 'change', by: '', principal: null, from: '', to: '' }))).toBe(
    'missing',
  );
});

test('ein anderes Feld beginnt mit seinem ersten Vergleich; ist und ist nicht gelten für einen und mehrere Werte', () => {
  expect(operatorsOf(info('owner'))).toEqual(['in', 'notIn', 'empty', 'notEmpty']);
  expect(operatorsOf(info('custom:effort'))).toContain('eq');
  expect(withField(newRow(), info('custom:tags')).op).toBe('hasAny');
});

test('ein Feld mit fremdem Datentyp steht als nicht bearbeitbar da', () => {
  const odd = customField('odd', 'Neu', 'geo', ['near']);
  const row = only({ field: 'custom:odd', op: 'near', value: [1] }, [...FIELDS, odd]);
  expect(check(row, [...FIELDS, odd], { names: new Map(), complete: true })?.code).toBe(
    'notEditable',
  );
});

test('Fehlerpfade führen zur Zeile, in gelesenen wie in geschriebenen Bäumen', () => {
  const status = { field: 'status', op: 'in', value: ['s-open-1', 's-open-2'] };
  const { draft, paths } = read({ and: [OWN, { or: [NO_OWNER, status] }, TEXT] });
  const [own, empty, row] = rowsOf(draft);
  expect(keyAt(paths, 'where.and[0].field')).toBe(own?.key);
  expect(keyAt(paths, 'where.and[1].or[0].value')).toBe(empty?.key);
  expect(keyAt(paths, 'where.and[1].or[1].value[1]')).toBe(row?.key);
  expect(keyAt(paths, 'where.and[2].value')).toBe(TEXT_KEY);
  expect(keyAt(paths, 'where.and[10].value')).toBeNull();
  expect(keyAt(paths, 'where')).toBeNull();
  // Geschrieben steht der Suchtext vorn; die Pfade verschieben sich mit.
  const written = writeDraft(draft, FIELDS).paths;
  expect(keyAt(written, 'where.and[0].value')).toBe(TEXT_KEY);
  expect(keyAt(written, 'where.and[2].or[1].value[1]')).toBe(row?.key);
  const bare = read(OWN);
  expect(keyAt(bare.paths, 'where.value')).toBe(rowsOf(bare.draft)[0]?.key);
});

test('Sortierung geht hin und zurück; ohne Richtung gilt die Vorgabe des Servers', () => {
  const { draft, paths } = readDraft(
    parseFilter('{"sort":[{"field":"title"},{"field":"relevance"}]}')!,
    FIELDS,
  );
  expect(draft.sort.map((s) => s.direction)).toEqual(['asc', 'desc']);
  expect(keyAt(paths, 'sort[1].field')).toBe(draft.sort[1]?.key);
  expect(writeDraft(draft, FIELDS).filter.sort).toEqual([
    { field: 'title', direction: 'asc' },
    { field: 'relevance', direction: 'desc' },
  ]);
});

test('archiviert heißt eine Wahl nur, wenn alle gleichnamigen es sind', () => {
  const status = info('status');
  const [first, second] = status.options;
  const with_ = (a: boolean, b: boolean) =>
    choicesOf(
      {
        ...status,
        options: [
          { ...first!, archived: a },
          { ...second!, archived: b },
        ],
      },
      [],
    )[0]?.archived;
  expect([with_(true, false), with_(false, true), with_(true, true)]).toEqual([false, false, true]);
});

test('nach Relevanz wird von selbst nur sortiert, wo der Server es erlaubt', () => {
  const auto = (filter: object) => withAutoSort(parseFilter(JSON.stringify(filter))!).sort;
  const relevance = [{ field: 'relevance', direction: 'desc' }];
  expect(auto({ where: TEXT })).toEqual(relevance);
  expect(auto({ where: { and: [OWN, { and: [TEXT] }] } })).toEqual(relevance);
  expect(auto({ where: { and: [TEXT, TEXT] } })).toBeUndefined();
  expect(auto({ where: { and: [TEXT, { not: TEXT }] } })).toBeUndefined();
  expect(auto({ where: { or: [TEXT, OWN] } })).toBeUndefined();
  expect(auto({ where: { not: TEXT } })).toBeUndefined();
  expect(auto({ where: OWN })).toBeUndefined();
  expect(auto({ where: TEXT, sort: [{ field: 'title' }] })).toEqual([{ field: 'title' }]);
});
