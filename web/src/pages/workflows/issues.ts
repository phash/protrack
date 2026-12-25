import type { InputProblem } from './conditions';

/** Regel des Servers und ihr Schlüssel im Katalog `workflow:rules`. */
const RULES = {
  too_few_statuses: 'tooFewStatuses',
  too_many_statuses: 'tooManyStatuses',
  too_many_transitions: 'tooManyTransitions',
  no_end_status: 'noEndStatus',
  status_key_duplicate: 'statusKeyDuplicate',
  status_name_invalid: 'statusNameInvalid',
  status_name_characters: 'statusNameCharacters',
  initial_status_unknown: 'initialStatusUnknown',
  initial_status_is_end: 'initialStatusIsEnd',
  end_status_not_done: 'endStatusNotDone',
  open_status_done: 'openStatusDone',
  status_unreachable: 'statusUnreachable',
  end_unreachable: 'endUnreachable',
  transition_key_duplicate: 'transitionKeyDuplicate',
  transition_name_invalid: 'transitionNameInvalid',
  transition_name_characters: 'transitionNameCharacters',
  transition_status_unknown: 'transitionStatusUnknown',
  transition_from_end_status: 'transitionFromEndStatus',
  transition_to_same_status: 'transitionToSameStatus',
} as const;

/** Problem einer Bedingung und sein Schlüssel im Katalog `workflow:problems`. */
const PROBLEMS = {
  not_allowed: 'notAllowed',
  no_field: 'noField',
  field_unknown: 'fieldUnknown',
  field_not_usable: 'fieldNotUsable',
  operator_invalid: 'operatorInvalid',
  value_invalid: 'valueInvalid',
  role_unknown: 'roleUnknown',
} as const;

export type RuleCode = (typeof RULES)[keyof typeof RULES];
export type ProblemCode = (typeof PROBLEMS)[keyof typeof PROBLEMS];

export const ruleCode = (rule: string): RuleCode | null =>
  Object.hasOwn(RULES, rule) ? RULES[rule as keyof typeof RULES] : null;

export const problemCode = (problem: string): ProblemCode | null =>
  Object.hasOwn(PROBLEMS, problem) ? PROBLEMS[problem as keyof typeof PROBLEMS] : null;

/** `input`: von der Oberfläche an der Eingabe erkannt; `unknown`: Schlüssel eines neueren Servers. */
export type Issue = {
  /** Betroffene Zeile des Entwurfs; null: der ganze Workflow. */
  id: string | null;
  /** Noch nicht ausgefüllt; das zeigt der Editor erst nach einem Versuch zu speichern. */
  pending: boolean;
} & (
  | { kind: 'rule'; code: RuleCode }
  | { kind: 'problem'; code: ProblemCode }
  | { kind: 'input'; code: InputProblem }
  | { kind: 'name'; code: 'nameInvalid' }
  | { kind: 'unknown'; code: string }
);

const NAME_RULES: readonly string[] = [
  'statusNameInvalid',
  'statusNameCharacters',
  'transitionNameInvalid',
  'transitionNameCharacters',
];

export const isAboutName = (issue: Issue): boolean => NAME_RULES.includes(issue.code);

export const isAboutCondition = (issue: Issue): boolean =>
  issue.kind === 'problem' || issue.kind === 'input';
