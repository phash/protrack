import { useId, useLayoutEffect, useRef, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { FormDialog } from '../../components/FormDialog';
import type { Field, FieldOption, OptionInput } from './fieldApi';

interface Row {
  /** Bleibt beim Verschieben gleich, auch für neue Werte ohne ID. */
  key: string;
  /** Gespeicherter Stand; fehlt bei einem neuen Wert. */
  stored?: FieldOption;
  name: string;
  archived: boolean;
  /** Bleibt bis zum Speichern sichtbar, damit sich das Löschen zurücknehmen lässt. */
  removed: boolean;
}

/** Dialog für die vollständige Liste der Auswahlwerte: ordnen, umbenennen, archivieren, löschen, ergänzen. */
export function OptionEditor(props: {
  /** Stand beim Öffnen; auf ihm beruht die Änderung. */
  field: Field;
  /** Neuester bekannter Stand, nur für die Nutzung. */
  current: Field;
  busy: boolean;
  error: string | null;
  onReload?: (() => void) | undefined;
  onSave(options: OptionInput[]): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['workitem', 'project']);
  const id = useId();
  const [rows, setRows] = useState<Row[]>(() =>
    props.field.options.map((option) => ({
      key: option.id,
      stored: option,
      name: option.name,
      archived: option.archived,
      removed: false,
    })),
  );
  const [added, setAdded] = useState(0);
  const [announcement, setAnnouncement] = useState('');

  // Neue und entfernte Zeilen brauchen ein Ziel für den Fokus. Beim Verschieben setzt ihn React nur zurück, wenn der Knopf ihn
  // hatte; Safari gibt ihn einem Knopf beim Klicken nicht.
  const focusTarget = useRef<string | null>(null);
  useLayoutEffect(() => {
    if (focusTarget.current === null) return;
    document.getElementById(focusTarget.current)?.focus();
    focusTarget.current = null;
  }, [rows]);

  const kept = rows.filter((row) => !row.removed);
  const nameOf = (row: Row): string => row.name.trim() || t('workitem:options.unnamed');
  const label = (action: string, row: Row): string =>
    t('project:common.forName', { action, name: nameOf(row) });

  function change(key: string, values: Partial<Row>): void {
    setRows(rows.map((row) => (row.key === key ? { ...row, ...values } : row)));
  }

  function move(row: Row, step: -1 | 1, button: string): void {
    const position = kept.indexOf(row) + step;
    const neighbour = kept[position];
    if (neighbour === undefined) return;
    const others = rows.filter((other) => other !== row);
    others.splice(others.indexOf(neighbour) + (step === 1 ? 1 : 0), 0, row);
    setRows(others);
    setAnnouncement(
      t('workitem:options.moved', {
        name: nameOf(row),
        position: position + 1,
        total: kept.length,
      }),
    );
    focusTarget.current = button;
  }

  function usage(option: FieldOption): { inUse: boolean | null; text: string } {
    const inUse = props.current.options.find((o) => o.id === option.id)?.inUse ?? null;
    if (inUse === null) return { inUse, text: t('workitem:options.usageUnknown') };
    return { inUse, text: inUse ? t('workitem:options.used') : t('workitem:options.unused') };
  }

  function moveButton(row: Row, step: -1 | 1): JSX.Element {
    const text = step === -1 ? t('workitem:options.up') : t('workitem:options.down');
    const button = `${id}-${row.key}-${step === -1 ? 'up' : 'down'}`;
    return (
      <button
        id={button}
        type="button"
        aria-disabled={kept[kept.indexOf(row) + step] === undefined}
        aria-label={label(text, row)}
        onClick={() => move(row, step, button)}
      >
        {text}
      </button>
    );
  }

  function rowItem(row: Row): JSX.Element {
    const { stored } = row;
    const used = stored === undefined ? undefined : usage(stored);
    const usageId = `${id}-${row.key}-usage`;
    const nameId = `${id}-${row.key}-name`;
    const nameReason =
      stored === undefined
        ? null
        : row.archived
          ? t('workitem:options.archivedReason')
          : stored.archived
            ? t('workitem:options.restoredReason')
            : null;
    const removeText = row.removed ? t('workitem:options.restore') : t('project:common.delete');
    return (
      <li key={row.key}>
        {row.removed ? (
          <>
            <del>{nameOf(row)}</del> <small>{t('workitem:options.removed')}</small>{' '}
          </>
        ) : (
          <>
            <label>
              {t('workitem:options.name', { position: kept.indexOf(row) + 1 })}
              <input
                id={`${id}-${row.key}-input`}
                required
                autoComplete="off"
                readOnly={nameReason !== null}
                aria-describedby={nameReason === null ? undefined : nameId}
                value={row.name}
                onChange={(e) => change(row.key, { name: e.target.value })}
              />
            </label>{' '}
            {nameReason !== null && <small id={nameId}>{nameReason}</small>} {moveButton(row, -1)}{' '}
            {moveButton(row, 1)}{' '}
            {stored !== undefined && (
              <label>
                <input
                  type="checkbox"
                  aria-label={label(t('workitem:options.archived'), row)}
                  checked={row.archived}
                  onChange={() => {
                    // Umbenennen und Archivieren zugleich lehnt der Server ab.
                    change(row.key, { archived: !row.archived, name: stored.name });
                  }}
                />
                {t('workitem:options.archived')}
              </label>
            )}{' '}
          </>
        )}
        <button
          type="button"
          disabled={!row.removed && used?.inUse === true}
          aria-describedby={used === undefined ? undefined : usageId}
          aria-label={label(removeText, row)}
          onClick={() => {
            if (stored !== undefined) return change(row.key, { removed: !row.removed });
            setRows(rows.filter((other) => other !== row));
            focusTarget.current = `${id}-add`;
          }}
        >
          {removeText}
        </button>{' '}
        {used !== undefined && <small id={usageId}>{used.text}</small>}
      </li>
    );
  }

  return (
    <FormDialog
      title={t('workitem:options.editTitle', { name: props.field.name })}
      submit={t('project:common.save')}
      busy={props.busy}
      error={props.error}
      onReload={props.onReload}
      onSubmit={() =>
        props.onSave(
          kept.map(({ stored, name, archived }) =>
            stored === undefined ? { name, archived } : { id: stored.id, name, archived },
          ),
        )
      }
      onClose={props.onClose}
    >
      <p>{t('workitem:options.archivedHint')}</p>
      {rows.length === 0 ? <p>{t('workitem:options.empty')}</p> : <ul>{rows.map(rowItem)}</ul>}
      <p role="status">{announcement}</p>
      <p>
        <button
          id={`${id}-add`}
          type="button"
          onClick={() => {
            const key = `new-${added}`;
            setAdded(added + 1);
            setRows([...rows, { key, name: '', archived: false, removed: false }]);
            focusTarget.current = `${id}-${key}-input`;
          }}
        >
          {t('workitem:options.add')}
        </button>
      </p>
    </FormDialog>
  );
}
