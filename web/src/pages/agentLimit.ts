/** Harte Sperre der Agentengrenze: diese Aktionen stehen nie in einer Aktionsliste (Spec S1-1b 7.5). */
export const AGENT_BLOCKED_ACTIONS = [
  'approve',
  'publish_release',
  'deploy_workflow',
  'start_migration',
  'approve_plugin',
  'administer',
] as const;

/** Wählbare Aktionen in der Reihenfolge des Servers; `label` ist der Schlüssel im Katalog `project:actions`. */
export const AGENT_SELECTABLE_ACTIONS = [
  { key: 'view', label: 'view' },
  { key: 'create', label: 'create' },
  { key: 'edit', label: 'edit' },
  { key: 'transition', label: 'transition' },
  { key: 'plan', label: 'plan' },
  { key: 'set_baseline', label: 'setBaseline' },
  { key: 'close_version', label: 'closeVersion' },
] as const;

export type AgentLimitMode = 'off' | 'read' | 'read_write';

export const AGENT_LIMIT_MODES = [
  { value: 'off', label: 'off' },
  { value: 'read', label: 'read' },
  { value: 'read_write', label: 'readWrite' },
] as const;
