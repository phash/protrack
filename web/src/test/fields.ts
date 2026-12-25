/** Beispielfelder nach dem JSON-Vertrag der freien Felder (`/fields`). */
export const NOTE = {
  id: 'f-note',
  key: 'note',
  name: 'Notiz',
  dataType: 'text',
  projectId: null,
  validation: { maxLength: 100 },
  options: [],
  inUse: false,
  revision: 1,
};

export const EFFORT = {
  ...NOTE,
  id: 'f-effort',
  key: 'effort',
  name: 'Aufwand',
  dataType: 'number',
  validation: { min: 0.5, max: 100 },
  inUse: true,
  revision: 4,
};

const option = (id: string, name: string, position: number, more: object = {}) => ({
  id,
  name,
  position,
  archived: false,
  inUse: false,
  ...more,
});

export const COLOR = {
  ...NOTE,
  id: 'f-color',
  key: 'color',
  name: 'Farbe',
  dataType: 'select',
  validation: {},
  options: [
    option('o-red', 'Rot', 0, { inUse: true }),
    option('o-green', 'Grün', 1),
    option('o-blue', 'Blau', 2, { archived: true }),
  ],
  inUse: true,
  revision: 3,
};

/** Feld des Projekts `p1`. */
export const CUSTOMER = {
  ...NOTE,
  id: 'f-customer',
  key: 'customer',
  name: 'Kunde',
  projectId: 'p1',
  validation: {},
};

export const binding = (typeId: string, fieldId: string, more: object = {}) => ({
  typeId,
  fieldId,
  projectId: null,
  required: false,
  defaultValue: null,
  position: 0,
  ...more,
});
