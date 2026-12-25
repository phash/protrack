import { useCallback, useEffect, useEffectEvent, useId, useRef, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { apiFetch } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import { ConfirmDialog, useAdminAction } from '../admin/adminShared';
import { TypeIcon } from './icons';
import { TypeFormDialog, type TypeValues, type WorkItemType } from './TypeForm';

export type TypeScope = 'global' | { projectKey: string };

/** Offener Dialog; `edit` merkt sich nur die ID, damit er nach einem Neuladen den frischen Stand zeigt. */
type OpenDialog =
  { kind: 'create' } | { kind: 'edit'; id: string } | { kind: 'delete'; type: WorkItemType };

function TypeTable(props: {
  caption: string;
  empty: string;
  types: WorkItemType[];
  all: WorkItemType[];
  /** Fehlt bei Typen, die in diesem Bereich nur lesbar sind. */
  actions?: { onEdit(type: WorkItemType): void; onDelete(type: WorkItemType): void };
}): JSX.Element {
  const { t } = useTranslation(['workitem', 'project']);
  const id = useId();
  const { types, all, actions } = props;
  const list = (names: string[]): string =>
    names.length === 0 ? t('workitem:types.none') : names.join(', ');
  const forName = (action: string, name: string): string =>
    t('project:common.forName', { action, name });

  return (
    <table>
      <caption>{props.caption}</caption>
      <thead>
        <tr>
          <th scope="col">{t('project:common.name')}</th>
          <th scope="col">{t('workitem:types.capabilities')}</th>
          <th scope="col">{t('workitem:types.parents')}</th>
          <th scope="col">{t('workitem:types.mayBeRoot')}</th>
          {actions !== undefined && <th scope="col">{t('workitem:types.actions')}</th>}
        </tr>
      </thead>
      <tbody>
        {types.length === 0 && (
          <tr>
            <td colSpan={actions === undefined ? 4 : 5}>{props.empty}</td>
          </tr>
        )}
        {types.map((type) => (
          <tr key={type.id}>
            <th scope="row">
              <TypeIcon icon={type.icon} /> {type.name} <small>({type.key})</small>
            </th>
            <td>{list(type.capabilities.map((c) => t(`workitem:capabilities.${c}`)))}</td>
            <td>{list(all.filter((p) => type.parentTypeIds.includes(p.id)).map((p) => p.name))}</td>
            <td>{type.mayBeRoot ? t('workitem:types.yes') : t('workitem:types.no')}</td>
            {actions !== undefined && (
              <td>
                <button
                  type="button"
                  aria-label={forName(t('workitem:types.edit'), type.name)}
                  onClick={() => actions.onEdit(type)}
                >
                  {t('workitem:types.edit')}
                </button>
                {!type.isFixed && (
                  <>
                    {' '}
                    <button
                      type="button"
                      disabled={type.inUse === true}
                      aria-describedby={type.inUse ? `${id}-${type.id}` : undefined}
                      aria-label={forName(t('project:common.delete'), type.name)}
                      onClick={() => actions.onDelete(type)}
                    >
                      {t('project:common.delete')}
                    </button>
                    {type.inUse && (
                      <>
                        {' '}
                        <small id={`${id}-${type.id}`}>{t('workitem:types.inUse')}</small>
                      </>
                    )}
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

/** Verwaltung der Ticket-Typen, global (Administrator) oder eines Projekts (Projektverwalter). */
export function TypeManager(props: { scope: TypeScope }): JSX.Element {
  const { t } = useTranslation(['workitem', 'project']);
  const errorText = useErrorText();
  const { scope } = props;
  const base =
    scope === 'global'
      ? '/api/v1/admin/work-item-types'
      : `/api/v1/projects/${encodeURIComponent(scope.projectKey)}/work-item-types`;
  const [types, setTypes] = useState<WorkItemType[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [dialog, setDialog] = useState<OpenDialog | null>(null);
  /** Dialog, dessen Speichern zuletzt lief; nur in ihm darf der Fehler stehen, sonst auf der Seite. */
  const [savedFrom, setSavedFrom] = useState<OpenDialog | null>(null);
  const { error, busy, run, clear } = useAdminAction();
  const createButton = useRef<HTMLButtonElement>(null);
  const changed = useRef(false);
  const [version, setVersion] = useState(0);
  const reload = useCallback(() => setVersion((v) => v + 1), []);

  useEffect(() => {
    let active = true;
    apiFetch<WorkItemType[]>('GET', base)
      .then((loaded) => {
        if (!active) return;
        setTypes(loaded);
        setLoadError(null);
      })
      .catch((e: unknown) => active && setLoadError(errorText(e)));
    return () => {
      active = false;
    };
  }, [base, version, errorText]);

  function open(next: OpenDialog | null): void {
    clear();
    setDialog(next);
  }

  async function change(action: () => Promise<void>): Promise<boolean> {
    const ok = await run(action);
    changed.current = true;
    reload();
    return ok;
  }

  /** Bei einem Fehler bleibt der Dialog mit den Eingaben offen. */
  async function save(id: string | null, key: string, values: TypeValues): Promise<void> {
    const saved = dialog;
    setSavedFrom(saved);
    const ok = await change(async () => {
      if (id === null) await apiFetch('POST', base, { key, ...values });
      else await apiFetch('PATCH', `${base}/${id}`, values);
    });
    if (ok) setDialog((current) => (current === saved ? null : current));
  }

  const all = types ?? [];
  const editing = dialog?.kind === 'edit' ? all.find((type) => type.id === dialog.id) : undefined;
  const formOpen = dialog?.kind === 'create' || editing !== undefined;
  const formError = formOpen && savedFrom === dialog ? error : null;
  const pageError = (formError === null ? error : null) ?? loadError;
  // Verschwindet nach einer Änderung die Zeile mit dem Fokus, geht er auf „Typ anlegen“ statt verloren.
  // Bei offenem Formular bleibt er dort; der Knopf liegt dann hinter dem Dialog.
  const rescueFocus = useEffectEvent(() => {
    if (!formOpen && document.activeElement === document.body) createButton.current?.focus();
  });
  useEffect(() => {
    if (!changed.current) return;
    changed.current = false;
    rescueFocus();
  }, [types]);

  const actions = {
    onEdit: (type: WorkItemType) => open({ kind: 'edit', id: type.id }),
    onDelete: (type: WorkItemType) => open({ kind: 'delete', type }),
  };

  return (
    <>
      {pageError !== null && <p role="alert">{pageError}</p>}
      {types === null ? (
        loadError === null && <p role="status">{t('project:common.loading')}</p>
      ) : (
        <>
          <p>
            <button ref={createButton} type="button" onClick={() => open({ kind: 'create' })}>
              {t('workitem:types.create')}
            </button>
          </p>
          {scope === 'global' ? (
            <>
              <TypeTable
                caption={t('workitem:types.free')}
                empty={t('workitem:types.freeEmpty')}
                types={all.filter((type) => !type.isFixed)}
                all={all}
                actions={actions}
              />
              <TypeTable
                caption={t('workitem:types.fixed')}
                empty={t('workitem:types.none')}
                types={all.filter((type) => type.isFixed)}
                all={all}
                actions={actions}
              />
            </>
          ) : (
            <>
              <TypeTable
                caption={t('workitem:types.own')}
                empty={t('workitem:types.ownEmpty')}
                types={all.filter((type) => type.projectId !== null)}
                all={all}
                actions={actions}
              />
              <TypeTable
                caption={t('workitem:types.globalReadOnly')}
                empty={t('workitem:types.none')}
                types={all.filter((type) => type.projectId === null)}
                all={all}
              />
            </>
          )}
        </>
      )}
      {formOpen && (
        <TypeFormDialog
          key={editing?.id ?? 'create'}
          type={editing ?? null}
          candidates={all}
          busy={busy}
          error={formError}
          onSave={(key, values) => void save(editing?.id ?? null, key, values)}
          onClose={() => open(null)}
        />
      )}
      {dialog?.kind === 'delete' && (
        <ConfirmDialog
          title={t('workitem:types.deleteTitle')}
          text={t('workitem:types.deleteText', { name: dialog.type.name })}
          onClose={() => open(null)}
          onConfirm={() => {
            const target = dialog.type;
            setDialog(null);
            void change(async () => {
              await apiFetch('DELETE', `${base}/${target.id}`);
            });
          }}
        />
      )}
    </>
  );
}
