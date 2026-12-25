import { expect, test } from 'vitest';
import { COLOR, EFFORT, NOTE } from '../../test/fields';
import type { Field } from '../fields/fieldApi';
import { comparisonsOf, problemOf, read, subjectsOf, write } from './conditions';

const make = (key: string, dataType: string): Field =>
  ({ ...NOTE, id: `f-${key}`, key, name: key, dataType }) as Field;
const FIELDS = [
  NOTE as Field,
  EFFORT as Field,
  COLOR as Field,
  make('due-date', 'date'),
  make('urgent', 'boolean'),
  make('tester', 'user'),
  make('tags', 'multi_select'),
];
const subjects = subjectsOf(FIELDS);

test.each([
  ["hasRole('lead')", { subject: 'role', comparison: '==', value: 'lead' }],
  ['field.priority >= 3', { subject: 'priority', comparison: '>=', value: '3' }],
  ['field.owner != null', { subject: 'owner', comparison: 'notEmpty', value: '' }],
  ["field.reporter == 'u-1'", { subject: 'reporter', comparison: '==', value: 'u-1' }],
  ["field.type != 'bug'", { subject: 'type', comparison: '!=', value: 'bug' }],
  [
    'field.has_description == true',
    { subject: 'has_description', comparison: '==', value: 'true' },
  ],
  ["field.cf_note == 'a < b'", { subject: 'cf_note', comparison: '==', value: 'a < b' }],
  ['field.cf_effort < -12', { subject: 'cf_effort', comparison: '<', value: '-12' }],
  ["field.cf_color == 'o-red'", { subject: 'cf_color', comparison: '==', value: 'o-red' }],
  ['field.cf_urgent != false', { subject: 'cf_urgent', comparison: '!=', value: 'false' }],
  ["field.cf_tester == 'u-2'", { subject: 'cf_tester', comparison: '==', value: 'u-2' }],
  ['field.cf_due_date <= today()', { subject: 'cf_due_date', comparison: '<=', value: '' }],
  ['field.cf_due_date == null', { subject: 'cf_due_date', comparison: 'empty', value: '' }],
  [
    'daysBetween(today(), field.cf_due_date) < 7',
    { subject: 'until:cf_due_date', comparison: '<', value: '7' },
  ],
  [
    'daysBetween(field.cf_due_date, today()) >= 1',
    { subject: 'since:cf_due_date', comparison: '>=', value: '1' },
  ],
])('%s wird gelesen und gleich wieder geschrieben', (text, draft) => {
  expect(read(text, subjects)).toEqual(draft);
  expect(problemOf(read(text, subjects)!, subjects)).toBeNull();
  expect(write(read(text, subjects)!, subjects)).toBe(text);
});

test.each([
  '3 <= field.priority',
  "field.cf_gone == 'x'",
  "field.cf_effort == 'text'",
  'field.cf_tags == null',
  'field.priority < null',
  'field.type == null',
  'daysBetween(now(), field.cf_due_date) < 7',
  "field.cf_note == ''",
  'field.priority == 3 and true',
])('nicht darstellbar: %s', (text) => {
  expect(read(text, subjects)).toBeNull();
});

test('Mehrfachauswahl steht nicht zur Wahl, Datum in drei Formen', () => {
  const ids = subjects.map((s) => s.id);
  expect(ids).not.toContain('cf_tags');
  expect(ids).toEqual(
    expect.arrayContaining(['cf_due_date', 'until:cf_due_date', 'since:cf_due_date']),
  );
});

test('Vergleiche je Datentyp', () => {
  const of = (id: string) => comparisonsOf(subjects.find((s) => s.id === id)!.kind);
  const all = ['==', '!=', '<', '<=', '>', '>='];
  expect(of('role')).toEqual([]);
  expect(of('type')).toEqual(['==', '!=']);
  expect(of('has_description')).toEqual(['==', '!=']);
  expect(of('cf_note')).toEqual(['==', '!=', 'empty', 'notEmpty']);
  expect(of('cf_color')).toEqual(['==', '!=', 'empty', 'notEmpty']);
  expect(of('cf_urgent')).toEqual(['==', '!=', 'empty', 'notEmpty']);
  expect(of('priority')).toEqual([...all, 'empty', 'notEmpty']);
  expect(of('cf_effort')).toEqual([...all, 'empty', 'notEmpty']);
  expect(of('cf_due_date')).toEqual([...all, 'empty', 'notEmpty']);
  expect(of('until:cf_due_date')).toEqual(all);
});

test.each([
  ['cf_note', '==', 'Müller', 'characters'],
  ['cf_note', '==', "it's", 'characters'],
  ['cf_note', '==', 'a\\b', 'characters'],
  ['cf_note', '==', 'a[0]', 'characters'],
  ['cf_note', '==', 'a${b', 'characters'],
  ['cf_note', '==', '  ', 'incomplete'],
  ['cf_note', '==', 'x'.repeat(482), 'tooLong'],
  ['cf_effort', '<', '1,5', 'integer'],
  ['cf_effort', '<', '1'.repeat(19), 'integer'],
  ['cf_effort', '<', '', 'incomplete'],
  ['priority', '==', '6', 'priorityRange'],
  ['priority', '!=', '0', 'priorityRange'],
  ['role', '==', '', 'incomplete'],
] as const)('%s %s „%s“ wird an der Eingabe abgewiesen', (subject, comparison, value, problem) => {
  expect(problemOf({ subject, comparison, value }, subjects)).toBe(problem);
});

test('Priorität außerhalb von 1 bis 5 ist nur bei gleich und ungleich falsch', () => {
  expect(problemOf({ subject: 'priority', comparison: '<', value: '6' }, subjects)).toBeNull();
});
