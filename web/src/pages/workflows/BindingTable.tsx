import { useEffect, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { apiFetch } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import { FormDialog } from '../../components/FormDialog';
import { ConfirmDialog } from '../admin/adminShared';
import { useRescuedFocus, type ManagedList } from '../admin/useManagedList';
import type { WorkItemType } from '../workItemTypes/TypeForm';
import type { Workflow, WorkflowApi, WorkflowBinding } from './workflowApi';

export type BindingDialog = {
  kind: 'assign' | 'remove';
  type: WorkItemType;
  binding: WorkflowBinding;
};

const SOURCES = {
  project: 'sourceProject',
  global: 'sourceGlobal',
  default: 'sourceDefault',
} as const;

function AssignDialog(props: {
  type: WorkItemType;
  current: string;
  workflows: Workflow[];
  busy: boolean;
  error: string | null;
  onSave(definitionId: string): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['workflow', 'workitem', 'project']);
  // Ein unlesbarer Workflow lässt sich nicht zuordnen.
  const usable = props.workflows.filter((workflow) => workflow.model !== null);
  const [chosen, setChosen] = useState(
    usable.some((workflow) => workflow.id === props.current) ? props.current : '',
  );
  return (
    <FormDialog
      title={t('workflow:bindings.assignTitle', { name: props.type.name })}
      submit={t('project:common.save')}
      busy={props.busy}
      error={props.error}
      onSubmit={() => props.onSave(chosen)}
      onClose={props.onClose}
    >
      <p>
        <label>
          {t('workflow:bindings.workflow')}
          <select required value={chosen} onChange={(e) => setChosen(e.target.value)}>
            {chosen === '' && <option value="">{t('workflow:editor.choose')}</option>}
            {usable.map((workflow) => (
              <option key={workflow.id} value={workflow.id}>
                {t('workitem:form.candidate', { name: workflow.name, key: workflow.key })}
              </option>
            ))}
          </select>
        </label>
      </p>
      <p>{t('workflow:bindings.hint')}</p>
    </FormDialog>
  );
}

/** Geltender Workflow je Typ mit seiner Herkunft; im Projekt auch die Zahl der Tickets auf anderem Stand. */
export function BindingTable(props: {
  api: WorkflowApi;
  isGlobal: boolean;
  list: ManagedList<WorkflowBinding, BindingDialog>;
  workflows: Workflow[];
  mayChange: boolean;
  /** Ändert sich, wenn die Typen neu zu laden sind. */
  typesVersion: number;
  /** Nach einer Änderung stimmt die Nutzung der Workflows nicht mehr. */
  onChanged(): void;
}): JSX.Element {
  const { t } = useTranslation(['workflow', 'workitem', 'project']);
  const errorText = useErrorText();
  const { api, isGlobal, list, workflows, typesVersion } = props;
  const { typesPath } = api;
  const { items: bindings, loadError, dialog, open } = list;
  const [types, setTypes] = useState<WorkItemType[] | null>(null);
  /** Typ, dessen Zuordnung zuletzt gelöst wurde: Mit ihr verschwindet der Knopf, der den Fokus hatte. */
  const [released, setReleased] = useState<string | null>(null);
  const assignButton = useRescuedFocus(list.reloads, dialog !== null);
  const [typesError, setTypesError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    apiFetch<WorkItemType[]>('GET', typesPath)
      .then((loaded) => {
        if (!active) return;
        setTypes(loaded);
        setTypesError(null);
      })
      .catch((e: unknown) => active && setTypesError(errorText(e)));
    return () => {
      active = false;
    };
  }, [typesPath, typesVersion, errorText]);

  const formError = dialog?.kind === 'assign' && list.savedFrom === dialog ? list.error : null;
  const pageError = (formError === null ? list.error : null) ?? loadError ?? typesError;
  const rows = (bindings ?? []).flatMap((binding) => {
    const type = types?.find((candidate) => candidate.id === binding.typeId);
    return type === undefined ? [] : [{ binding, type }];
  });
  const hasNumbers = rows.some(({ binding }) => binding.otherTickets !== null);
  const isOwn = ({ source }: WorkflowBinding): boolean =>
    source === (isGlobal ? 'global' : 'project');

  function actionButton(kind: BindingDialog['kind'], text: string, row: (typeof rows)[number]) {
    return (
      <button
        ref={kind === 'assign' && row.type.id === released ? assignButton : undefined}
        type="button"
        aria-label={t('project:common.forName', { action: text, name: row.type.name })}
        onClick={() => open({ kind, ...row })}
      >
        {text}
      </button>
    );
  }

  return (
    <>
      {pageError !== null && <p role="alert">{pageError}</p>}
      {bindings === null || types === null ? (
        pageError === null && <p role="status">{t('project:common.loading')}</p>
      ) : (
        <>
          <p>{t('workflow:bindings.hint')}</p>
          <table>
            <caption>{t('workflow:bindings.title')}</caption>
            <thead>
              <tr>
                <th scope="col">{t('workflow:bindings.type')}</th>
                <th scope="col">{t('workflow:bindings.workflow')}</th>
                <th scope="col">{t('workflow:bindings.source')}</th>
                {hasNumbers && <th scope="col">{t('workflow:bindings.otherTickets')}</th>}
                {props.mayChange && <th scope="col">{t('workflow:workflows.actions')}</th>}
              </tr>
            </thead>
            <tbody>
              {rows.map((row) => (
                <tr key={row.type.id}>
                  <th scope="row">
                    {row.type.name} <small>({row.type.key})</small>
                  </th>
                  <td>
                    {workflows.find((w) => w.id === row.binding.definitionId)?.name ??
                      t('workflow:bindings.unknownWorkflow')}
                  </td>
                  <td>{t(`workflow:bindings.${SOURCES[row.binding.source]}`)}</td>
                  {hasNumbers && <td>{row.binding.otherTickets}</td>}
                  {props.mayChange && (
                    <td>
                      {actionButton('assign', t('workflow:bindings.assign'), row)}{' '}
                      {isOwn(row.binding) &&
                        actionButton('remove', t('workflow:bindings.remove'), row)}
                    </td>
                  )}
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
      {dialog?.kind === 'assign' && (
        <AssignDialog
          key={dialog.type.id}
          type={dialog.type}
          current={dialog.binding.definitionId}
          workflows={workflows}
          busy={list.busy}
          error={formError}
          onSave={(definitionId) =>
            void list.save(async () => {
              await api.bind(dialog.type.id, definitionId);
              props.onChanged();
            })
          }
          onClose={() => open(null)}
        />
      )}
      {dialog?.kind === 'remove' && (
        <ConfirmDialog
          title={t('workflow:bindings.removeTitle')}
          text={
            isGlobal
              ? t('workflow:bindings.removeGlobal', { name: dialog.type.name })
              : t('workflow:bindings.removeProject', { name: dialog.type.name })
          }
          confirm={t('workflow:bindings.remove')}
          onClose={() => open(null)}
          onConfirm={() => {
            const { type } = dialog;
            setReleased(type.id);
            open(null);
            void list.change(async () => {
              await api.unbind(type.id);
              props.onChanged();
            });
          }}
        />
      )}
    </>
  );
}
