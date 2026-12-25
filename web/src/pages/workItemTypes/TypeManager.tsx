import { useId, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { apiFetch } from '../../api/client';
import { ConfirmDialog } from '../admin/adminShared';
import { useManagedList, useRescuedFocus } from '../admin/useManagedList';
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
export function TypeManager(props: {
  scope: TypeScope;
  /** Meldet jede gespeicherte Änderung, damit andere Bereiche der Seite ihre Typen neu laden. */
  onChanged?: () => void;
}): JSX.Element {
  const { t } = useTranslation(['workitem', 'project']);
  const { scope } = props;
  const base =
    scope === 'global'
      ? '/api/v1/admin/work-item-types'
      : `/api/v1/projects/${encodeURIComponent(scope.projectKey)}/work-item-types`;
  const list = useManagedList<WorkItemType, OpenDialog>(base);
  const { items: types, loadError, dialog, open, busy } = list;

  const all = types ?? [];
  const editing = dialog?.kind === 'edit' ? all.find((type) => type.id === dialog.id) : undefined;
  const formOpen = dialog?.kind === 'create' || editing !== undefined;
  const formError = formOpen && list.savedFrom === dialog ? list.error : null;
  const pageError = (formError === null ? list.error : null) ?? loadError;
  const createButton = useRescuedFocus(list.reloads, formOpen);

  async function save(id: string | null, key: string, values: TypeValues): Promise<void> {
    await list.save(async () => {
      if (id === null) await apiFetch('POST', base, { key, ...values });
      else await apiFetch('PATCH', `${base}/${id}`, values);
      props.onChanged?.();
    });
  }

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
            open(null);
            void list.change(async () => {
              await apiFetch('DELETE', `${base}/${target.id}`);
              props.onChanged?.();
            });
          }}
        />
      )}
    </>
  );
}
