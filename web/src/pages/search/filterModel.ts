import { Decimal, formatDecimal, parseDecimal } from '../../api/decimal';
import type { QueryField, QueryOption } from './queryApi';
import {
  isCondition,
  MAX_CONDITIONS,
  type Condition,
  type Filter,
  type Node,
  type Sort,
} from './queryUrl';

/** Entwurf des Filters, wie ihn der Baukasten zeigt: Zeilen und eine Ebene Gruppen. */
export interface Draft {
  /** Inhalt des Suchfelds; gilt immer zusätzlich zu den Bedingungen. */
  text: string;
  combine: Combine;
  items: (Row | Group)[];
  sort: SortRow[];
  /** Baum, den der Baukasten nicht zeigen kann; er wird unverändert gesendet, die Angaben darüber sind dann leer. */
  tree: Node | null;
}

export type Combine = 'and' | 'or';

export interface Group {
  key: number;
  combine: Combine;
  rows: Row[];
}

export interface Row {
  key: number;
  /** Leer, solange keines gewählt ist. */
  field: string;
  op: string;
  input: Input;
  /** Gesetzt, sobald eine fehlende Angabe als Fehler gilt, also nach dem ersten Suchen. */
  checked: boolean;
}

export type Input =
  | { kind: 'none' }
  | { kind: 'ids'; ids: string[] }
  | { kind: 'people'; ids: string[] }
  | { kind: 'text'; text: string }
  /** Eine Zahl oder mehrere mit Semikolon, wie eingetippt. */
  | { kind: 'numbers'; text: string }
  | { kind: 'days'; days: Day[] }
  | { kind: 'flag'; flag: boolean | null }
  /**
   * [typed] ist eine eingetippte, noch nicht übernommene Nummer; solange sie dasteht, gilt [id] nicht. [failure] ist der Text,
   * warum es zu ihr kein Ticket gibt.
   */
  | { kind: 'ticket'; id: string | null; typed: string; failure: string | null }
  | { kind: 'change'; by: string; principal: string | null; from: string; to: string }
  /** Hier nicht darstellbar; geht unverändert hinaus. */
  | { kind: 'raw'; value: unknown };

export type Day = { mode: 'date'; date: string } | { mode: 'today'; days: string };

export interface SortRow {
  key: number;
  field: string;
  direction: 'asc' | 'desc';
}

/** Was über Konten bekannt ist. */
export interface People {
  /** Eine `Map`, denn gefragt wird mit IDs aus der Adresse: An einem Objekt fände `constructor` etwas. */
  names: ReadonlyMap<string, string>;
  /** Ob [names] jedes wählbare Konto enthält; null: noch nicht geladen. */
  complete: boolean | null;
}

export type ProblemCode =
  | 'chooseField'
  | 'missing'
  | 'ticketMissing'
  | 'ticketTyped'
  | 'fieldGone'
  | 'operatorGone'
  | 'optionGone'
  | 'numberInvalid'
  | 'integerInvalid'
  | 'daysInvalid'
  | 'notEditable'
  | 'statusGone'
  | 'typeGone'
  | 'projectGone'
  | 'accountGone'
  | 'accountUnknown';

export interface Problem {
  code: ProblemCode;
  /** Mit diesem Fehler wird nicht gesucht. */
  blocks: boolean;
}

/** Stelle in der gesendeten Abfrage und der Schlüssel ihrer Zeile. */
export type Paths = [path: string, key: number][];

/** Schlüssel des Suchfelds in [Paths]; Zeilen beginnen bei 1. */
export const TEXT_KEY = 0;

export const CATEGORIES = ['open', 'in_progress', 'done'];
export const ACTORS = ['human', 'agent', 'system'];
export const ME = 'me';

const LIST_OPS = ['in', 'notIn', 'hasAny', 'hasAll', 'hasNone'];
const EMPTY_OPS = ['empty', 'notEmpty'];
const INSTANT = /^\d{4}-\d\d-\d\dT\d\d:\d\d(:\d\d(\.\d+)?)?(Z|[+-]\d\d:\d\d)$/;

let lastKey = TEXT_KEY;
const nextKey = (): number => (lastKey += 1);

export const isGroup = (item: Row | Group): item is Group => 'rows' in item;
export const rowsOf = (draft: Draft): Row[] =>
  draft.items.flatMap((item) => (isGroup(item) ? item.rows : [item]));

export const emptyDraft = (): Draft => ({
  text: '',
  combine: 'and',
  items: [],
  sort: [],
  tree: null,
});

export const newRow = (): Row => ({
  key: nextKey(),
  field: '',
  op: '',
  input: { kind: 'none' },
  checked: false,
});

export const newGroup = (): Group => ({ key: nextKey(), combine: 'or', rows: [newRow()] });

export const newSort = (): SortRow => ({ key: nextKey(), field: 'title', direction: 'asc' });

/** Vergleich mit mehreren Werten, zu dem auch der mit einem gehört. */
const MANY: ReadonlyMap<string, string> = new Map([
  ['eq', 'in'],
  ['ne', 'notIn'],
]);

const joinsOne = ({ dataType }: QueryField): boolean =>
  ['id', 'status_category', 'select', 'user'].includes(dataType);

/** Vergleiche zur Wahl. Wo man Werte ankreuzt, ist „ist“ ein Vergleich, gleich wie viele Werte es sind. */
export const operatorsOf = (info: QueryField): string[] =>
  joinsOne(info) ? info.ops.filter((op) => !info.ops.includes(MANY.get(op) ?? '')) : info.ops;

function emptyInput(info: QueryField, op: string): Input {
  if (EMPTY_OPS.includes(op)) return { kind: 'none' };
  switch (info.dataType) {
    case 'id':
    case 'status_category':
    case 'select':
    case 'multi_select':
      return { kind: 'ids', ids: [] };
    case 'user':
      return { kind: 'people', ids: [] };
    case 'text':
    case 'search':
      return { kind: 'text', text: '' };
    case 'integer':
    case 'number':
      return { kind: 'numbers', text: '' };
    case 'date':
      return { kind: 'days', days: [{ mode: 'date', date: '' }] };
    case 'boolean':
      return { kind: 'flag', flag: null };
    case 'ticket':
      return { kind: 'ticket', id: null, typed: '', failure: null };
    case 'changes':
      return { kind: 'change', by: '', principal: null, from: '', to: '' };
    default:
      return { kind: 'raw', value: undefined };
  }
}

export function withField(row: Row, info: QueryField): Row {
  const op = operatorsOf(info)[0] ?? '';
  return { ...row, field: info.field, op, input: emptyInput(info, op), checked: false };
}

/** Behält den Wert, soweit er zum neuen Vergleich passt. */
export function withOperator(row: Row, info: QueryField, op: string): Row {
  const empty = emptyInput(info, op);
  const kept = row.input.kind === empty.kind ? row.input : empty;
  const input =
    kept.kind === 'days' && op !== 'in' ? { ...kept, days: kept.days.slice(0, 1) } : kept;
  return { ...row, op, input };
}

/** Eine Wahl im Baukasten: ein Wert oder alle gleichnamigen. */
export interface Choice {
  ids: string[];
  /** null: Diesen Wert gibt es nicht mehr. */
  name: string | null;
  archived: boolean;
  /** Gesetzt, wenn nur einer von mehreren gleichnamigen gewählt ist: sein Workflow, sein Projekt oder leer. */
  detail: string | null;
}

/**
 * Wahlen eines Felds. Gleichnamige Typen und Status sind eine Wahl. Nennt eine Adresse nur einen davon, steht er zusätzlich
 * einzeln da: Als ganze Wahl gezeigt fände der Filter mehr, als in der Adresse steht.
 */
export function choicesOf(info: QueryField, selected: string[]): Choice[] {
  const options: Pick<QueryOption, 'id' | 'name' | 'archived'>[] =
    info.dataType === 'status_category'
      ? CATEGORIES.map((id) => ({ id, name: id, archived: false }))
      : info.options;
  const merges = info.field === 'type' || info.field === 'status';
  const choices: Choice[] = [];
  for (const { id, name, archived } of options) {
    const twin = merges ? choices.find((choice) => choice.name === name) : undefined;
    if (twin === undefined) choices.push({ ids: [id], name, archived, detail: null });
    else {
      twin.ids.push(id);
      twin.archived &&= archived;
    }
  }
  const single = choices.flatMap((choice) => {
    const chosen = choice.ids.filter((id) => selected.includes(id));
    if (chosen.length === 0 || chosen.length === choice.ids.length) return [];
    return chosen.map((id) => {
      const option = info.options.find((o) => o.id === id);
      const detail = [option?.workflow, option?.project].filter(Boolean).join(', ');
      return { ...choice, ids: [id], detail };
    });
  });
  const unknown = selected
    .filter((id) => !options.some((option) => option.id === id))
    .map((id) => ({ ids: [id], name: null, archived: false, detail: null }));
  return [...choices, ...single, ...unknown];
}

const isText = (value: unknown): value is string => typeof value === 'string';

function numberText(value: unknown): string | null {
  const text =
    value instanceof Decimal ? value.text : typeof value === 'number' ? String(value) : '';
  return /^-?\d+(\.\d+)?$/.test(text) ? text.replace('.', ',') : null;
}

function isDate(text: string): boolean {
  if (!/^\d{4}-\d\d-\d\d$/.test(text)) return false;
  const date = new Date(`${text}T00:00:00Z`);
  return !Number.isNaN(date.getTime()) && date.toISOString().startsWith(text);
}

function readDay(value: unknown): Day | null {
  if (isText(value)) return isDate(value) ? { mode: 'date', date: value } : null;
  if (typeof value !== 'object' || value === null || Object.keys(value).length !== 1) return null;
  const { today } = value as { today?: unknown };
  return typeof today === 'number' && Number.isInteger(today)
    ? { mode: 'today', days: String(today) }
    : null;
}

function readChange(value: unknown): Input | null {
  if (typeof value !== 'object' || value === null || Array.isArray(value)) return null;
  const parts = Object.entries(value).filter(([, part]) => part !== null);
  if (
    !parts.every(([name, part]) => ['by', 'principal', 'from', 'to'].includes(name) && isText(part))
  ) {
    return null;
  }
  const { by, principal, from, to } = Object.fromEntries(parts) as Record<string, string>;
  // Leer hieße im Baukasten „beliebig“; der Server lehnt es ab, und das soll so bleiben.
  if (principal === '') return null;
  if (by !== undefined && !ACTORS.includes(by)) return null;
  const isInstant = (text: string | undefined): boolean =>
    text === undefined || (INSTANT.test(text) && !Number.isNaN(Date.parse(text)));
  if (!isInstant(from) || !isInstant(to)) return null;
  return {
    kind: 'change',
    by: by ?? '',
    principal: principal ?? null,
    from: from ?? '',
    to: to ?? '',
  };
}

/** Jeder Wert gelesen oder null, wenn einer nicht passt. */
function readAll<T>(values: unknown[], read: (value: unknown) => T | null): T[] | null {
  const all = values.map(read);
  return all.length > 0 && all.every((item): item is T & {} => item !== null) ? all : null;
}

/** Wert einer Bedingung in der Form des Baukastens; null, wenn er sich darin nicht ohne Verlust zeigen lässt. */
function readInput(info: QueryField, { op, value }: Condition): Input | null {
  if (!info.ops.includes(op)) return null;
  if (EMPTY_OPS.includes(op)) return value === undefined ? { kind: 'none' } : null;
  if (LIST_OPS.includes(op) !== Array.isArray(value)) return null;
  const values: unknown[] = Array.isArray(value) ? value : [value];
  const texts = readAll(values, (item) => (isText(item) ? item : null));
  switch (emptyInput(info, op).kind) {
    case 'ids':
      if (info.dataType === 'status_category' && !texts?.every((id) => CATEGORIES.includes(id))) {
        return null;
      }
      return texts && { kind: 'ids', ids: texts };
    case 'people':
      return texts && { kind: 'people', ids: texts };
    case 'text':
      return isText(value) ? { kind: 'text', text: value } : null;
    case 'numbers': {
      const numbers = readAll(values, numberText);
      return numbers && { kind: 'numbers', text: numbers.join('; ') };
    }
    case 'days': {
      const days = readAll(values, readDay);
      return days && { kind: 'days', days };
    }
    case 'flag':
      return typeof value === 'boolean' ? { kind: 'flag', flag: value } : null;
    case 'ticket':
      return isText(value) ? { kind: 'ticket', id: value, typed: '', failure: null } : null;
    case 'change':
      return readChange(value);
    default:
      return null;
  }
}

function readRow(condition: Condition, fields: QueryField[]): Row {
  const { field, op, value } = condition;
  const info = fields.find((f) => f.field === field);
  const input = info === undefined ? null : readInput(info, condition);
  const row = { key: nextKey(), field, checked: true };
  if (info === undefined || input === null) return { ...row, op, input: { kind: 'raw', value } };
  const many = MANY.get(op);
  const joined = many !== undefined && joinsOne(info) && info.ops.includes(many);
  return { ...row, op: joined ? many : op, input };
}

type Located = [node: Node, path: string];

const childrenOf = (node: Node, path: string): { combine: Combine; nodes: Located[] } | null => {
  const combine = 'and' in node ? 'and' : 'or' in node ? 'or' : null;
  if (combine === null) return null;
  const children = (node as Record<Combine, Node[]>)[combine];
  return { combine, nodes: children.map((child, i) => [child, `${path}.${combine}[${i}]`]) };
};

const isSearchText = (node: Node): node is Condition & { value: string } =>
  isCondition(node) && node.field === 'text' && node.op === 'matches' && isText(node.value);

/** Zeilen und Gruppen zu [nodes]; null, wenn ein Knoten tiefer reicht. */
function readItems(
  nodes: Located[],
  fields: QueryField[],
): { items: (Row | Group)[]; paths: Paths } | null {
  const paths: Paths = [];
  const items: (Row | Group)[] = [];
  const toRow = (condition: Condition, path: string): Row => {
    const row = readRow(condition, fields);
    paths.push([path, row.key]);
    return row;
  };
  for (const [node, path] of nodes) {
    if (isCondition(node)) {
      items.push(toRow(node, path));
      continue;
    }
    const group = childrenOf(node, path);
    if (group === null) return null;
    const rows: Row[] = [];
    for (const [child, childPath] of group.nodes) {
      if (!isCondition(child)) return null;
      rows.push(toRow(child, childPath));
    }
    items.push({ key: nextKey(), combine: group.combine, rows });
  }
  return { items, paths };
}

function readTree(
  where: Node,
  fields: QueryField[],
): { draft: Pick<Draft, 'text' | 'combine' | 'items'>; paths: Paths } | null {
  let top = childrenOf(where, 'where');
  if (top === null) {
    if (!isCondition(where)) return null;
    top = { combine: 'and', nodes: [[where, 'where']] };
  }
  let text = '';
  const textPaths: Paths = [];
  if (top.combine === 'and') {
    const found = top.nodes.find(([node]) => isSearchText(node));
    if (found !== undefined && isSearchText(found[0])) {
      text = found[0].value;
      textPaths.push([found[1], TEXT_KEY]);
      const nodes = top.nodes.filter((located) => located !== found);
      const [rest] = nodes;
      const inner = nodes.length === 1 && rest !== undefined ? childrenOf(...rest) : null;
      // So schreibt [writeDraft] Suchtext und „eine davon“.
      top = inner?.combine === 'or' ? inner : { combine: 'and', nodes };
    }
  }
  const read = readItems(top.nodes, fields);
  if (read === null) return null;
  const { items, paths } = read;
  return { draft: { text, combine: top.combine, items }, paths: [...textPaths, ...paths] };
}

function readSort(sort: Sort): SortRow {
  const direction = sort.direction ?? (sort.field === 'relevance' ? 'desc' : 'asc');
  return { key: nextKey(), field: sort.field, direction };
}

/** Entwurf zu einem Filter aus der Adresse, mit den Stellen seiner Zeilen in genau diesem Filter. */
export function readDraft(filter: Filter, fields: QueryField[]): { draft: Draft; paths: Paths } {
  const sort = (filter.sort ?? []).map(readSort);
  const sortPaths = sort.map((row, i): Paths[number] => [`sort[${i}]`, row.key]);
  const { where } = filter;
  if (where === undefined) return { draft: { ...emptyDraft(), sort }, paths: sortPaths };
  const read = readTree(where, fields);
  if (read === null) return { draft: { ...emptyDraft(), sort, tree: where }, paths: sortPaths };
  return { draft: { ...read.draft, sort, tree: null }, paths: [...read.paths, ...sortPaths] };
}

const numbersIn = (text: string, op: string): string[] =>
  op === 'in' ? text.split(';').filter((part) => part.trim() !== '') : [text];

const DAYS = /^\s*-?\d{1,9}\s*$/;

function inputProblem(row: Row, info: QueryField): ProblemCode | null {
  const { input, op } = row;
  switch (input.kind) {
    case 'ids':
    case 'people':
      return input.ids.length === 0 ? 'missing' : null;
    case 'text':
      return input.text.trim() === '' ? 'missing' : null;
    case 'numbers': {
      const parts = numbersIn(input.text, op);
      if (parts.every((part) => part.trim() === '')) return 'missing';
      const numbers = parts.map(parseDecimal);
      if (numbers.includes(null)) return 'numberInvalid';
      const isWhole = numbers.every((number) => !number?.text.includes('.'));
      return info.dataType === 'integer' && !isWhole ? 'integerInvalid' : null;
    }
    case 'days':
      if (input.days.some((day) => (day.mode === 'date' ? day.date : day.days.trim()) === '')) {
        return 'missing';
      }
      return input.days.every((day) => day.mode === 'date' || DAYS.test(day.days))
        ? null
        : 'daysInvalid';
    case 'flag':
      return input.flag === null ? 'missing' : null;
    case 'ticket':
      if (input.typed.trim() !== '') return 'ticketTyped';
      return input.id === null ? 'ticketMissing' : null;
    case 'change':
      return input.by === '' && input.principal === null && input.from === '' && input.to === ''
        ? 'missing'
        : null;
    default:
      return null;
  }
}

const GONE: ReadonlyMap<string, ProblemCode> = new Map([
  ['project', 'projectGone'],
  ['type', 'typeGone'],
  ['status', 'statusGone'],
]);

/** Was der Suche nicht im Weg steht, an der Zeile aber gesagt werden muss: Der Filter findet weniger, als er vermuten lässt. */
function notice(row: Row, info: QueryField, people: People): ProblemCode | null {
  const { input } = row;
  if (input.kind === 'raw') return 'notEditable';
  if (input.kind === 'ids' && info.dataType === 'id') {
    const isKnown = (id: string): boolean => info.options.some((option) => option.id === id);
    return input.ids.every(isKnown) ? null : (GONE.get(info.field) ?? null);
  }
  const accounts =
    input.kind === 'people'
      ? input.ids
      : input.kind === 'change' && input.principal !== null
        ? [input.principal]
        : [];
  if (accounts.every((id) => id === ME || people.names.has(id))) return null;
  if (people.complete === null) return null;
  return people.complete ? 'accountGone' : 'accountUnknown';
}

/** Das Erste, was an einer Zeile nicht stimmt. */
export function check(row: Row, fields: QueryField[], people: People): Problem | null {
  const blocking = (code: ProblemCode): Problem => ({ code, blocks: true });
  if (row.field === '') return blocking('chooseField');
  const info = fields.find((f) => f.field === row.field);
  if (info === undefined) return blocking('fieldGone');
  if (!info.ops.includes(row.op)) return blocking('operatorGone');
  const { input } = row;
  if (
    input.kind === 'ids' &&
    (info.dataType === 'select' || info.dataType === 'multi_select') &&
    input.ids.some((id) => !info.options.some((option) => option.id === id))
  ) {
    return blocking('optionGone');
  }
  const wrong = inputProblem(row, info);
  if (wrong !== null) return blocking(wrong);
  const code = notice(row, info, people);
  return code === null ? null : { code, blocks: false };
}

function writeInput(input: Input, op: string): unknown {
  switch (input.kind) {
    case 'none':
      return undefined;
    case 'ids':
    case 'people':
      return input.ids;
    case 'text':
      return input.text;
    case 'numbers':
      return numbersIn(input.text, op).map((part) => {
        const decimal = parseDecimal(part);
        // Als `number`, wo dabei nichts verloren geht: dieselbe Form wie nach dem Lesen aus der Adresse.
        const number = Number(decimal?.text);
        return formatDecimal(number) === decimal?.text.replace('.', ',') ? number : decimal;
      });
    case 'days':
      return input.days.map((day) =>
        day.mode === 'date' ? day.date : { today: Number(day.days) },
      );
    case 'flag':
      return input.flag;
    case 'ticket':
      return input.id;
    case 'change': {
      const { by, principal, from, to } = input;
      const parts = Object.entries({ by, principal, from, to });
      return Object.fromEntries(parts.filter(([, part]) => part !== '' && part !== null));
    }
    case 'raw':
      return input.value;
  }
}

function writeRow({ field, op, input }: Row, fields: QueryField[]): Condition {
  let value = writeInput(input, op);
  let sentOp = op;
  if (Array.isArray(value) && input.kind !== 'raw') {
    const info = fields.find((f) => f.field === field);
    const single = [...MANY.keys()].find((one) => MANY.get(one) === op);
    if (value.length === 1 && single !== undefined && info !== undefined && joinsOne(info)) {
      sentOp = single;
    }
    if (!LIST_OPS.includes(sentOp)) value = value[0];
  }
  return value === undefined ? { field, op: sentOp } : { field, op: sentOp, value };
}

/** Filter zum Entwurf, mit den Stellen der Zeilen darin. Nur für Entwürfe ohne sperrenden Fehler nach [check]. */
export function writeDraft(draft: Draft, fields: QueryField[]): { filter: Filter; paths: Paths } {
  const paths: Paths = [];
  const filter: Filter = {};
  const { text, combine, items, sort, tree } = draft;
  const hasText = text.trim() !== '';
  const textNode: Condition = { field: 'text', op: 'matches', value: text };

  function writeItems(at: string, offset: number): Node[] {
    return items.map((item, i) => {
      const path = `${at}.${combine}[${i + offset}]`;
      if (!isGroup(item)) {
        paths.push([path, item.key]);
        return writeRow(item, fields);
      }
      const rows = item.rows.map((row, j) => {
        paths.push([`${path}.${item.combine}[${j}]`, row.key]);
        return writeRow(row, fields);
      });
      return item.combine === 'and' ? { and: rows } : { or: rows };
    });
  }

  if (tree !== null) {
    filter.where = tree;
  } else if (items.length === 0) {
    if (hasText) {
      filter.where = textNode;
      paths.push(['where', TEXT_KEY]);
    }
  } else {
    if (hasText) paths.push(['where.and[0]', TEXT_KEY]);
    if (combine === 'and') {
      const nodes = writeItems('where', hasText ? 1 : 0);
      filter.where = { and: hasText ? [textNode, ...nodes] : nodes };
    } else {
      const either = { or: writeItems(hasText ? 'where.and[1]' : 'where', 0) };
      filter.where = hasText ? { and: [textNode, either] } : either;
    }
  }
  if (sort.length > 0) {
    filter.sort = sort.map(({ field, direction }) => ({ field, direction }));
    sort.forEach((row, i) => paths.push([`sort[${i}]`, row.key]));
  }
  return { filter, paths };
}

/** Ersetzt die Zeile mit [key]; ohne sie bleibt der Entwurf, wie er ist. */
/** Ändert eine Zeile; ohne Wirkung bleibt es derselbe Entwurf, denn ein neuer gälte als geändert. */
export function changeRow(draft: Draft, key: number, change: (row: Row) => Row): Draft {
  const old = rowsOf(draft).find((row) => row.key === key);
  if (old === undefined || change(old) === old) return draft;
  const one = (row: Row): Row => (row.key === key ? change(row) : row);
  const items = draft.items.map((item) =>
    isGroup(item) ? { ...item, rows: item.rows.map(one) } : one(item),
  );
  return { ...draft, items };
}

export const countConditions = (draft: Draft): number =>
  rowsOf(draft).length + (draft.text.trim() === '' ? 0 : 1);

export const isTooLarge = (draft: Draft): boolean => countConditions(draft) > MAX_CONDITIONS;

function textsIn(node: Node): { all: number; required: number } {
  if (isCondition(node)) {
    const count = node.field === 'text' ? 1 : 0;
    return { all: count, required: count };
  }
  const isAnd = 'and' in node;
  const children = isAnd ? node.and : 'or' in node ? node.or : [node.not];
  const counts = children.map(textsIn);
  return {
    all: counts.reduce((sum, count) => sum + count.all, 0),
    required: isAnd ? counts.reduce((sum, count) => sum + count.required, 0) : 0,
  };
}

/**
 * Ergänzt „Automatisch“: nach Relevanz, wo der Server es erlaubt, also mit genau einem Suchtext, der für alle Treffer gilt.
 * Sonst bleibt es bei seiner Vorgabe, Projekt und Nummer. In der Adresse steht das nie.
 */
export function withAutoSort(filter: Filter): Filter {
  if (filter.sort !== undefined || filter.where === undefined) return filter;
  const { all, required } = textsIn(filter.where);
  if (all !== 1 || required !== 1) return filter;
  return { ...filter, sort: [{ field: 'relevance', direction: 'desc' }] };
}

/** Schlüssel der Zeile, zu der eine vom Server genannte Stelle gehört. */
export function keyAt(paths: Paths, path: string): number | null {
  const found = paths.find(
    ([start]) => path === start || path.startsWith(`${start}.`) || path.startsWith(`${start}[`),
  );
  return found?.[1] ?? null;
}
