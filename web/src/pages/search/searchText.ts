import { useCallback } from 'react';
import { useTranslation } from 'react-i18next';
import { ApiError } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import type { QueryField } from './queryApi';

const FIELD_NAMES = [
  'project',
  'type',
  'status',
  'statusCategory',
  'owner',
  'reporter',
  'number',
  'priority',
  'title',
  'parent',
  'text',
  'changed',
] as const;

/** Liefert eine Funktion, die ein Feld benennt; ein festes Feld, das diese Oberfläche noch nicht kennt, mit seinem Schlüssel. */
export function useFieldName(): (info: QueryField) => string {
  const { t } = useTranslation(['search']);
  return ({ field, name }) => {
    const known = FIELD_NAMES.find((fixed) => fixed === field);
    return name ?? (known === undefined ? field : t(`search:fields.${known}`));
  };
}

const RANGES = {
  lt: 'less',
  le: 'lessOrEqual',
  gt: 'greater',
  ge: 'greaterOrEqual',
  empty: 'empty',
  notEmpty: 'notEmpty',
} as const;

const OPERATORS = {
  eq: 'is',
  ne: 'isNot',
  notIn: 'isNot',
  contains: 'contains',
  under: 'under',
  matches: 'matches',
  hasAny: 'hasAny',
  hasAll: 'hasAll',
  hasNone: 'hasNone',
} as const;

/** Liefert eine Funktion, die einen Vergleich in Worten nennt. */
export function useOperatorName(): (info: QueryField, op: string) => string {
  const { t } = useTranslation(['search', 'workflow']);
  return ({ dataType }, op) => {
    if (op === 'in') {
      // Zum Ankreuzen genügt „ist“; es gilt dort für einen wie für mehrere Werte.
      const isTyped = ['integer', 'number', 'date'].includes(dataType);
      return isTyped ? t('search:operators.isOneOf') : t('search:operators.is');
    }
    if (Object.hasOwn(RANGES, op)) {
      const name = RANGES[op as keyof typeof RANGES];
      return dataType === 'date'
        ? t(`workflow:dateOperators.${name}`)
        : t(`workflow:operators.${name}`);
    }
    if (Object.hasOwn(OPERATORS, op)) {
      return t(`search:operators.${OPERATORS[op as keyof typeof OPERATORS]}`);
    }
    return op;
  };
}

const PROBLEMS = [
  'wrongType',
  'unknownProperty',
  'missing',
  'notANode',
  'empty',
  'tooDeep',
  'tooMany',
  'tooLong',
  'invalidCharacters',
  'unknownOperator',
  'operatorNotAllowed',
  'unexpectedValue',
  'invalidValue',
  'unknownOption',
  'outOfRange',
  'unknownSort',
  'duplicateSort',
  'relevanceNotAllowed',
] as const;

/** Liefert eine Funktion, die einen Fehler einer Abfrage nennt, bei `query.invalid` mit der Art aus `problem`. */
export function useQueryErrorText(): (error: unknown) => string {
  const { t } = useTranslation(['search']);
  const errorText = useErrorText();
  return useCallback(
    (error) => {
      const problem =
        error instanceof ApiError && error.key === 'query.invalid'
          ? PROBLEMS.find((known) => known === error.problem.problem)
          : undefined;
      return problem === undefined ? errorText(error) : t(`search:problems.${problem}`);
    },
    [t, errorText],
  );
}

/** Stelle im Filter, die der Server nennt. */
export const pathOf = (error: unknown): string | null =>
  error instanceof ApiError && typeof error.problem.path === 'string' ? error.problem.path : null;
