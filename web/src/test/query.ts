import type { QueryField, QueryOption, SearchRow } from '../pages/search/queryApi';

/** Beispiele nach dem JSON-Vertrag der Abfragen (`/work-items/query…`). */
const option = (id: string, name: string, more: Partial<QueryOption> = {}): QueryOption => ({
  id,
  name,
  archived: false,
  category: null,
  workflow: null,
  project: null,
  ...more,
});

const CHOICE = ['eq', 'ne', 'in', 'notIn'];
const NUMBER = ['eq', 'ne', 'in', 'lt', 'le', 'gt', 'ge'];
const EMPTY = ['empty', 'notEmpty'];

const field = (
  name: string,
  dataType: string,
  ops: string[],
  options: QueryOption[] = [],
): QueryField => ({ field: name, name: null, dataType, ops, options });

export const customField = (
  id: string,
  name: string,
  dataType: string,
  ops: string[],
  options: QueryOption[] = [],
): QueryField => ({ field: `custom:${id}`, name, dataType, ops: [...ops, ...EMPTY], options });

/** Felder eines Projekts, mit gleichnamigen Status zweier Workflows. */
export const FIELDS: QueryField[] = [
  field('project', 'id', CHOICE, [option('p-1', 'Papier')]),
  field('type', 'id', CHOICE, [option('t-story', 'Story'), option('t-bug', 'Bug')]),
  field('status', 'id', CHOICE, [
    option('s-open-1', 'Offen', { category: 'open', workflow: 'Einfach' }),
    option('s-open-2', 'Offen', { category: 'open', workflow: 'Lieferung' }),
    option('s-done', 'Erledigt', { category: 'done', workflow: 'Einfach' }),
  ]),
  field('statusCategory', 'status_category', CHOICE),
  field('owner', 'user', [...CHOICE, ...EMPTY]),
  field('reporter', 'user', CHOICE),
  field('number', 'integer', NUMBER),
  field('priority', 'integer', [...NUMBER, ...EMPTY]),
  field('title', 'text', ['eq', 'contains']),
  field('parent', 'ticket', ['eq', 'under', ...EMPTY]),
  field('text', 'search', ['matches']),
  field('changed', 'changes', ['matches']),
  customField('color', 'Farbe', 'select', CHOICE, [
    option('o-red', 'Rot'),
    option('o-blue', 'Blau', { archived: true }),
  ]),
  customField(
    'tags',
    'Merkmale',
    'multi_select',
    ['hasAny', 'hasAll', 'hasNone'],
    [option('o-a', 'A'), option('o-b', 'B')],
  ),
  customField('effort', 'Aufwand', 'number', NUMBER),
  customField('due', 'Abnahme', 'date', NUMBER),
  customField('paid', 'Bezahlt', 'boolean', ['eq', 'ne']),
  customField('note', 'Notiz', 'text', ['eq', 'contains']),
];

export const ticket = (number: number, more: Partial<SearchRow> = {}): SearchRow => ({
  id: `w-${number}`,
  projectKey: 'PT',
  number,
  title: `Ticket ${number}`,
  type: { id: 't-story', name: 'Story' },
  parent: null,
  status: { id: 's-open-1', name: 'Offen', category: 'open' },
  priority: null,
  owner: null,
  ...more,
});
