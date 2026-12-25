import { useEffect, useId, useRef, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { ApiError } from '../../api/client';
import { UNKNOWN_ERROR_KEY } from '../../api/errorKeys';
import { FormDialog } from '../../components/FormDialog';
import { ConfirmDialog } from '../admin/adminShared';
import { useManagedList, useRescuedFocus } from '../admin/useManagedList';
import type { Scope } from '../scope';
import { BindingTable, type BindingDialog } from './BindingTable';
import { WorkflowEditor, type Change } from './WorkflowEditor';
import {
  workflowApi,
  type EditorContext,
  type Workflow,
  type WorkflowBinding,
  type WorkflowInput,
  type WorkflowModel,
  type WorkflowTemplate,
} from './workflowApi';

/**
 * Offener Dialog. `edit` hält den Stand beim Öffnen fest: Eine neuere Revision aus der Liste zu übernehmen, überschriebe beim nächsten
 * Speichern eine fremde Änderung, die der Benutzer nie gesehen hat.
 */
type OpenDialog =
  | { kind: 'choose'; templates: WorkflowTemplate[]; copyOf: string | null }
  | { kind: 'new'; name: string; model: WorkflowModel; context: EditorContext }
  | { kind: 'edit'; workflow: Workflow; model: WorkflowModel; context: EditorContext }
  | { kind: 'delete'; workflow: Workflow };

/** Anlegen ohne Antwort: Ob der Workflow entstanden ist, zeigt erst die Liste. */
interface LostCreate {
  /** Workflows, die es davor schon gab. */
  known: Set<string>;
  names: Set<string>;
  /** Workflows, auf die der Benutzer schon hingewiesen ist. */
  told: Set<string>;
}

const isAnswered = (error: unknown): boolean =>
  error instanceof ApiError && error.status > 0 && error.status < 500;

type Action = 'edit' | 'copy' | 'delete';

function WorkflowTable(props: {
  caption: string;
  empty: string;
  workflows: Workflow[];
  actions: Action[];
  onAction(action: Action, workflow: Workflow): void;
}): JSX.Element {
  const { t } = useTranslation(['workflow', 'project']);
  const id = useId();
  const { workflows, actions } = props;

  function usageText(inUse: boolean | null): string {
    if (inUse === null) return t('workflow:workflows.usageUnknown');
    return inUse ? t('workflow:workflows.used') : t('workflow:workflows.unused');
  }

  const actionText = {
    edit: t('workflow:workflows.edit'),
    copy: t('workflow:workflows.copy'),
    delete: t('project:common.delete'),
  };

  /** Ein unlesbarer Aufbau lässt sich weder bearbeiten noch kopieren, die Vorgabe nicht löschen. */
  const actionsOf = (workflow: Workflow): Action[] =>
    actions.filter((action) => (action === 'delete' ? !workflow.isFixed : workflow.model !== null));

  return (
    <table>
      <caption>{props.caption}</caption>
      <thead>
        <tr>
          <th scope="col">{t('project:common.name')}</th>
          <th scope="col">{t('workflow:workflows.statuses')}</th>
          <th scope="col">{t('workflow:workflows.usage')}</th>
          {actions.length > 0 && <th scope="col">{t('workflow:workflows.actions')}</th>}
        </tr>
      </thead>
      <tbody>
        {workflows.length === 0 && (
          <tr>
            <td colSpan={actions.length > 0 ? 4 : 3}>{props.empty}</td>
          </tr>
        )}
        {workflows.map((workflow) => {
          const isLocked = workflow.inUse === true && actionsOf(workflow).includes('delete');
          const reasonId = `${id}-${workflow.id}`;
          return (
            <tr key={workflow.id}>
              <th scope="row">
                {workflow.name} <small>({workflow.key})</small>
              </th>
              <td>
                {workflow.model?.statuses.map((status) => status.name).join(', ') ??
                  t('workflow:workflows.unreadable')}
              </td>
              <td>{usageText(workflow.inUse)}</td>
              {actions.length > 0 && (
                <td>
                  {actionsOf(workflow).map((action) => (
                    <span key={action}>
                      <button
                        type="button"
                        disabled={action === 'delete' && isLocked}
                        aria-describedby={action === 'delete' && isLocked ? reasonId : undefined}
                        aria-label={t('project:common.forName', {
                          action: actionText[action],
                          name: workflow.name,
                        })}
                        onClick={() => props.onAction(action, workflow)}
                      >
                        {actionText[action]}
                      </button>{' '}
                    </span>
                  ))}
                  {isLocked && <small id={reasonId}>{t('workflow:workflows.inUseReason')}</small>}
                </td>
              )}
            </tr>
          );
        })}
      </tbody>
    </table>
  );
}

/** Erster Schritt des Anlegens: Name und Vorlage oder Kopie. Gespeichert wird erst im Editor. */
function SourceDialog(props: {
  templates: WorkflowTemplate[];
  workflows: Workflow[];
  copyOf: string | null;
  busy: boolean;
  error: string | null;
  onNext(name: string, model: WorkflowModel): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['workflow', 'workitem', 'project']);
  // IDs und Schlüssel von Vorlagen können gleich lauten.
  const templates = props.templates.map(({ key, name, model }) => ({
    value: `template:${key}`,
    name,
    model,
  }));
  const copies = props.workflows.flatMap(({ id, key, name, model }) =>
    model === null
      ? []
      : [{ value: `copy:${id}`, name: t('workitem:form.candidate', { name, key }), model }],
  );
  const [name, setName] = useState('');
  const [source, setSource] = useState(
    props.copyOf === null ? (templates[0]?.value ?? '') : `copy:${props.copyOf}`,
  );
  const options = (list: typeof templates): JSX.Element[] =>
    list.map((option) => (
      <option key={option.value} value={option.value}>
        {option.name}
      </option>
    ));
  return (
    <FormDialog
      title={t('workflow:workflows.create')}
      submit={t('workflow:source.next')}
      busy={props.busy}
      error={props.error}
      onSubmit={() => {
        const chosen = [...templates, ...copies].find((option) => option.value === source);
        if (chosen !== undefined) props.onNext(name, chosen.model);
      }}
      onClose={props.onClose}
    >
      <p>
        <label>
          {t('project:common.name')}
          <input
            required
            autoComplete="off"
            value={name}
            onChange={(e) => setName(e.target.value)}
          />
        </label>
      </p>
      <p>
        <label>
          {t('workflow:source.label')}
          <select required value={source} onChange={(e) => setSource(e.target.value)}>
            <optgroup label={t('workflow:source.templates')}>{options(templates)}</optgroup>
            {copies.length > 0 && (
              <optgroup label={t('workflow:source.copies')}>{options(copies)}</optgroup>
            )}
          </select>
        </label>
      </p>
    </FormDialog>
  );
}

/**
 * Verwaltung der Workflows und ihrer Zuordnung je Typ, global (Administrator) oder eines Projekts („Workflow ausrollen“). Im Projekt
 * mit eigener Überschrift; wer es nicht ansehen darf, sieht nichts, auch keinen Fehler: Das Admin-Kennzeichen reicht hier nicht.
 */
export function WorkflowManager(props: {
  scope: Scope;
  /** Im Projekt nur mit „Workflow ausrollen“ (`canDeployWorkflows`); das Admin-Kennzeichen zählt dort nicht. */
  mayChange: boolean;
  /** Ändert sich, wenn die Typen der Seite neu zu laden sind. */
  typesVersion?: number;
}): JSX.Element | null {
  const { t } = useTranslation(['workflow', 'project']);
  const { scope, mayChange } = props;
  const isGlobal = scope === 'global';
  const api = workflowApi(scope);
  const list = useManagedList<Workflow, OpenDialog>(api.workflowsPath);
  const bindings = useManagedList<WorkflowBinding, BindingDialog>(api.bindingsPath);
  const { items: workflows, loadError, dialog, busy } = list;
  const [notice, setNotice] = useState('');
  const headingId = useId();
  const lostCreate = useRef<LostCreate | null>(null);
  /** Name eines Workflows, den ein Versuch ohne Antwort doch angelegt hat. */
  const [duplicate, setDuplicate] = useState<string | null>(null);

  // Mit einem gelöschten Typ enden seine Zuordnungen, damit ändert sich die Nutzung der Workflows.
  const { reload } = list;
  const { reload: reloadBindings } = bindings;
  const typesVersion = props.typesVersion ?? 0;
  const loadedVersion = useRef(typesVersion);
  useEffect(() => {
    if (loadedVersion.current === typesVersion) return;
    loadedVersion.current = typesVersion;
    reload();
    reloadBindings();
  }, [typesVersion, reload, reloadBindings]);

  const formOpen = dialog !== null && dialog.kind !== 'delete';
  const formError = formOpen && list.savedFrom === dialog ? list.error : null;
  const pageError = (formError === null ? list.error : null) ?? loadError;
  const createButton = useRescuedFocus(list.reloads, formOpen);

  if (!isGlobal && list.loadErrorKey === 'project.notFound') return null;
  // Erst zeigen, wenn feststeht, dass der Benutzer das Projekt ansehen darf.
  if (!isGlobal && workflows === null && loadError === null) return null;

  const all = workflows ?? [];

  function openChoice(copyOf: string | null): void {
    setNotice('');
    setDuplicate(null);
    lostCreate.current = null;
    void list.save(async () => ({ kind: 'choose', templates: await api.templates(), copyOf }));
  }

  async function editing(id: string): Promise<OpenDialog | null> {
    const [workflow, context] = await Promise.all([api.find(id), api.context(id)]);
    if (workflow.model === null) return null;
    return { kind: 'edit', workflow, model: workflow.model, context };
  }

  function onAction(action: Action, workflow: Workflow): void {
    setNotice('');
    if (action === 'copy') openChoice(workflow.id);
    else if (action === 'edit') void list.save(() => editing(workflow.id));
    else list.open({ kind: 'delete', workflow });
  }

  /** Legt an; nach einem Versuch ohne Antwort erst, wenn feststeht, dass nicht schon dieser den Workflow angelegt hat. */
  async function create(key: string, input: WorkflowInput): Promise<Workflow> {
    setDuplicate(null);
    const lost = lostCreate.current;
    if (lost !== null) {
      const created = (await api.all()).find(
        ({ id, name }) =>
          !lost.known.has(id) &&
          (name === input.name || (lost.names.has(name) && !lost.told.has(id))),
      );
      if (created !== undefined) {
        lost.told.add(created.id);
        setDuplicate(created.name);
        // Den Text liefert [duplicate].
        throw new ApiError(0, UNKNOWN_ERROR_KEY);
      }
    }
    try {
      return await api.create(key, input);
    } catch (e) {
      if (!isAnswered(e)) {
        lostCreate.current ??= {
          known: new Set(all.map(({ id }) => id)),
          names: new Set(),
          told: new Set(),
        };
        lostCreate.current.names.add(input.name);
      }
      throw e;
    }
  }

  /** Meldung nach dem Speichern; die Zahl kommt aus der danach neu gelesenen Zuordnung. */
  async function savedNotice(saved: Workflow, change: Change): Promise<string> {
    const { name } = saved;
    // Ist nur das Lesen der Zahl gescheitert, bleibt der Workflow trotzdem gespeichert.
    const fresh = await api.bindings().catch(() => null);
    if (fresh !== null) bindings.setItems(fresh);
    if (change === 'none') return t('workflow:workflows.saved', { name });
    const text =
      change === 'structure'
        ? t('workflow:workflows.savedStructure', { name })
        : t('workflow:workflows.savedDisplay', { name });
    const own = fresh?.filter((b) => b.definitionId === saved.id) ?? [];
    if (own.length === 0 || own.some((b) => b.otherTickets === null)) return text;
    const number = own.reduce((sum, b) => sum + (b.otherTickets ?? 0), 0);
    return `${text} ${t('workflow:workflows.otherTickets', { number })}`;
  }

  function form(): JSX.Element | null {
    if (dialog === null || dialog.kind === 'delete') return null;
    const shared = { busy, error: formError, onClose: () => list.open(null) };
    if (dialog.kind === 'choose') {
      return (
        <SourceDialog
          key="choose"
          {...shared}
          templates={dialog.templates}
          workflows={all}
          copyOf={dialog.copyOf}
          onNext={(name, model) =>
            void list.save(async () => ({
              kind: 'new',
              name,
              model,
              context: await api.context(null),
            }))
          }
        />
      );
    }
    const { model, context } = dialog;
    const takenKeys = all.map((workflow) => workflow.key);
    if (dialog.kind === 'new') {
      return (
        <WorkflowEditor
          key="new"
          {...shared}
          error={
            formError !== null && duplicate !== null
              ? t('workflow:workflows.createdBefore', { name: duplicate })
              : formError
          }
          workflow={null}
          initialName={dialog.name}
          model={model}
          context={context}
          takenKeys={takenKeys}
          send={create}
          onSave={(action) =>
            void list.save(async () => {
              const { name } = await action();
              setNotice(t('workflow:workflows.created', { name }));
            })
          }
        />
      );
    }
    const { workflow } = dialog;
    const isConflict = formError !== null && list.errorKey === 'workflow.revisionConflict';
    return (
      <WorkflowEditor
        key={`${workflow.id}-${workflow.revision}`}
        {...shared}
        workflow={workflow}
        initialName={workflow.name}
        model={model}
        context={context}
        takenKeys={takenKeys}
        onReload={isConflict ? () => void list.save(() => editing(workflow.id)) : undefined}
        send={(_key, input) => api.save(workflow, input)}
        onSave={(action, change) =>
          void list.save(async () => {
            setNotice(await savedNotice(await action(), change));
          })
        }
      />
    );
  }

  const content = (
    <>
      {pageError !== null && <p role="alert">{pageError}</p>}
      {/* Immer da: Manche Screenreader sagen einen Bereich nicht an, der erst mit seinem Text entsteht. */}
      <p role="status">
        {(workflows === null && loadError === null) || (busy && !formOpen)
          ? t('project:common.loading')
          : notice}
      </p>
      {workflows !== null && (
        <>
          {mayChange && (
            <p>
              <button ref={createButton} type="button" onClick={() => openChoice(null)}>
                {t('workflow:workflows.create')}
              </button>
            </p>
          )}
          {!mayChange && <p>{t('workflow:workflows.readOnly')}</p>}
          {isGlobal ? (
            <WorkflowTable
              caption={t('workflow:workflows.global')}
              empty={t('workflow:workflows.globalEmpty')}
              workflows={all}
              actions={['edit', 'copy', 'delete']}
              onAction={onAction}
            />
          ) : (
            <>
              <WorkflowTable
                caption={t('workflow:workflows.own')}
                empty={t('workflow:workflows.ownEmpty')}
                workflows={all.filter((workflow) => workflow.projectId !== null)}
                actions={mayChange ? ['edit', 'copy', 'delete'] : []}
                onAction={onAction}
              />
              <WorkflowTable
                caption={t('workflow:workflows.globalReadOnly')}
                empty={t('workflow:workflows.globalEmpty')}
                workflows={all.filter((workflow) => workflow.projectId === null)}
                actions={mayChange ? ['copy'] : []}
                onAction={onAction}
              />
            </>
          )}
          <BindingTable
            api={api}
            isGlobal={isGlobal}
            list={bindings}
            workflows={all}
            mayChange={mayChange}
            typesVersion={typesVersion}
            onChanged={reload}
          />
        </>
      )}
      {form()}
      {dialog?.kind === 'delete' && (
        <ConfirmDialog
          title={t('workflow:workflows.deleteTitle')}
          text={t('workflow:workflows.deleteText', { name: dialog.workflow.name })}
          onClose={() => list.open(null)}
          onConfirm={() => {
            const { id } = dialog.workflow;
            list.open(null);
            void list.change(() => api.remove(id));
          }}
        />
      )}
    </>
  );
  if (isGlobal) return content;
  return (
    <section aria-labelledby={headingId}>
      <h3 id={headingId}>{t('workflow:workflows.title')}</h3>
      {content}
    </section>
  );
}
