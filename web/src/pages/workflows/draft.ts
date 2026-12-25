import { problemOf, write, type ConditionDraft, type Subject } from './conditions';
import type { Issue, RuleCode } from './issues';
import { itemKey } from './keys';
import type { Category, ModelStatus, WorkflowModel } from './workflowApi';

export interface StatusRow {
  /** Bleibt gleich, auch ohne Schlüssel und beim Umbenennen. */
  id: string;
  /** null: entsteht beim Speichern aus dem Namen. */
  key: string | null;
  /** Gespeicherter Stand; null: auf dem Server noch unbekannt. */
  stored: ModelStatus | null;
  name: string;
  /** Gilt nur für offene Status; ein End-Status ist immer `done`. */
  category: Category;
  isEnd: boolean;
  /** Ein gespeicherter Status bleibt bis zum Speichern sichtbar, damit sich das Entfernen zurücknehmen lässt. */
  removed: boolean;
}

export interface TransitionRow {
  id: string;
  key: string | null;
  name: string;
  /** ID der Statuszeile. */
  from: string;
  /** ID der Statuszeile, leer: noch nicht gewählt. */
  to: string;
  /** Text: unverändert wie gespeichert. Objekt: im Editor zusammengesetzt. */
  condition: string | ConditionDraft | null;
  storedCondition: string | null;
}

/** Entwurf des ganzen Workflows; jede Änderung liefert einen neuen, unveränderte Zeilen bleiben dasselbe Objekt. */
export interface Draft {
  name: string;
  /** ID der Statuszeile. */
  initial: string;
  statuses: StatusRow[];
  transitions: TransitionRow[];
  /** Zählt neue Zeilen. */
  added: number;
}

// Getrennte Anfänge: Status und Übergang dürfen denselben Schlüssel haben.
const statusId = (key: string): string => `s-${key}`;
const transitionId = (key: string): string => `t-${key}`;

/** [isStored]: Der Server kennt die Status schon, im Gegensatz zu Vorlage und Kopie. */
export function toDraft(name: string, model: WorkflowModel, isStored: boolean): Draft {
  return {
    name,
    initial: statusId(model.initial),
    statuses: model.statuses.map((status) => ({
      id: statusId(status.key),
      key: status.key,
      stored: isStored ? status : null,
      name: status.name,
      category: status.category,
      isEnd: status.isEnd,
      removed: false,
    })),
    transitions: model.transitions.map((t) => ({
      id: transitionId(t.key),
      key: t.key,
      name: t.name,
      from: statusId(t.from),
      to: statusId(t.to),
      condition: t.condition,
      storedCondition: t.condition,
    })),
    added: 0,
  };
}

export const keptStatuses = (draft: Draft): StatusRow[] => draft.statuses.filter((s) => !s.removed);

/** Ohne die Übergänge von und zu entfernten Status; sie kommen mit dem Status zurück. */
export function keptTransitions(draft: Draft): TransitionRow[] {
  const removed = new Set(draft.statuses.filter((s) => s.removed).map((s) => s.id));
  return draft.transitions.filter((t) => !removed.has(t.from) && !removed.has(t.to));
}

export const categoryOf = (status: StatusRow): Category =>
  status.isEnd ? 'done' : status.category;

export function addStatus(draft: Draft): { draft: Draft; id: string } {
  const id = statusId(`new-${draft.added}`);
  const row: StatusRow = {
    id,
    key: null,
    stored: null,
    name: '',
    category: 'in_progress',
    isEnd: false,
    removed: false,
  };
  return { id, draft: { ...draft, added: draft.added + 1, statuses: [...draft.statuses, row] } };
}

export function addTransition(draft: Draft, from: string): { draft: Draft; id: string } {
  const id = transitionId(`new-${draft.added}`);
  const row: TransitionRow = {
    id,
    key: null,
    name: '',
    from,
    to: '',
    condition: null,
    storedCondition: null,
  };
  return {
    id,
    draft: { ...draft, added: draft.added + 1, transitions: [...draft.transitions, row] },
  };
}

export const changeStatus = (draft: Draft, id: string, values: Partial<StatusRow>): Draft => ({
  ...draft,
  statuses: draft.statuses.map((s) => (s.id === id ? { ...s, ...values } : s)),
});

export const changeTransition = (
  draft: Draft,
  id: string,
  values: Partial<TransitionRow>,
): Draft => ({
  ...draft,
  transitions: draft.transitions.map((t) => (t.id === id ? { ...t, ...values } : t)),
});

export function removeStatus(draft: Draft, id: string): Draft {
  if (draft.statuses.find((s) => s.id === id)?.stored) {
    return changeStatus(draft, id, { removed: true });
  }
  return {
    ...draft,
    statuses: draft.statuses.filter((s) => s.id !== id),
    transitions: draft.transitions.filter((t) => t.from !== id && t.to !== id),
  };
}

export const removeTransition = (draft: Draft, id: string): Draft => ({
  ...draft,
  transitions: draft.transitions.filter((t) => t.id !== id),
});

function moved<T>(all: T[], siblings: T[], row: T, step: -1 | 1): T[] | null {
  const neighbour = siblings[siblings.indexOf(row) + step];
  if (neighbour === undefined) return null;
  // Tauschen statt Verschieben: Was dazwischen liegt, behält seinen Platz, und der Schritt zurück stellt den alten Stand her.
  return all.map((other) => (other === row ? neighbour : other === neighbour ? row : other));
}

export interface Move {
  draft: Draft;
  /** Ab 1. */
  position: number;
  total: number;
}

/** Verschiebt eine Zeile um einen Platz, einen Übergang unter denen desselben Status; null am Rand. */
export function move(draft: Draft, id: string, step: -1 | 1): Move | null {
  const status = draft.statuses.find((s) => s.id === id);
  if (status !== undefined) {
    const siblings = keptStatuses(draft);
    const statuses = moved(draft.statuses, siblings, status, step);
    if (statuses === null) return null;
    const position = siblings.indexOf(status) + 1 + step;
    return { draft: { ...draft, statuses }, position, total: siblings.length };
  }
  const transition = draft.transitions.find((t) => t.id === id);
  if (transition === undefined) return null;
  const siblings = keptTransitions(draft).filter((t) => t.from === transition.from);
  const transitions = moved(draft.transitions, siblings, transition, step);
  if (transitions === null) return null;
  const position = siblings.indexOf(transition) + 1 + step;
  return { draft: { ...draft, transitions }, position, total: siblings.length };
}

const conditionText = (row: TransitionRow, subjects: Subject[]): string | null =>
  typeof row.condition === 'object' && row.condition !== null
    ? write(row.condition, subjects)
    : row.condition;

export interface BuiltModel {
  model: WorkflowModel;
  /** Schlüssel, die für neue Status entstanden sind. */
  created: string[];
  /** Zeile zu jedem gesendeten Schlüssel, für die Verstöße in der Antwort. */
  statusRows: Map<string, string>;
  transitionRows: Map<string, string>;
}

/** Modell zum Senden. [reserved] sind weitere Statusschlüssel, die ein neuer Status nicht bekommen darf. */
export function toModel(
  draft: Draft,
  subjects: Subject[],
  reserved: ReadonlySet<string>,
): BuiltModel {
  const existing = (rows: { key: string | null }[]): string[] =>
    rows.flatMap((row) => (row.key === null ? [] : [row.key]));
  const takenStatuses = new Set([...reserved, ...existing(draft.statuses)]);
  const takenTransitions = new Set(existing(draft.transitions));
  const created: string[] = [];
  const statusKeys = new Map<string, string>();
  const statusRows = new Map<string, string>();
  const transitionRows = new Map<string, string>();
  const statuses = keptStatuses(draft).map((row) => {
    const key = row.key ?? itemKey(row.name, 'status', takenStatuses);
    if (row.key === null) created.push(key);
    takenStatuses.add(key);
    statusKeys.set(row.id, key);
    statusRows.set(key, row.id);
    return { key, name: row.name.trim(), category: categoryOf(row), isEnd: row.isEnd };
  });
  const transitions = keptTransitions(draft).map((row) => {
    const key = row.key ?? itemKey(row.name, 'transition', takenTransitions);
    takenTransitions.add(key);
    transitionRows.set(key, row.id);
    return {
      key,
      name: row.name.trim(),
      from: statusKeys.get(row.from) ?? '',
      to: statusKeys.get(row.to) ?? '',
      condition: conditionText(row, subjects),
    };
  });
  const initial = statusKeys.get(draft.initial) ?? '';
  return { model: { initial, statuses, transitions }, created, statusRows, transitionRows };
}

/**
 * Ob sich mehr ändert als Name und Kategorie von Status. Eine neue Version entsteht in beiden Fällen, aber nur der Aufbau bleibt für
 * laufende Tickets der alte; Name und Kategorie gelten überall sofort.
 */
export function hasNewStructure(before: Draft, after: Draft, subjects: Subject[]): boolean {
  const structure = (draft: Draft): string =>
    JSON.stringify([
      draft.initial,
      keptStatuses(draft).map((s) => s.id),
      keptTransitions(draft).map((t) => [
        t.id,
        t.name.trim(),
        t.from,
        t.to,
        conditionText(t, subjects),
      ]),
    ]);
  return structure(before) !== structure(after);
}

/** Ob Schließen etwas verwürfe; zurückgenommene Änderungen zählen nicht. */
export function hasChanges(before: Draft, after: Draft, subjects: Subject[]): boolean {
  const content = ({ name, initial, statuses, transitions }: Draft): string =>
    JSON.stringify([
      name,
      initial,
      statuses,
      transitions.map((row) => ({ ...row, condition: conditionText(row, subjects) })),
    ]);
  return content(before) !== content(after);
}

/** Neue Namen der gespeicherten Status, deren Name oder Kategorie sich ändert; das gilt sofort für alle Tickets. */
export const renamedStatuses = (draft: Draft): string[] =>
  keptStatuses(draft)
    .filter(
      (s) =>
        s.stored !== null &&
        (s.stored.name !== s.name.trim() || s.stored.category !== categoryOf(s)),
    )
    .map((s) => s.name.trim());

const MAX_NAME = 100;
/** Was XML 1.0 tragen kann; halbe Ersatzpaare fallen mit `u` in die Lücke ab U+D800. */
const XML_TEXT = /^[\t\n\r\u{20}-\u{D7FF}\u{E000}-\u{FFFD}\u{10000}-\u{10FFFF}]*$/u;

type NameProblem = 'characters' | 'long' | 'empty';

function nameProblem(raw: string): NameProblem | null {
  const name = raw.trim();
  if (!XML_TEXT.test(name)) return 'characters';
  if (/^[\s\p{Cc}]*$/u.test(name)) return 'empty';
  return [...name].length > MAX_NAME ? 'long' : null;
}

function reachable(start: Iterable<string>, ways: [string, string][]): Set<string> {
  const next = new Map<string, string[]>();
  for (const [from, to] of ways) next.set(from, [...(next.get(from) ?? []), to]);
  const seen = new Set(start);
  // Eine Menge läuft auch über das, was unterwegs hinzukommt.
  for (const id of seen) for (const to of next.get(id) ?? []) seen.add(to);
  return seen;
}

/** Dieselben Regeln wie der Server (Spec S1-3, 6.1), soweit der Browser sie kennt; der Server bleibt maßgeblich. */
export function check(draft: Draft, subjects: Subject[]): Issue[] {
  const issues: Issue[] = [];
  const rule = (code: RuleCode, id: string | null = null, pending = false): void => {
    issues.push({ kind: 'rule', code, id, pending });
  };
  const statuses = keptStatuses(draft);
  const transitions = keptTransitions(draft);

  const title = nameProblem(draft.name);
  if (title !== null) {
    issues.push({ kind: 'name', code: 'nameInvalid', id: NAME_ID, pending: title === 'empty' });
  }
  if (statuses.length < 2) rule('tooFewStatuses');
  if (statuses.length > 50) rule('tooManyStatuses');
  if (transitions.length > 200) rule('tooManyTransitions');

  for (const s of statuses) {
    const problem = nameProblem(s.name);
    if (problem === 'characters') rule('statusNameCharacters', s.id);
    else if (problem !== null) rule('statusNameInvalid', s.id, problem === 'empty');
    if (!s.isEnd && s.category === 'done') rule('openStatusDone', s.id);
  }
  const known = new Set(statuses.map((s) => s.id));
  const ends = new Set(statuses.filter((s) => s.isEnd).map((s) => s.id));
  if (!known.has(draft.initial)) rule('initialStatusUnknown');
  if (ends.has(draft.initial)) rule('initialStatusIsEnd', draft.initial);
  if (ends.size === 0) rule('noEndStatus');

  for (const t of transitions) {
    const problem = nameProblem(t.name);
    if (problem === 'characters') rule('transitionNameCharacters', t.id);
    else if (problem !== null) rule('transitionNameInvalid', t.id, problem === 'empty');
    if (!known.has(t.to)) rule('transitionStatusUnknown', t.id, true);
    if (ends.has(t.from)) rule('transitionFromEndStatus', t.id);
    if (t.from === t.to) rule('transitionToSameStatus', t.id);
    if (typeof t.condition === 'object' && t.condition !== null) {
      const code = problemOf(t.condition, subjects);
      if (code !== null) {
        issues.push({ kind: 'input', code, id: t.id, pending: code === 'incomplete' });
      }
    }
  }

  const ways = transitions
    .filter((t) => known.has(t.to) && !ends.has(t.from))
    .map((t): [string, string] => [t.from, t.to]);
  const reached = known.has(draft.initial) ? reachable([draft.initial], ways) : known;
  const leading =
    ends.size > 0
      ? reachable(
          ends,
          ways.map(([from, to]) => [to, from]),
        )
      : known;
  for (const id of known) {
    if (!reached.has(id)) rule('statusUnreachable', id);
    if (!leading.has(id)) rule('endUnreachable', id);
  }
  return issues;
}

/** Steht in [Issue.id] für den Namen des Workflows. */
export const NAME_ID = 'name';
