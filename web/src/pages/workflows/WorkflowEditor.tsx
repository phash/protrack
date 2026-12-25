import { useEffect, useId, useLayoutEffect, useMemo, useRef, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { ApiError } from '../../api/client';
import { FormDialog } from '../../components/FormDialog';
import { subjectsOf } from './conditions';
import {
  addStatus,
  addTransition,
  check,
  hasNewStructure,
  keptStatuses,
  move,
  NAME_ID,
  removeStatus,
  removeTransition,
  renamedStatuses,
  toDraft,
  toModel,
  type BuiltModel,
  type Draft,
} from './draft';
import { isAboutCondition, isAboutName, problemCode, ruleCode, type Issue } from './issues';
import { useIssueText } from './issueText';
import { workflowKey } from './keys';
import { StatusList } from './StatusList';
import { TransitionList } from './TransitionList';
import {
  violationsOf,
  type EditorContext,
  type Workflow,
  type WorkflowInput,
  type WorkflowModel,
} from './workflowApi';

/** So oft weicht der Editor einem Schlüssel aus, den nur der Server als vergeben kennt. */
const KEY_ATTEMPTS = 5;

const isKeyConflict = (error: unknown, hasNewKeys: boolean): boolean =>
  error instanceof ApiError &&
  (error.key === 'workflow.keyTaken' || (error.key === 'workflow.endStatusChanged' && hasNewKeys));

/** Verstöße der Antwort an den Zeilen, die sie nennen; ohne passende Zeile gelten sie dem ganzen Workflow. */
function issuesFrom(error: unknown, built: BuiltModel): Issue[] | null {
  const found = violationsOf(error);
  if (found === null) return null;
  const row = (rows: Map<string, string>, key: string | null): string | null =>
    key === null ? null : (rows.get(key) ?? null);
  return [
    ...found.violations.map(({ rule, status, transition }): Issue => {
      const id = row(built.statusRows, status) ?? row(built.transitionRows, transition);
      const code = ruleCode(rule);
      return code === null
        ? { kind: 'unknown', code: rule, id, pending: false }
        : { kind: 'rule', code, id, pending: false };
    }),
    ...found.conditions.map(({ transition, problem }): Issue => {
      const id = row(built.transitionRows, transition);
      const code = problemCode(problem);
      return code === null
        ? { kind: 'unknown', code: problem, id, pending: false }
        : { kind: 'problem', code, id, pending: false };
    }),
  ];
}

const rowOf = (draft: Draft, id: string | null) =>
  draft.statuses.find((s) => s.id === id) ?? draft.transitions.find((x) => x.id === id);

/**
 * Editor für einen ganzen Workflow als Entwurf. Verstöße, die der Browser erkennt, stehen sofort am Eintrag und verhindern das
 * Senden; die übrigen meldet der Server. Dessen Verstöße gelten, bis sich der betroffene Eintrag ändert.
 */
export function WorkflowEditor(props: {
  /** Stand beim Öffnen, auf ihm beruht die Änderung; null: neuer Workflow. */
  workflow: Workflow | null;
  initialName: string;
  model: WorkflowModel;
  context: EditorContext;
  /** Bekannte Schlüssel von Workflows; ein neuer bekommt keinen davon. */
  takenKeys: string[];
  busy: boolean;
  error: string | null;
  onReload?: (() => void) | undefined;
  /** Sendet den Entwurf; [key] ist nur bei einem neuen Workflow von Bedeutung. */
  send(key: string, input: WorkflowInput): Promise<Workflow>;
  /** Führt das Speichern aus. [hasNewStructure]: Laufende Tickets bleiben auf ihrer Version. */
  onSave(action: () => Promise<Workflow>, hasNewStructure: boolean): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['workflow', 'project']);
  const issueText = useIssueText();
  const id = useId();
  const { workflow, context } = props;
  const subjects = useMemo(() => subjectsOf(context.fields), [context.fields]);
  const [original] = useState(() => toDraft(props.initialName, props.model, workflow !== null));
  const [draft, setDraft] = useState(original);
  const [announcement, setAnnouncement] = useState('');
  const [hasTried, setHasTried] = useState(false);
  const [rejected, setRejected] = useState<{ draft: Draft; issues: Issue[] } | null>(null);
  /** Zählt abgelehntes Speichern; danach geht der Fokus auf die Übersicht. */
  const [refusals, setRefusals] = useState(0);
  const summary = useRef<HTMLElement>(null);

  useEffect(() => {
    if (refusals > 0) summary.current?.focus();
  }, [refusals]);

  // Neue und entfernte Zeilen brauchen ein Ziel für den Fokus. Beim Verschieben behält ihn der Knopf von selbst.
  const focusTarget = useRef<string | null>(null);
  useLayoutEffect(() => {
    if (focusTarget.current === null) return;
    document.getElementById(focusTarget.current)?.focus();
    focusTarget.current = null;
  }, [draft]);

  const nameOf = (row: { name: string }): string => row.name.trim() || t('workflow:editor.unnamed');

  const local = useMemo(() => check(draft, subjects), [draft, subjects]);
  const remote = (rejected?.issues ?? []).filter((issue) => {
    if (local.some((other) => other.id === issue.id && other.code === issue.code)) return false;
    // Bedingung und Name hängen nur an ihrer Zeile, alles andere auch am übrigen Entwurf.
    if (issue.id !== null && (isAboutCondition(issue) || isAboutName(issue))) {
      return rowOf(draft, issue.id) === rowOf(rejected!.draft, issue.id);
    }
    return draft === rejected?.draft;
  });
  const issues = [...local.filter((issue) => hasTried || !issue.pending), ...remote];
  const at = (rowId: string): Issue[] => issues.filter((issue) => issue.id === rowId);
  const has = (list: Issue[], ...codes: string[]): boolean =>
    list.some((issue) => codes.includes(issue.code));

  const general = issues.filter((issue) => issue.id === null);
  const entries = [...new Set(issues.flatMap((issue) => (issue.id === null ? [] : [issue.id])))];
  const isRestructured = workflow !== null && hasNewStructure(original, draft, subjects);
  const renamed = renamedStatuses(draft).map((name) => nameOf({ name }));

  function entryText(rowId: string): string {
    const transition = draft.transitions.find((x) => x.id === rowId);
    if (transition !== undefined) {
      const status = draft.statuses.find((s) => s.id === transition.from) ?? { name: '' };
      return t('workflow:editor.issueTransition', {
        name: nameOf(transition),
        status: nameOf(status),
      });
    }
    const status = draft.statuses.find((s) => s.id === rowId);
    return status === undefined
      ? t('workflow:editor.issueName')
      : t('workflow:editor.issueStatus', { name: nameOf(status) });
  }

  function onMove(rowId: string, step: -1 | 1): void {
    const row = rowOf(draft, rowId);
    const result = move(draft, rowId, step);
    if (row === undefined || result === null) return;
    const { position, total } = result;
    setDraft(result.draft);
    setAnnouncement(t('workflow:editor.moved', { name: nameOf(row), position, total }));
  }

  /** Verlangt der Server andere Schlüssel, entstehen sie neu; der Benutzer sieht und wählt sie nicht. */
  async function send(): Promise<Workflow> {
    const reserved = new Set(context.formerKeys);
    const takenKeys = new Set(props.takenKeys);
    for (let attempt = 1; ; attempt++) {
      const built = toModel(draft, subjects, reserved);
      const key = workflow?.key ?? workflowKey(draft.name, takenKeys);
      try {
        return await props.send(key, { name: draft.name.trim(), model: built.model });
      } catch (e) {
        if (attempt < KEY_ATTEMPTS && isKeyConflict(e, built.created.length > 0)) {
          takenKeys.add(key);
          built.created.forEach((created) => reserved.add(created));
          continue;
        }
        const found = issuesFrom(e, built);
        if (found !== null) {
          setRejected({ draft, issues: found });
          setRefusals((n) => n + 1);
        }
        throw e;
      }
    }
  }

  function submit(): void {
    setHasTried(true);
    if (local.length > 0) {
      setRefusals((n) => n + 1);
      return;
    }
    setRejected(null);
    props.onSave(send, isRestructured);
  }

  const titleIssues = at(NAME_ID);
  const shared = { idPrefix: id, draft, onChange: setDraft, onMove, nameOf };

  return (
    <FormDialog
      title={
        workflow === null
          ? t('workflow:workflows.newTitle')
          : t('workflow:workflows.editTitle', { name: workflow.name })
      }
      submit={workflow === null ? t('project:common.create') : t('project:common.save')}
      busy={props.busy}
      error={props.error}
      onReload={props.onReload}
      onSubmit={submit}
      onClose={props.onClose}
    >
      <p>
        <label>
          {t('project:common.name')}
          <input
            id={`${id}-${NAME_ID}`}
            autoComplete="off"
            aria-invalid={titleIssues.length > 0 || undefined}
            aria-describedby={titleIssues.length > 0 ? `${id}-name-issues` : undefined}
            value={draft.name}
            onChange={(e) => setDraft({ ...draft, name: e.target.value })}
          />
        </label>{' '}
        {titleIssues.length > 0 && (
          <small id={`${id}-name-issues`}>{titleIssues.map(issueText).join(' ')}</small>
        )}
      </p>
      <h4>{t('workflow:editor.statuses')}</h4>
      <p>{t('workflow:editor.keyHint')}</p>
      <StatusList
        {...shared}
        issuesOf={(rowId) => {
          const found = at(rowId);
          return { texts: found.map(issueText), isNameInvalid: found.some(isAboutName) };
        }}
        onRemove={(rowId) => {
          const row = draft.statuses.find((s) => s.id === rowId);
          if (row === undefined) return;
          setDraft(removeStatus(draft, rowId));
          setAnnouncement(t('workflow:editor.removedStatus', { name: nameOf(row) }));
          focusTarget.current = row.stored === null ? `${id}-add` : `${id}-${rowId}-restore`;
        }}
      />
      <p>
        <button
          id={`${id}-add`}
          type="button"
          onClick={() => {
            const added = addStatus(draft);
            setDraft(added.draft);
            focusTarget.current = `${id}-${added.id}`;
          }}
        >
          {t('workflow:editor.addStatus')}
        </button>
      </p>
      <TransitionList
        {...shared}
        subjects={subjects}
        context={context}
        issuesOf={(rowId) => {
          const found = at(rowId);
          const own = found.filter((issue) => !isAboutCondition(issue));
          return {
            texts: own.map(issueText),
            conditionTexts: found.filter(isAboutCondition).map(issueText),
            isNameInvalid: own.some(isAboutName),
            isTargetInvalid: has(own, 'transitionStatusUnknown', 'transitionToSameStatus'),
          };
        }}
        onAdd={(from) => {
          const added = addTransition(draft, from);
          setDraft(added.draft);
          focusTarget.current = `${id}-${added.id}`;
        }}
        onRemove={(rowId) => {
          const row = draft.transitions.find((x) => x.id === rowId);
          if (row === undefined) return;
          setDraft(removeTransition(draft, rowId));
          setAnnouncement(t('workflow:editor.removedTransition', { name: nameOf(row) }));
          const from = keptStatuses(draft).find((s) => s.id === row.from);
          focusTarget.current =
            from === undefined || from.isEnd ? `${id}-add` : `${id}-${from.id}-add`;
        }}
      />
      {/* Beide immer da: Manche Screenreader sagen einen Bereich nicht an, der erst mit seinem Text entsteht. */}
      <p role="status">{announcement}</p>
      <div role="status">
        {renamed.length > 0 && (
          <p>{t('workflow:editor.displayNote', { names: renamed.join(', ') })}</p>
        )}
        {isRestructured && <p>{t('workflow:editor.structureNote')}</p>}
      </div>
      {issues.length > 0 && (
        <section ref={summary} tabIndex={-1} aria-labelledby={`${id}-summary`}>
          <h4 id={`${id}-summary`}>{t('workflow:editor.issues')}</h4>
          <ul>
            {general.map((issue) => (
              <li key={issue.code}>{issueText(issue)}</li>
            ))}
            {entries.map((rowId) => (
              <li key={rowId}>
                <button
                  type="button"
                  onClick={() => document.getElementById(`${id}-${rowId}`)?.focus()}
                >
                  {entryText(rowId)}
                </button>
              </li>
            ))}
          </ul>
        </section>
      )}
    </FormDialog>
  );
}
