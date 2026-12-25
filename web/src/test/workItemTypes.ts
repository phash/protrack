/** Beispieltypen nach dem JSON-Vertrag der Typen (`/work-item-types`). */
export const PHASE = {
  id: 't-phase',
  key: 'phase',
  name: 'Phase',
  icon: 'phase',
  projectId: null,
  isFixed: true,
  mayBeRoot: true,
  capabilities: ['schedulable', 'container'],
  parentTypeIds: ['t-phase'],
  inUse: true,
};

export const CHANGE = {
  id: 't-change',
  key: 'change',
  name: 'Änderung',
  icon: 'gear',
  projectId: null,
  isFixed: false,
  mayBeRoot: true,
  capabilities: ['schedulable'],
  parentTypeIds: ['t-phase'],
  inUse: false,
};

export const RISK = {
  id: 't-risk',
  key: 'risk',
  name: 'Risiko',
  icon: 'shield',
  projectId: 'p1',
  isFixed: false,
  mayBeRoot: false,
  capabilities: ['estimable'],
  parentTypeIds: ['t-change'],
  inUse: false,
};
