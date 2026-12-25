import { ApiError, apiFetch } from '../../api/client';
import type { Field } from '../fields/fieldApi';
import type { Account } from '../fields/fieldText';
import { scopeBase, type Scope } from '../scope';
import type { WorkItemType } from '../workItemTypes/TypeForm';

/** Kategorie des Servers und ihr Schlüssel im Katalog `workflow:categories`. */
export const CATEGORIES = { open: 'open', in_progress: 'inProgress', done: 'done' } as const;

export type Category = keyof typeof CATEGORIES;

export interface ModelStatus {
  key: string;
  name: string;
  category: Category;
  isEnd: boolean;
}

export interface ModelTransition {
  key: string;
  name: string;
  from: string;
  to: string;
  condition: string | null;
}

/** Aufbau eines Workflows; in Antwort, Vorlage und Anfrage gleich. Die Reihenfolge der Listen ist die der Anzeige. */
export interface WorkflowModel {
  initial: string;
  statuses: ModelStatus[];
  transitions: ModelTransition[];
}

export interface Workflow {
  id: string;
  key: string;
  name: string;
  /** null: global. */
  projectId: string | null;
  isFixed: boolean;
  version: number;
  revision: number;
  /** null: unbekannt, nie als „nicht verwendet“ zeigen. */
  inUse: boolean | null;
  /** null: Die Version ist nicht lesbar. */
  model: WorkflowModel | null;
}

export interface WorkflowTemplate {
  key: string;
  name: string;
  model: WorkflowModel;
}

export interface WorkflowInput {
  name: string;
  model: WorkflowModel;
}

export interface WorkflowBinding {
  typeId: string;
  definitionId: string;
  source: 'project' | 'global' | 'default';
  /** null: global nicht ermittelt; im Projekt darf der Benutzer nicht deployen. */
  otherTickets: number | null;
}

export interface Named {
  key: string;
  name: string;
}

/** Woraus sich Bedingungen zusammensetzen, und die Schlüssel, die neue Status nicht bekommen dürfen. */
export interface EditorContext {
  fields: Field[];
  types: Named[];
  roles: Named[];
  /** null: Dieser Bereich darf keine Konten auflisten. */
  accounts: Account[] | null;
  /** Schlüssel aller Status, die der Workflow hat oder je hatte. */
  formerKeys: string[];
}

export interface Violation {
  rule: string;
  status: string | null;
  transition: string | null;
}

export interface ConditionViolation {
  transition: string;
  problem: string;
}

/** Verstöße aus einem Fehler `workflow.modelInvalid`, sonst null. */
export function violationsOf(
  error: unknown,
): { violations: Violation[]; conditions: ConditionViolation[] } | null {
  if (!(error instanceof ApiError) || error.key !== 'workflow.modelInvalid') return null;
  const { violations, conditions } = error.problem;
  return {
    violations: Array.isArray(violations) ? (violations as Violation[]) : [],
    conditions: Array.isArray(conditions) ? (conditions as ConditionViolation[]) : [],
  };
}

export interface WorkflowApi {
  workflowsPath: string;
  bindingsPath: string;
  typesPath: string;
  all(): Promise<Workflow[]>;
  find(id: string): Promise<Workflow>;
  create(key: string, input: WorkflowInput): Promise<Workflow>;
  save(workflow: Workflow, input: WorkflowInput): Promise<Workflow>;
  remove(id: string): Promise<void>;
  templates(): Promise<WorkflowTemplate[]>;
  bindings(): Promise<WorkflowBinding[]>;
  bind(typeId: string, definitionId: string): Promise<void>;
  unbind(typeId: string): Promise<void>;
  /** [workflowId] null: ein neuer Workflow. */
  context(workflowId: string | null): Promise<EditorContext>;
}

interface KnownStatus {
  definitionId: string;
  key: string;
}

/** Alle Aufrufe der Workflows in einem Bereich. */
export function workflowApi(scope: Scope): WorkflowApi {
  const base = scopeBase(scope);
  const workflowsPath = `${base}/workflows`;
  const bindingsPath = `${base}/workflow-bindings`;
  const typesPath = `${base}/work-item-types`;
  return {
    workflowsPath,
    bindingsPath,
    typesPath,
    all: () => apiFetch('GET', workflowsPath),
    find: (id) => apiFetch('GET', `${workflowsPath}/${id}`),
    create: (key, input) => apiFetch('POST', workflowsPath, { key, ...input }),
    save: (workflow, input) =>
      apiFetch('PUT', `${workflowsPath}/${workflow.id}`, input, `"${workflow.revision}"`),
    remove: (id) => apiFetch('DELETE', `${workflowsPath}/${id}`),
    templates: () => apiFetch('GET', `${base}/workflow-templates`),
    bindings: () => apiFetch('GET', bindingsPath),
    bind: (typeId, definitionId) => apiFetch('PUT', `${bindingsPath}/${typeId}`, { definitionId }),
    unbind: (typeId) => apiFetch('DELETE', `${bindingsPath}/${typeId}`),
    context: async (workflowId) => {
      const inProject = scope !== 'global';
      const [fields, types, roles, accounts, statuses] = await Promise.all([
        apiFetch<Field[]>('GET', `${base}/fields`),
        apiFetch<WorkItemType[]>('GET', typesPath),
        // `/projects/{key}/roles` nennt nur Rollen mit Rechten im Projekt; `hasRole` gilt für alle.
        apiFetch<Named[]>('GET', inProject ? `${base}/workflow-roles` : `${base}/roles`),
        inProject ? null : apiFetch<Account[]>('GET', `${base}/users`),
        workflowId === null ? [] : apiFetch<KnownStatus[]>('GET', `${base}/workflow-statuses`),
      ]);
      const formerKeys = statuses.filter((s) => s.definitionId === workflowId).map((s) => s.key);
      return { fields, types, roles, accounts, formerKeys };
    },
  };
}
