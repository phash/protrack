import { useEffect, useId, useRef, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { ApiError } from '../../api/client';
import { formatDecimal } from '../../api/decimal';
import { ConfirmDialog } from '../admin/adminShared';
import { useManagedList, useRescuedFocus } from '../admin/useManagedList';
import type { Scope } from '../scope';
import { BindingEditor } from './BindingEditor';
import { DATA_TYPES, fieldApi, type Field } from './fieldApi';
import { FieldFormDialog } from './FieldForm';
import { formatDate } from './fieldText';
import { MigrationDialog, type MigrationOutcome } from './MigrationDialog';
import { OptionEditor } from './OptionEditor';

/**
 * Offener Dialog mit dem Feld, wie es beim Öffnen war. Er übernimmt eine neuere Revision aus der Liste nicht von selbst:
 * Sonst überschriebe das nächste Speichern eine fremde Änderung, die der Benutzer nie gesehen hat.
 */
type OpenDialog = { kind: 'create' } | { kind: FieldAction; field: Field };
type FieldAction = 'edit' | 'options' | 'migrate' | 'delete';

const hasOptions = (field: Field): boolean =>
  field.dataType === 'select' || field.dataType === 'multi_select';

function FieldTable(props: {
  caption: string;
  empty: string;
  fields: Field[];
  /** Fehlt bei Feldern, die in diesem Bereich nur lesbar sind. */
  onOpen?: (dialog: OpenDialog) => void;
  /** ID der Meldung, warum gerade kein weiterer Datentyp wechseln darf. */
  migrationLockedBy?: string | undefined;
}): JSX.Element {
  const { t } = useTranslation(['workitem', 'project']);
  const id = useId();
  const { fields, onOpen } = props;

  function range(min: string | undefined, max: string | undefined): string {
    if (min !== undefined && max !== undefined) return t('workitem:fields.rangeBoth', { min, max });
    if (min !== undefined) return t('workitem:fields.rangeMin', { min });
    if (max !== undefined) return t('workitem:fields.rangeMax', { max });
    return t('workitem:types.none');
  }

  function validationText({ dataType, validation: v }: Field): string {
    if (dataType === 'text' && v.maxLength !== undefined) {
      return t('workitem:fields.maxLengthText', { max: v.maxLength });
    }
    if (dataType === 'date') {
      return range(v.earliest && formatDate(v.earliest), v.latest && formatDate(v.latest));
    }
    const decimal = (value: number | undefined): string | undefined =>
      value === undefined ? undefined : formatDecimal(value);
    return range(decimal(v.min), decimal(v.max));
  }

  function usageText(inUse: boolean | null): string {
    if (inUse === null) return t('workitem:fields.usageUnknown');
    return inUse ? t('workitem:fields.used') : t('workitem:fields.unused');
  }

  function actionButton(kind: FieldAction, text: string, field: Field) {
    const locked = kind === 'delete' && field.inUse === true;
    const waiting = kind === 'migrate' ? props.migrationLockedBy : undefined;
    return (
      <button
        type="button"
        disabled={locked}
        aria-disabled={waiting === undefined ? undefined : true}
        aria-describedby={locked ? `${id}-${field.id}` : waiting}
        aria-label={t('project:common.forName', { action: text, name: field.name })}
        onClick={() => {
          if (waiting === undefined) onOpen?.({ kind, field });
        }}
      >
        {text}
      </button>
    );
  }

  return (
    <table>
      <caption>{props.caption}</caption>
      <thead>
        <tr>
          <th scope="col">{t('project:common.name')}</th>
          <th scope="col">{t('workitem:fields.dataType')}</th>
          <th scope="col">{t('workitem:fields.validation')}</th>
          <th scope="col">{t('workitem:fields.usage')}</th>
          {onOpen !== undefined && <th scope="col">{t('workitem:types.actions')}</th>}
        </tr>
      </thead>
      <tbody>
        {fields.length === 0 && (
          <tr>
            <td colSpan={onOpen === undefined ? 4 : 5}>{props.empty}</td>
          </tr>
        )}
        {fields.map((field) => (
          <tr key={field.id}>
            <th scope="row">
              {field.name} <small>({field.key})</small>
            </th>
            <td>{t(`workitem:dataTypes.${DATA_TYPES[field.dataType]}`)}</td>
            <td>{validationText(field)}</td>
            <td>{usageText(field.inUse)}</td>
            {onOpen !== undefined && (
              <td>
                {actionButton('edit', t('workitem:fields.edit'), field)}{' '}
                {hasOptions(field) && (
                  <>{actionButton('options', t('workitem:fields.options'), field)} </>
                )}
                {actionButton('migrate', t('workitem:fields.changeType'), field)}{' '}
                {actionButton('delete', t('project:common.delete'), field)}
                {field.inUse === true && (
                  <>
                    {' '}
                    <small id={`${id}-${field.id}`}>{t('workitem:fields.inUseReason')}</small>
                  </>
                )}
              </td>
            )}
          </tr>
        ))}
      </tbody>
    </table>
  );
}

/** Verwaltung der freien Felder, global (Administrator) oder eines Projekts (Projektverwalter). */
export function FieldManager(props: {
  scope: Scope;
  /** Ändert sich, wenn die Typen der Seite neu zu laden sind. */
  typesVersion?: number;
}): JSX.Element {
  const { t } = useTranslation(['workitem', 'project']);
  const { scope } = props;
  const api = fieldApi(scope);
  const list = useManagedList<Field, OpenDialog>(api.fieldsPath);
  const { items: fields, loadError, dialog, busy } = list;
  const [notice, setNotice] = useState<string | null>(null);
  /**
   * Laufender Wechsel eines Datentyps, auch ohne den Dialog, mit dem Feld, wie es vorher war. Bis das Feld neu gelesen ist, sind
   * die Zuordnungen gesperrt. `unread` ist gesetzt, wenn das Lesen gescheitert ist, mit dem Ausgang des Laufs.
   */
  const [migration, setMigration] = useState<{ field: Field; unread?: 'done' | 'lost' } | null>(
    null,
  );
  /** Zählt die beendeten Wechsel; danach zeigt [BindingEditor] keine alten Bindungen mehr. */
  const [finished, setFinished] = useState(0);
  const messageId = useId();

  // Mit einem gelöschten Typ enden seine Zuordnungen, damit ändert sich die Nutzung der Felder.
  const { reload } = list;
  const typesVersion = props.typesVersion ?? 0;
  const loadedVersion = useRef(typesVersion);
  useEffect(() => {
    if (loadedVersion.current === typesVersion) return;
    loadedVersion.current = typesVersion;
    reload();
  }, [typesVersion, reload]);

  const all = fields ?? [];
  // Ein inzwischen gelöschtes Feld lässt sich nicht mehr bearbeiten; der Fehler steht dann auf der Seite.
  const current =
    dialog === null || dialog.kind === 'create'
      ? undefined
      : all.find((field) => field.id === dialog.field.id);
  const formOpen =
    dialog?.kind === 'create' || (current !== undefined && dialog?.kind !== 'delete');
  const formError = formOpen && list.savedFrom === dialog ? list.error : null;
  const pageError = (formError === null ? list.error : null) ?? loadError;
  const createButton = useRescuedFocus(list.reloads, formOpen);

  function open(next: OpenDialog | null): void {
    if (next !== null) setNotice(null);
    list.open(next);
  }

  /** Die Antwort trägt die neue Revision; der nächste Dialog darf nicht auf die neu geladene Liste warten müssen. */
  function store(saved: Field): void {
    list.setItems((old) => old?.map((field) => (field.id === saved.id ? saved : field)) ?? null);
  }

  /** Liest das Feld nach einem Lauf neu und gibt erst dann die Zuordnungen frei. */
  async function finish(field: Field, outcome: 'done' | 'lost', retry = false): Promise<void> {
    try {
      const fresh =
        outcome === 'done' && !retry ? await api.find(field.id) : await api.settleMigration(field);
      store(fresh);
      if (outcome === 'lost') {
        const type = t(`workitem:dataTypes.${DATA_TYPES[fresh.dataType]}`);
        setNotice(
          fresh.dataType === field.dataType
            ? t('workitem:migration.lostUnchanged', { name: fresh.name, type })
            : t('workitem:migration.lostChanged', { name: fresh.name, type }),
        );
      }
    } catch (e) {
      // Ein inzwischen gelöschtes Feld hat keine Zuordnungen mehr; alles andere lässt den Stand offen.
      if (!(e instanceof ApiError && e.key === 'field.notFound')) {
        setMigration({ field, unread: outcome });
        return;
      }
    }
    setFinished((n) => n + 1);
    setMigration(null);
  }

  function form(): JSX.Element | null {
    if (dialog === null || dialog.kind === 'delete') return null;
    if (dialog.kind === 'create') {
      return (
        <FieldFormDialog
          key="create"
          field={null}
          busy={busy}
          error={formError}
          onSave={(key, dataType, values) =>
            void list.save(async () => {
              await api.create(key, dataType, values);
            })
          }
          onClose={() => open(null)}
        />
      );
    }
    if (current === undefined) return null;
    const { kind, field } = dialog;
    const conflict = formError !== null && list.errorKey === 'field.revisionConflict';
    const shared = {
      field,
      busy,
      error: formError,
      onReload: conflict
        ? () => void list.save(async () => ({ kind, field: await api.find(field.id) }))
        : undefined,
      onClose: () => open(null),
    };
    const key = `${kind}-${field.id}-${field.revision}`;
    switch (kind) {
      case 'edit':
        return (
          <FieldFormDialog
            key={key}
            {...shared}
            onSave={(_key, _dataType, values) =>
              void list.save(async () => store(await api.update(field, values)))
            }
          />
        );
      case 'options':
        return (
          <OptionEditor
            key={key}
            {...shared}
            current={current}
            onSave={(options) =>
              void list.save(async () => store(await api.setOptions(field, options)))
            }
          />
        );
      case 'migrate':
        return (
          <MigrationDialog
            key={key}
            {...shared}
            api={api}
            inProject={scope !== 'global'}
            forbidden={formError !== null && list.errorKey === 'auth.forbidden'}
            onAction={(action) =>
              void list.save(async () => {
                let outcome: MigrationOutcome;
                try {
                  outcome = await action();
                } catch (e) {
                  // Eine Antwort der Anwendung: Der Lauf ist beendet und hat nichts geändert.
                  setMigration(null);
                  throw e;
                }
                if (outcome === 'open') {
                  setMigration(null);
                  return dialog;
                }
                await finish(field, outcome);
                return null;
              })
            }
            onRun={() => setMigration({ field })}
            onDone={(target, report) => {
              const done = t('workitem:migration.done', {
                name: field.name,
                type: t(`workitem:dataTypes.${DATA_TYPES[target]}`),
                converted: report.convertible,
                cleared: report.impossible,
              });
              const number = report.clearedDefaults;
              setNotice(
                number === 0 ? done : `${done} ${t('workitem:migration.doneDefaults', { number })}`,
              );
            }}
          />
        );
    }
  }

  function statusText(): string | null {
    if (fields === null) return loadError === null ? t('project:common.loading') : null;
    // Im offenen Dialog steht der Hinweis dort.
    if (migration !== null && migration.unread === undefined && dialog?.kind !== 'migrate') {
      return t('workitem:migration.running', { name: migration.field.name });
    }
    return notice;
  }

  const unread = migration?.unread;
  const lockedBy = migration === null ? undefined : messageId;
  return (
    <>
      {pageError !== null && <p role="alert">{pageError}</p>}
      {/* Immer da: Manche Screenreader sagen einen Bereich nicht an, der erst mit seinem Text entsteht. */}
      <p role="status" id={unread === undefined ? messageId : undefined}>
        {statusText()}
      </p>
      {migration !== null && unread !== undefined && (
        <>
          {/* Ein neuer Versuch entfernt die Meldung kurz, damit ein erneutes Scheitern wieder angesagt wird. */}
          {!busy && (
            <p role="alert" id={messageId}>
              {t('workitem:migration.unknown', { name: migration.field.name })}
            </p>
          )}
          <p>
            <button
              type="button"
              aria-disabled={busy}
              onClick={() => {
                if (!busy) void list.change(() => finish(migration.field, unread, true));
              }}
            >
              {t('workitem:migration.retry')}
            </button>
          </p>
        </>
      )}
      {fields !== null && (
        <>
          <p>
            <button ref={createButton} type="button" onClick={() => open({ kind: 'create' })}>
              {t('workitem:fields.create')}
            </button>
          </p>
          {scope === 'global' ? (
            <FieldTable
              caption={t('workitem:fields.global')}
              empty={t('workitem:fields.globalEmpty')}
              fields={all}
              onOpen={open}
              migrationLockedBy={lockedBy}
            />
          ) : (
            <>
              <FieldTable
                caption={t('workitem:fields.own')}
                empty={t('workitem:fields.ownEmpty')}
                fields={all.filter((field) => field.projectId !== null)}
                onOpen={open}
                migrationLockedBy={lockedBy}
              />
              <FieldTable
                caption={t('workitem:fields.globalReadOnly')}
                empty={t('workitem:fields.globalEmpty')}
                fields={all.filter((field) => field.projectId === null)}
              />
            </>
          )}
          <BindingEditor
            scope={scope}
            fields={all}
            typesVersion={typesVersion}
            finishedMigrations={finished}
            locked={migration !== null}
            onChanged={list.reload}
          />
        </>
      )}
      {form()}
      {dialog?.kind === 'delete' && (
        <ConfirmDialog
          title={t('workitem:fields.deleteTitle')}
          text={t('workitem:fields.deleteText', { name: dialog.field.name })}
          onClose={() => open(null)}
          onConfirm={() => {
            const { id } = dialog.field;
            open(null);
            void list.change(() => api.remove(id));
          }}
        />
      )}
    </>
  );
}
