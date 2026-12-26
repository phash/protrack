import { Decimal, toJson } from '../../api/decimal';

export interface Condition {
  field: string;
  op: string;
  value?: unknown;
}

export type Node = { and: Node[] } | { or: Node[] } | { not: Node } | Condition;

export interface Sort {
  field: string;
  direction?: 'asc' | 'desc';
}

/** Der Teil einer Abfrage, der in der Adresse steht; Seite und Zahl gehören nicht dazu. */
export interface Filter {
  where?: Node;
  sort?: Sort[];
}

/** Längste Adresse hinter dem Pfad; ein längerer Filter bleibt im Verlauf des Browsers. */
export const MAX_ADDRESS = 6000;

/** Grenzen des Servers. Was darüber liegt, lehnte er ab; es soll hier weder Zeilen bauen noch den Stapel füllen. */
export const MAX_DEPTH = 5;
export const MAX_CONDITIONS = 50;
export const MAX_SORTS = 3;

const PREFIX = '#q=';

type JsonObject = Record<string, unknown>;

const isObject = (value: unknown): value is JsonObject =>
  typeof value === 'object' &&
  value !== null &&
  !Array.isArray(value) &&
  !(value instanceof Decimal);

const hasOnly = (value: JsonObject, names: string[]): boolean =>
  Object.keys(value).every((name) => names.includes(name));

export const isCondition = (node: Node): node is Condition => 'field' in node;

class Unreadable extends Error {}

/** Zahlen, die als `number` Stellen oder ihre Schreibweise verlören, bleiben als [Decimal] erhalten. */
function exact(_key: string, value: unknown, context?: { source?: string }): unknown {
  if (typeof value !== 'number') return value;
  const source = context?.source;
  if (source !== undefined && source !== String(value)) return new Decimal(source);
  if (!Number.isFinite(value)) throw new Unreadable();
  return value;
}

function countNames(value: unknown): number {
  if (Array.isArray(value)) return value.reduce<number>((sum, item) => sum + countNames(item), 0);
  if (!isObject(value)) return 0;
  return Object.values(value).reduce<number>((sum, item) => sum + 1 + countNames(item), 0);
}

/** `JSON.parse` behielte von doppelten Namen still den letzten; der Server lehnt sie ab. */
function hasDuplicateNames(text: string, parsed: unknown): boolean {
  const strings = text.matchAll(/"[^"\\]*(?:\\.[^"\\]*)*"(\s*:)?/g);
  return [...strings].filter((match) => match[1] !== undefined).length !== countNames(parsed);
}

/** Eine Bedingung zählt als Ebene; [seen] zählt die Bedingungen des ganzen Baums. */
function toNode(value: unknown, depth: number, seen: { conditions: number }): Node {
  if (!isObject(value) || depth > MAX_DEPTH) throw new Unreadable();
  if ('field' in value) {
    seen.conditions += 1;
    if (seen.conditions > MAX_CONDITIONS) throw new Unreadable();
    const { field, op, value: given } = value;
    if (typeof field !== 'string' || typeof op !== 'string') throw new Unreadable();
    if (!hasOnly(value, ['field', 'op', 'value'])) throw new Unreadable();
    return given === undefined || given === null ? { field, op } : { field, op, value: given };
  }
  if (Object.keys(value).length !== 1) throw new Unreadable();
  if ('not' in value) return { not: toNode(value.not, depth + 1, seen) };
  const children = value.and ?? value.or;
  if (!Array.isArray(children) || children.length === 0) throw new Unreadable();
  const nodes = children.map((child) => toNode(child, depth + 1, seen));
  return 'and' in value ? { and: nodes } : { or: nodes };
}

function toSort(value: unknown): Sort {
  if (!isObject(value) || !hasOnly(value, ['field', 'direction'])) throw new Unreadable();
  const { field, direction } = value;
  if (typeof field !== 'string') throw new Unreadable();
  if (direction === undefined || direction === null) return { field };
  if (direction !== 'asc' && direction !== 'desc') throw new Unreadable();
  return { field, direction };
}

/**
 * Liest einen Filter von außen; null, wenn sein Aufbau nicht stimmt. Felder, Vergleiche und Werte prüft erst, wer die Felder
 * kennt: der Baukasten und der Server.
 */
export function parseFilter(text: string): Filter | null {
  try {
    const parsed: unknown = JSON.parse(text, exact);
    if (!isObject(parsed) || !hasOnly(parsed, ['where', 'sort'])) return null;
    if (hasDuplicateNames(text, parsed)) return null;
    const filter: Filter = {};
    const { where, sort } = parsed;
    if (where !== undefined && where !== null) {
      filter.where = toNode(where, 1, { conditions: 0 });
    }
    if (sort !== undefined && sort !== null) {
      if (!Array.isArray(sort) || sort.length > MAX_SORTS) return null;
      if (sort.length > 0) filter.sort = sort.map(toSort);
    }
    return filter;
  } catch {
    // Kein JSON, ein falscher Knoten oder so tief, dass der Stapel nicht reicht.
    return null;
  }
}

/** Text des Filters, leer ohne Bedingung und Sortierung. */
export const filterText = (filter: Filter): string =>
  filter.where === undefined && filter.sort === undefined ? '' : toJson(filter);

export interface Address {
  hash: string;
  state: { filter: string } | null;
}

export function writeAddress(text: string): Address {
  if (text === '') return { hash: '', state: null };
  const hash = PREFIX + encodeURIComponent(text);
  return hash.length > MAX_ADDRESS ? { hash: '', state: { filter: text } } : { hash, state: null };
}

export interface Read {
  text: string;
  /** null: nicht lesbar. */
  filter: Filter | null;
  /** Der Filter steht nur im Verlauf, nicht in der Adresse. */
  inHistory: boolean;
}

export function readAddress(address: { hash: string; state: unknown }): Read {
  const { hash, state } = address;
  if (hash !== '' && hash !== '#') {
    if (!hash.startsWith(PREFIX)) return { text: hash, filter: null, inHistory: false };
    try {
      const text = decodeURIComponent(hash.slice(PREFIX.length));
      return { text, filter: parseFilter(text), inHistory: false };
    } catch {
      return { text: hash, filter: null, inHistory: false };
    }
  }
  if (isObject(state) && typeof state.filter === 'string') {
    return { text: state.filter, filter: parseFilter(state.filter), inHistory: true };
  }
  return { text: '', filter: {}, inHistory: false };
}
