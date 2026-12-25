import type { Field } from '../fields/fieldApi';

/** Vergleichszeichen des Servers; `== null` und `!= null` heißen hier `empty` und `notEmpty`. */
export type Comparison = '==' | '!=' | '<' | '<=' | '>' | '>=' | 'empty' | 'notEmpty';

/** Art des Gegenwerts; davon hängen Vergleiche und Eingabe ab. */
export type ValueKind =
  | 'role'
  | 'type'
  | 'description'
  | 'text'
  | 'option'
  | 'account'
  | 'boolean'
  | 'number'
  | 'priority'
  | 'today'
  | 'days';

/** Was eine Bedingung prüfen kann. */
export interface Subject {
  id: string;
  kind: ValueKind;
  /** Linke Seite des Vergleichs. */
  expression: string;
  field?: Field;
}

/** Bedingung, wie der Editor sie zusammensetzt. */
export interface ConditionDraft {
  subject: string;
  comparison: Comparison;
  value: string;
}

export type InputProblem = 'incomplete' | 'characters' | 'integer' | 'priorityRange' | 'tooLong';

const MAX_LENGTH = 500;
const INTEGER = /^-?[0-9]{1,18}$/;

const builtIn = (name: string, kind: ValueKind): Subject => ({
  id: name,
  kind,
  expression: `field.${name}`,
});

const FIELD_KINDS = {
  text: 'text',
  number: 'number',
  boolean: 'boolean',
  select: 'option',
  user: 'account',
} as const;

function fieldSubjects(field: Field): Subject[] {
  const name = `cf_${field.key.replaceAll('-', '_')}`;
  const expression = `field.${name}`;
  if (field.dataType === 'multi_select') return [];
  if (field.dataType === 'date') {
    return [
      { id: name, kind: 'today', expression, field },
      {
        id: `until:${name}`,
        kind: 'days',
        expression: `daysBetween(today(), ${expression})`,
        field,
      },
      {
        id: `since:${name}`,
        kind: 'days',
        expression: `daysBetween(${expression}, today())`,
        field,
      },
    ];
  }
  return [{ id: name, kind: FIELD_KINDS[field.dataType], expression, field }];
}

/** Alles Wählbare; eine Mehrfachauswahl lässt der Server in Bedingungen nicht zu. */
export function subjectsOf(fields: Field[]): Subject[] {
  return [
    { id: 'role', kind: 'role', expression: '' },
    builtIn('priority', 'priority'),
    builtIn('owner', 'account'),
    builtIn('reporter', 'account'),
    builtIn('type', 'type'),
    builtIn('has_description', 'description'),
    ...fields.flatMap(fieldSubjects),
  ];
}

const EQUALITY: Comparison[] = ['==', '!='];
const ORDER: Comparison[] = [...EQUALITY, '<', '<=', '>', '>='];
const EMPTINESS: Comparison[] = ['empty', 'notEmpty'];

export function comparisonsOf(kind: ValueKind): Comparison[] {
  switch (kind) {
    case 'role':
      return [];
    case 'type':
    case 'description':
      return EQUALITY;
    case 'days':
      return ORDER;
    case 'number':
    case 'priority':
    case 'today':
      return [...ORDER, ...EMPTINESS];
    default:
      return [...EQUALITY, ...EMPTINESS];
  }
}

/** Ob der Benutzer einen Gegenwert angibt. */
export const needsValue = (kind: ValueKind, comparison: Comparison): boolean =>
  kind !== 'today' && !EMPTINESS.includes(comparison);

function literal(kind: ValueKind, value: string): string {
  switch (kind) {
    case 'today':
      return 'today()';
    case 'number':
    case 'priority':
    case 'days':
      return value.trim();
    case 'boolean':
    case 'description':
      return value;
    default:
      return `'${value}'`;
  }
}

export function write(draft: ConditionDraft, subjects: Subject[]): string {
  const subject = subjects.find((s) => s.id === draft.subject);
  if (subject === undefined) return '';
  if (subject.kind === 'role') return `hasRole('${draft.value}')`;
  if (draft.comparison === 'empty') return `${subject.expression} == null`;
  if (draft.comparison === 'notEmpty') return `${subject.expression} != null`;
  return `${subject.expression} ${draft.comparison} ${literal(subject.kind, draft.value)}`;
}

/** Warum sich die Eingabe so nicht senden lässt; den Rest prüft der Server. */
export function problemOf(draft: ConditionDraft, subjects: Subject[]): InputProblem | null {
  const kind = subjects.find((s) => s.id === draft.subject)?.kind;
  if (kind === undefined) return 'incomplete';
  const { comparison, value } = draft;
  if (needsValue(kind, comparison)) {
    if (value.trim() === '') return 'incomplete';
    if (kind === 'number' || kind === 'priority' || kind === 'days') {
      if (!INTEGER.test(value.trim())) return 'integer';
      const isExact = comparison === '==' || comparison === '!=';
      if (kind === 'priority' && isExact && (Number(value) < 1 || Number(value) > 5)) {
        return 'priorityRange';
      }
    } else if (!/^[ -~]*$/.test(value) || /['\\[\]]|[$#]\{/.test(value)) {
      return 'characters';
    }
  }
  return write(draft, subjects).length > MAX_LENGTH ? 'tooLong' : null;
}

function readValue(kind: ValueKind, text: string): string | null {
  switch (kind) {
    case 'today':
      return text === 'today()' ? '' : null;
    case 'number':
    case 'priority':
    case 'days':
      return INTEGER.test(text) ? text : null;
    case 'boolean':
    case 'description':
      return text === 'true' || text === 'false' ? text : null;
    default:
      return /^'([^']*)'$/.exec(text)?.[1] ?? null;
  }
}

/** Liest eine gespeicherte Bedingung; null, wenn der Editor sie nicht darstellen kann. */
export function read(text: string, subjects: Subject[]): ConditionDraft | null {
  const role = /^ *hasRole\( *'([^']*)' *\) *$/.exec(text)?.[1];
  if (role !== undefined) return { subject: 'role', comparison: '==', value: role };
  const [, left = '', operator = '', right = ''] =
    /^ *([^=!<>]+?) *(==|!=|<=|>=|<|>) *(.+?) *$/.exec(text) ?? [];
  const compact = (expression: string): string => expression.replaceAll(' ', '');
  const subject = subjects.find((s) => s.id !== 'role' && compact(s.expression) === compact(left));
  if (subject === undefined) return null;
  let comparison = operator as Comparison;
  let value: string | null = '';
  if (right === 'null') {
    if (operator !== '==' && operator !== '!=') return null;
    comparison = operator === '==' ? 'empty' : 'notEmpty';
  } else {
    value = readValue(subject.kind, right);
  }
  if (value === null || !comparisonsOf(subject.kind).includes(comparison)) return null;
  const draft = { subject: subject.id, comparison, value };
  return problemOf(draft, subjects) === null ? draft : null;
}
