import { useId, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import type { Account } from '../fields/fieldText';
import {
  comparisonsOf,
  needsValue,
  read,
  type Comparison,
  type ConditionDraft,
  type Subject,
} from './conditions';
import type { TransitionRow } from './draft';
import type { EditorContext, Named } from './workflowApi';

const RAW = 'raw';

const COMPARISONS = {
  '==': 'equal',
  '!=': 'notEqual',
  '<': 'less',
  '<=': 'lessOrEqual',
  '>': 'greater',
  '>=': 'greaterOrEqual',
  empty: 'empty',
  notEmpty: 'notEmpty',
} as const satisfies Record<Comparison, string>;

const isUsable = (account: Account, value: string): boolean =>
  account.status !== 'LOCKED' || account.id === value;

/** Bedingung eines Übergangs aus Feld, Vergleich und Wert. Was sich so nicht darstellen lässt, bleibt als Text stehen. */
export function ConditionEditor(props: {
  /** ID der Auswahl, damit die Übersicht der Verstöße sie findet. */
  inputId: string;
  /** Name des Übergangs für die Beschriftung. */
  name: string;
  condition: TransitionRow['condition'];
  /** Gespeicherter Text, damit sich die Wahl zurücknehmen lässt. */
  stored: string | null;
  subjects: Subject[];
  context: EditorContext;
  /** Texte der Verstöße dieser Bedingung. */
  issues: string[];
  onChange(condition: TransitionRow['condition']): void;
}): JSX.Element {
  const { t } = useTranslation(['workflow', 'workitem', 'project']);
  const id = useId();
  const { condition, stored, subjects, context, issues, onChange } = props;
  const draft = typeof condition === 'string' ? read(condition, subjects) : condition;
  const isRaw = typeof condition === 'string' && draft === null;
  const keepsRaw = stored !== null && read(stored, subjects) === null;
  const subject = subjects.find((s) => s.id === draft?.subject);
  const forName = (action: string): string =>
    t('project:common.forName', { action, name: props.name });

  const noAccounts = subject?.kind === 'account' && context.accounts === null;
  const hint = isRaw
    ? t('workflow:condition.rawHint')
    : noAccounts
      ? t('workflow:condition.accountsUnavailable')
      : subject !== undefined && draft?.comparison === '!=' && isTrueWhenEmpty(subject)
        ? t('workflow:condition.notHint')
        : null;
  const describedBy =
    [issues.length > 0 && `${id}-issues`, hint !== null && `${id}-hint`]
      .filter(Boolean)
      .join(' ') || undefined;
  const shared = {
    'aria-describedby': describedBy,
    'aria-invalid': issues.length > 0 || undefined,
  };

  function subjectName(option: Subject): string {
    if (option.field !== undefined) {
      const { name } = option.field;
      if (option.kind !== 'days') return name;
      return option.id.startsWith('until:')
        ? t('workflow:condition.daysUntil', { name })
        : t('workflow:condition.daysSince', { name });
    }
    switch (option.id) {
      case 'role':
        return t('workflow:condition.role');
      case 'priority':
        return t('workflow:condition.priority');
      case 'owner':
        return t('workflow:condition.owner');
      case 'reporter':
        return t('workflow:condition.reporter');
      case 'type':
        return t('workflow:condition.type');
      default:
        return t('workflow:condition.description');
    }
  }

  function choose(value: string): void {
    if (value === '') return onChange(null);
    if (value === RAW) return onChange(stored);
    const next = subjects.find((s) => s.id === value);
    if (next === undefined) return;
    const hasNoAccounts = next.kind === 'account' && context.accounts === null;
    onChange({
      subject: value,
      comparison: hasNoAccounts ? 'notEmpty' : '==',
      value: next.kind === 'boolean' || next.kind === 'description' ? 'true' : '',
    });
  }

  function choices(kind: Subject['kind'], value: string): { value: string; text: string }[] {
    const named = (list: Named[]) => list.map((item) => ({ value: item.key, text: item.name }));
    switch (kind) {
      case 'role':
        return named(context.roles);
      case 'type':
        return named(context.types);
      case 'option':
        return (subject?.field?.options ?? [])
          .filter((option) => !option.archived || option.id === value)
          .map((option) => ({
            value: option.id,
            text: option.archived
              ? t('workitem:fields.optionArchived', { name: option.name })
              : option.name,
          }));
      case 'account':
        return (context.accounts ?? [])
          .filter((account) => isUsable(account, value))
          .map((account) => ({ value: account.id, text: account.displayName }));
      default:
        return [
          { value: 'true', text: t('workitem:types.yes') },
          { value: 'false', text: t('workitem:types.no') },
        ];
    }
  }

  /** Beschriftung eines gespeicherten Werts, den die Listen nicht (mehr) kennen. */
  function unknownText(kind: Subject['kind'], value: string): string {
    if (kind === 'option') return t('workitem:bindings.unknownOption');
    if (kind === 'account') return t('workitem:bindings.account');
    if (kind === 'role') return t('workflow:condition.unknownRole', { key: value });
    return t('workflow:condition.unknown', { key: value });
  }

  function valueInput(current: ConditionDraft, kind: Subject['kind']): JSX.Element | null {
    if (kind === 'today' && !['empty', 'notEmpty'].includes(current.comparison)) {
      return <span>{t('workflow:condition.today')}</span>;
    }
    if (!needsValue(kind, current.comparison)) return null;
    const setValue = (value: string): void => onChange({ ...current, value });
    const label = t('workflow:condition.value');
    if (kind === 'text' || kind === 'number' || kind === 'priority' || kind === 'days') {
      return (
        <label>
          {label}
          <input
            autoComplete="off"
            aria-label={forName(label)}
            {...shared}
            value={current.value}
            onChange={(e) => setValue(e.target.value)}
          />
        </label>
      );
    }
    const options = choices(kind, current.value);
    if (current.value !== '' && !options.some((option) => option.value === current.value)) {
      options.push({ value: current.value, text: unknownText(kind, current.value) });
    }
    return (
      <label>
        {label}
        <select
          aria-label={forName(label)}
          {...shared}
          value={current.value}
          onChange={(e) => setValue(e.target.value)}
        >
          {current.value === '' && <option value="">{t('workflow:editor.choose')}</option>}
          {options.map((option) => (
            <option key={option.value} value={option.value}>
              {option.text}
            </option>
          ))}
        </select>
      </label>
    );
  }

  const comparisons = subject === undefined ? [] : comparisonsOf(subject.kind);
  const operatorName = (comparison: Comparison): string =>
    subject?.kind === 'today'
      ? t(`workflow:dateOperators.${COMPARISONS[comparison]}`)
      : t(`workflow:operators.${COMPARISONS[comparison]}`);
  const subjectOption = (option: Subject): JSX.Element => (
    <option key={option.id} value={option.id}>
      {subjectName(option)}
    </option>
  );
  const fieldSubjects = subjects.filter((s) => s.field !== undefined);

  return (
    <>
      <label>
        {t('workflow:condition.label')}
        <select
          id={props.inputId}
          aria-label={forName(t('workflow:condition.label'))}
          {...shared}
          value={isRaw ? RAW : (draft?.subject ?? '')}
          onChange={(e) => choose(e.target.value)}
        >
          <option value="">{t('workflow:condition.none')}</option>
          {keepsRaw && <option value={RAW}>{t('workflow:condition.raw')}</option>}
          <optgroup label={t('workflow:condition.ticket')}>
            {subjects.filter((s) => s.field === undefined).map(subjectOption)}
          </optgroup>
          {fieldSubjects.length > 0 && (
            <optgroup label={t('workflow:condition.fields')}>
              {fieldSubjects.map(subjectOption)}
            </optgroup>
          )}
        </select>
      </label>{' '}
      {isRaw && <code>{condition}</code>}
      {draft !== null && subject !== undefined && (
        <>
          {comparisons.length > 0 && (
            <label>
              {t('workflow:condition.operator')}
              <select
                aria-label={forName(t('workflow:condition.operator'))}
                {...shared}
                value={draft.comparison}
                onChange={(e) => onChange({ ...draft, comparison: e.target.value as Comparison })}
              >
                {comparisons.map((comparison) => (
                  <option key={comparison} value={comparison}>
                    {operatorName(comparison)}
                  </option>
                ))}
              </select>
            </label>
          )}{' '}
          {valueInput(draft, subject.kind)}
        </>
      )}{' '}
      {issues.length > 0 && <small id={`${id}-issues`}>{issues.join(' ')}</small>}{' '}
      {hint !== null && <small id={`${id}-hint`}>{hint}</small>}
    </>
  );
}

/** Ob „ist nicht“ auch ohne Wert zutrifft; Typ und Beschreibung gibt es immer, Tage nur mit einem Datum. */
const isTrueWhenEmpty = ({ kind }: Subject): boolean =>
  kind === 'days' || comparisonsOf(kind).includes('empty');
