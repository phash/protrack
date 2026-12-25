import type { JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { ConditionEditor } from './ConditionEditor';
import type { Subject } from './conditions';
import {
  changeTransition,
  keptStatuses,
  keptTransitions,
  type StatusRow,
  type TransitionRow,
} from './draft';
import { MoveButtons, type ListProps } from './StatusList';
import type { EditorContext } from './workflowApi';

/** Übergänge je Status: Name, Ziel, Bedingung. */
export function TransitionList(
  props: ListProps & {
    subjects: Subject[];
    context: EditorContext;
    issuesOf(id: string): {
      texts: string[];
      conditionTexts: string[];
      isNameInvalid: boolean;
      isTargetInvalid: boolean;
    };
    onAdd(from: string): void;
    /** Name samt Ausgangsstatus: „Ablehnen“ gibt es oft mehrfach. */
    fullNameOf(row: TransitionRow): string;
  },
): JSX.Element {
  const { t } = useTranslation(['workflow', 'project']);
  const { idPrefix, draft, nameOf } = props;
  const statuses = keptStatuses(draft);
  const transitions = keptTransitions(draft);

  function item(row: TransitionRow, from: StatusRow, siblings: TransitionRow[]): JSX.Element {
    const name = props.fullNameOf(row);
    const position = siblings.indexOf(row);
    const inputId = `${idPrefix}-${row.id}`;
    const { texts, conditionTexts, isNameInvalid, isTargetInvalid } = props.issuesOf(row.id);
    const describedBy = texts.length > 0 ? `${inputId}-issues` : undefined;
    const change = (values: Partial<TransitionRow>): void =>
      props.onChange(changeTransition(draft, row.id, values));
    const forName = (action: string): string => t('project:common.forName', { action, name });
    return (
      <li key={row.id}>
        <label>
          {t('workflow:editor.transition', { position: position + 1, name: nameOf(from) })}
          <input
            id={inputId}
            autoComplete="off"
            aria-invalid={isNameInvalid || undefined}
            aria-describedby={describedBy}
            value={row.name}
            onChange={(e) => change({ name: e.target.value })}
          />
        </label>{' '}
        <label>
          {t('workflow:editor.target')}
          <select
            aria-label={forName(t('workflow:editor.target'))}
            aria-invalid={isTargetInvalid || undefined}
            aria-describedby={describedBy}
            value={row.to}
            onChange={(e) => change({ to: e.target.value })}
          >
            {row.to === '' && <option value="">{t('workflow:editor.choose')}</option>}
            {statuses
              .filter((s) => s.id !== from.id || s.id === row.to)
              .map((s) => (
                <option key={s.id} value={s.id}>
                  {nameOf(s)}
                </option>
              ))}
          </select>
        </label>{' '}
        {texts.length > 0 && <small id={`${inputId}-issues`}>{texts.join(' ')}</small>}{' '}
        <ConditionEditor
          inputId={`${inputId}-condition`}
          name={name}
          condition={row.condition}
          stored={row.storedCondition}
          subjects={props.subjects}
          context={props.context}
          issues={conditionTexts}
          onChange={(condition) => change({ condition })}
        />{' '}
        <MoveButtons
          name={name}
          isFirst={position === 0}
          isLast={position === siblings.length - 1}
          onMove={(step) => props.onMove(row.id, step)}
        />{' '}
        <button
          type="button"
          aria-label={forName(t('workflow:editor.remove'))}
          onClick={() => props.onRemove(row.id)}
        >
          {t('workflow:editor.remove')}
        </button>
      </li>
    );
  }

  return (
    <>
      {statuses.map((from) => {
        const siblings = transitions.filter((row) => row.from === from.id);
        return (
          <fieldset key={from.id}>
            <legend>{t('workflow:editor.transitions', { name: nameOf(from) })}</legend>
            {from.isEnd && <p>{t('workflow:editor.endNoTransitions')}</p>}
            {!from.isEnd && siblings.length === 0 && <p>{t('workflow:editor.noTransitions')}</p>}
            {siblings.length > 0 && <ul>{siblings.map((row) => item(row, from, siblings))}</ul>}
            {!from.isEnd && (
              <button
                id={`${idPrefix}-${from.id}-add`}
                type="button"
                aria-label={t('project:common.forName', {
                  action: t('workflow:editor.addTransition'),
                  name: nameOf(from),
                })}
                onClick={() => props.onAdd(from.id)}
              >
                {t('workflow:editor.addTransition')}
              </button>
            )}
          </fieldset>
        );
      })}
    </>
  );
}
