import { useId, useLayoutEffect, useRef, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import {
  changeRow,
  isGroup,
  newGroup,
  newRow,
  operatorsOf,
  rowsOf,
  withField,
  withOperator,
  type Combine,
  type Draft,
  type Group,
  type Row,
} from './filterModel';
import type { QueryField } from './queryApi';
import { useFieldName, useOperatorName } from './searchText';
import { ValueInput, type InputContext } from './ValueInput';

/** Meldung an einer Zeile; [blocks] unterscheidet Fehler von Hinweisen. */
export interface Issue {
  text: string;
  blocks: boolean;
  /** Entsteht erst nach einer Anfrage und wird deshalb angesagt. */
  isLate?: boolean;
}

/** ID der Feldauswahl einer Zeile, damit andere Teile der Seite den Fokus dorthin setzen können. */
export const fieldInputId = (builderId: string, key: number): string => `${builderId}-field-${key}`;

function ConditionRow(props: {
  row: Row;
  name: string;
  inputId: string;
  fields: QueryField[];
  issue: Issue | null;
  context: InputContext;
  onChange(row: Row): void;
  onRemove(): void;
}): JSX.Element {
  const { t } = useTranslation(['search', 'project']);
  const fieldName = useFieldName();
  const operatorName = useOperatorName();
  const issueId = useId();
  const { row, name, fields, issue, onChange } = props;
  const info = fields.find((f) => f.field === row.field);
  const isUnknown = info === undefined && row.field !== '';
  const issues = {
    'aria-describedby': issue === null ? undefined : issueId,
    'aria-invalid': issue?.blocks === true ? true : undefined,
  } as const;
  const option = (f: QueryField): JSX.Element => (
    <option key={f.field} value={f.field}>
      {fieldName(f)}
    </option>
  );
  const fixed = fields.filter((f) => f.name === null);
  const custom = fields.filter((f) => f.name !== null);
  const operators = info === undefined ? [] : operatorsOf(info);
  if (info !== undefined && !operators.includes(row.op)) operators.unshift(row.op);

  return (
    <fieldset>
      <legend>{name}</legend>
      <label>
        {t('search:builder.field')}{' '}
        <select
          id={props.inputId}
          {...issues}
          value={row.field}
          onChange={(e) => {
            const next = fields.find((f) => f.field === e.target.value);
            if (next !== undefined) onChange(withField(row, next));
          }}
        >
          {row.field === '' && <option value="">{t('search:builder.choose')}</option>}
          {isUnknown && <option value={row.field}>{t('search:builder.unknownField')}</option>}
          <optgroup label={t('search:builder.ticketFields')}>{fixed.map(option)}</optgroup>
          {custom.length > 0 && (
            <optgroup label={t('search:builder.customFields')}>{custom.map(option)}</optgroup>
          )}
        </select>
      </label>{' '}
      {info !== undefined && operators.length > 1 && (
        <label>
          {t('search:builder.operator')}{' '}
          <select
            {...issues}
            value={row.op}
            onChange={(e) => onChange(withOperator(row, info, e.target.value))}
          >
            {operators.map((op) => (
              <option key={op} value={op}>
                {operatorName(info, op)}
              </option>
            ))}
          </select>
        </label>
      )}{' '}
      {info !== undefined && (
        <ValueInput
          // Ein anderes Feld beginnt ohne die Zwischenstände des alten.
          key={row.field}
          rowKey={row.key}
          info={info}
          op={row.op}
          input={row.input}
          issues={issues}
          context={props.context}
          onChange={(input) => onChange({ ...row, input })}
        />
      )}{' '}
      <button
        type="button"
        aria-label={t('project:common.forName', { action: t('search:builder.remove'), name })}
        onClick={props.onRemove}
      >
        {t('search:builder.remove')}
      </button>
      {issue !== null && (
        <p
          id={issueId}
          role={issue.isLate === true ? 'alert' : undefined}
          className={issue.blocks ? 'search-issue' : 'search-notice'}
        >
          {issue.text}
        </p>
      )}
    </fieldset>
  );
}

function CombineSelect(props: { value: Combine; onChange(value: Combine): void }): JSX.Element {
  const { t } = useTranslation(['search']);
  return (
    <label>
      {t('search:builder.combine')}{' '}
      <select value={props.value} onChange={(e) => props.onChange(e.target.value as Combine)}>
        <option value="and">{t('search:builder.and')}</option>
        <option value="or">{t('search:builder.or')}</option>
      </select>
    </label>
  );
}

/** Der Filter als Zeilen aus Feld, Vergleich und Wert mit einer Ebene Gruppen. */
export function FilterBuilder(props: {
  id: string;
  draft: Draft;
  fields: QueryField[];
  issueOf(row: Row): Issue | null;
  context: InputContext;
  /** Ändert den jetzigen Entwurf, nicht den beim Rendern. */
  onChange(change: (draft: Draft) => Draft): void;
}): JSX.Element {
  const { t } = useTranslation(['search', 'project']);
  const { id, draft, onChange } = props;
  const { items } = draft;

  // Neue und entfernte Zeilen brauchen ein Ziel für den Fokus.
  const focusTarget = useRef<string | null>(null);
  useLayoutEffect(() => {
    if (focusTarget.current === null) return;
    document.getElementById(focusTarget.current)?.focus();
    focusTarget.current = null;
  }, [draft]);

  const setItems = (change: (items: Draft['items']) => Draft['items']): void =>
    onChange((now) => ({ ...now, items: change(now.items) }));
  const setGroup = (key: number, change: (group: Group) => Group): void =>
    setItems((now) => now.map((item) => (isGroup(item) && item.key === key ? change(item) : item)));

  function remove(row: Row, group?: Group): void {
    const rows = rowsOf(draft);
    const place = rows.indexOf(row);
    const neighbour = rows[place + 1] ?? rows[place - 1];
    focusTarget.current = neighbour === undefined ? `${id}-add` : fieldInputId(id, neighbour.key);
    // Eine Gruppe ohne Zeile ist kein gültiger Filter; sie verschwindet mit ihrer letzten.
    if (group !== undefined && group.rows.length > 1) {
      setGroup(group.key, (now) => ({ ...now, rows: now.rows.filter((r) => r.key !== row.key) }));
    } else {
      setItems((now) => now.filter((item) => item.key !== (group ?? row).key));
    }
  }

  const rowElement = (row: Row, number: string, group?: Group): JSX.Element => (
    <ConditionRow
      key={row.key}
      row={row}
      name={t('search:builder.row', { number })}
      inputId={fieldInputId(id, row.key)}
      fields={props.fields}
      issue={props.issueOf(row)}
      context={props.context}
      onChange={(next) => onChange((now) => changeRow(now, row.key, () => next))}
      onRemove={() => remove(row, group)}
    />
  );

  function add(added: Row | Group): void {
    const [first] = isGroup(added) ? added.rows : [added];
    if (first !== undefined) focusTarget.current = fieldInputId(id, first.key);
    setItems((now) => [...now, added]);
  }

  return (
    <fieldset>
      <legend>{t('search:builder.title')}</legend>
      {items.length === 0 ? (
        <p>{t('search:builder.none')}</p>
      ) : (
        <p>
          <CombineSelect
            value={draft.combine}
            onChange={(combine) => onChange((now) => ({ ...now, combine }))}
          />{' '}
          {draft.combine === 'or' && draft.text.trim() !== '' && (
            <small>{t('search:builder.textToo')}</small>
          )}
        </p>
      )}
      {items.map((item, i) => {
        if (!isGroup(item)) return rowElement(item, String(i + 1));
        const name = t('search:builder.group', { number: i + 1 });
        const addText = t('search:builder.addRow');
        return (
          <fieldset key={item.key}>
            <legend>{name}</legend>
            <p>
              <CombineSelect
                value={item.combine}
                onChange={(combine) => setGroup(item.key, (now) => ({ ...now, combine }))}
              />
            </p>
            {item.rows.map((row, j) => rowElement(row, `${i + 1}.${j + 1}`, item))}
            <button
              type="button"
              aria-label={t('project:common.forName', { action: addText, name })}
              onClick={() => {
                const row = newRow();
                focusTarget.current = fieldInputId(id, row.key);
                setGroup(item.key, (now) => ({ ...now, rows: [...now.rows, row] }));
              }}
            >
              {addText}
            </button>
          </fieldset>
        );
      })}
      <button id={`${id}-add`} type="button" onClick={() => add(newRow())}>
        {t('search:builder.addRow')}
      </button>{' '}
      <button type="button" onClick={() => add(newGroup())}>
        {t('search:builder.addGroup')}
      </button>
    </fieldset>
  );
}

/** Nummer einer Zeile, wie der Baukasten sie nennt; null, wenn es sie nicht mehr gibt. */
export function rowNumber(draft: Draft, key: number): string | null {
  for (const [i, item] of draft.items.entries()) {
    if (item.key === key) return String(i + 1);
    const j = isGroup(item) ? item.rows.findIndex((row) => row.key === key) : -1;
    if (j !== -1) return `${i + 1}.${j + 1}`;
  }
  return null;
}
