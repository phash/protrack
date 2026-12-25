import type {
  Workflow,
  WorkflowBinding,
  WorkflowModel,
  WorkflowTemplate,
} from '../pages/workflows/workflowApi';

/** Beispiele nach dem JSON-Vertrag der Workflows (`/workflows`). */
export const SIMPLE_MODEL: WorkflowModel = {
  initial: 'open',
  statuses: [
    { key: 'open', name: 'Offen', category: 'open', isEnd: false },
    { key: 'in_progress', name: 'In Arbeit', category: 'in_progress', isEnd: false },
    { key: 'done', name: 'Erledigt', category: 'done', isEnd: true },
  ],
  transitions: [
    {
      key: 'start_work',
      name: 'Arbeit beginnen',
      from: 'open',
      to: 'in_progress',
      condition: null,
    },
    { key: 'finish', name: 'Erledigen', from: 'in_progress', to: 'done', condition: null },
    { key: 'stop_work', name: 'Zurück zu Offen', from: 'in_progress', to: 'open', condition: null },
  ],
};

export const SIMPLE_TEMPLATE: WorkflowTemplate = {
  key: 'simple',
  name: 'Einfach',
  model: SIMPLE_MODEL,
};

export const DEFAULT: Workflow = {
  id: 'w-default',
  key: 'simple',
  name: 'Einfach',
  projectId: null,
  isFixed: true,
  version: 1,
  revision: 1,
  inUse: true,
  model: SIMPLE_MODEL,
};

export const DELIVERY: Workflow = {
  ...DEFAULT,
  id: 'w-delivery',
  key: 'delivery',
  name: 'Lieferung',
  isFixed: false,
  version: 3,
  revision: 5,
  inUse: false,
};

/** Workflow des Projekts `p1`. */
export const OWN: Workflow = {
  ...DELIVERY,
  id: 'w-own',
  key: 'own',
  name: 'Eigener',
  projectId: 'p1',
};

export const workflowBinding = (
  typeId: string,
  more: Partial<WorkflowBinding> = {},
): WorkflowBinding => ({
  typeId,
  definitionId: 'w-default',
  source: 'default',
  otherTickets: null,
  ...more,
});
