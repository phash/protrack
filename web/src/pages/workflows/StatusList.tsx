import type { JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { categoryOf, changeStatus, keptStatuses, type Draft, type StatusRow } from './draft';
import { CATEGORIES, type Category } from './workflowApi';

/** Was Status- und Übergangsliste vom Editor brauchen. */
export interface ListProps {
  /** Anfang der Element-IDs; `<idPrefix>-<Zeile>` ist das Namensfeld einer Zeile. */
  idPrefix: string;
  draft: Draft;
  onChange(draft: Draft): void;
  onMove(id: string, step: -1 | 1): void;
  onRemove(id: string): void;
  nameOf(row: { name: string }): string;
}

/** „Nach oben“ und „Nach unten“; am Rand gesperrt, aber fokussierbar. */
export function MoveButtons(props: {
  name: string;
  isFirst: boolean;
  isLast: boolean;
  onMove(step: -1 | 1): void;
}): JSX.Element {
  const { t } = useTranslation(['workflow', 'project']);
  const button = (text: string, atEdge: boolean, step: -1 | 1): JSX.Element => (
    <button
      type="button"
      aria-disabled={atEdge}
      aria-label={t('project:common.forName', { action: text, name: props.name })}
      onClick={() => props.onMove(step)}
    >
      {text}
    </button>
  );
  return (
    <>
      {button(t('workflow:editor.up'), props.isFirst, -1)}{' '}
      {button(t('workflow:editor.down'), props.isLast, 1)}
    </>
  );
}

/** Status in der Reihenfolge der Anzeige: Name, Kategorie, Start, Ende. */
export function StatusList(
  props: ListProps & {
    /** Texte der Verstöße einer Zeile. */
    issuesOf(id: string): { texts: string[]; isNameInvalid: boolean };
    /** Nimmt das Entfernen zurück. */
    onRestore(id: string): void;
  },
): JSX.Element {
  const { t } = useTranslation(['workflow', 'project']);
  const { idPrefix, draft, nameOf } = props;
  const kept = keptStatuses(draft);

  function item(row: StatusRow): JSX.Element {
    const name = nameOf(row);
    const forName = (action: string): string => t('project:common.forName', { action, name });
    if (row.removed) {
      return (
        <li key={row.id}>
          <del>{name}</del> <small>{t('workflow:editor.removed')}</small>{' '}
          <button
            id={`${idPrefix}-${row.id}-restore`}
            type="button"
            aria-label={forName(t('workflow:editor.restore'))}
            onClick={() => props.onRestore(row.id)}
          >
            {t('workflow:editor.restore')}
          </button>
        </li>
      );
    }
    const position = kept.indexOf(row);
    const inputId = `${idPrefix}-${row.id}`;
    const { texts, isNameInvalid } = props.issuesOf(row.id);
    const category = categoryOf(row);
    const change = (values: Partial<StatusRow>): void =>
      props.onChange(changeStatus(draft, row.id, values));
    return (
      <li key={row.id}>
        <label>
          {t('workflow:editor.status', { position: position + 1 })}
          <input
            id={inputId}
            autoComplete="off"
            aria-invalid={isNameInvalid || undefined}
            aria-describedby={texts.length > 0 ? `${inputId}-issues` : undefined}
            value={row.name}
            onChange={(e) => change({ name: e.target.value })}
          />
        </label>{' '}
        {row.key !== null && <small>({row.key})</small>}{' '}
        <label>
          {t('workflow:editor.category')}
          <select
            aria-label={forName(t('workflow:editor.category'))}
            disabled={row.isEnd}
            value={category}
            onChange={(e) => change({ category: e.target.value as Category })}
          >
            {(Object.keys(CATEGORIES) as Category[])
              .filter((key) => key !== 'done' || category === 'done')
              .map((key) => (
                <option key={key} value={key}>
                  {t(`workflow:categories.${CATEGORIES[key]}`)}
                </option>
              ))}
          </select>
        </label>{' '}
        <label>
          <input
            type="radio"
            name={`${idPrefix}-initial`}
            aria-label={forName(t('workflow:editor.start'))}
            checked={draft.initial === row.id}
            onChange={() => props.onChange({ ...draft, initial: row.id })}
          />
          {t('workflow:editor.start')}
        </label>{' '}
        <label>
          <input
            type="checkbox"
            aria-label={forName(t('workflow:editor.end'))}
            disabled={row.stored !== null}
            aria-describedby={row.stored !== null ? `${idPrefix}-end` : undefined}
            checked={row.isEnd}
            onChange={() => change({ isEnd: !row.isEnd })}
          />
          {t('workflow:editor.end')}
        </label>{' '}
        <MoveButtons
          name={name}
          isFirst={position === 0}
          isLast={position === kept.length - 1}
          onMove={(step) => props.onMove(row.id, step)}
        />{' '}
        <button
          type="button"
          aria-label={forName(t('workflow:editor.remove'))}
          onClick={() => props.onRemove(row.id)}
        >
          {t('workflow:editor.remove')}
        </button>{' '}
        {texts.length > 0 && <small id={`${inputId}-issues`}>{texts.join(' ')}</small>}
      </li>
    );
  }

  return (
    <>
      {draft.statuses.some((s) => s.stored !== null) && (
        <p id={`${idPrefix}-end`}>{t('workflow:editor.endReason')}</p>
      )}
      <ul>{draft.statuses.map(item)}</ul>
    </>
  );
}
