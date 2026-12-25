import { apiFetch } from '../../api/client';
import type { Decimal } from '../../api/decimal';
import { scopeBase, type Scope } from '../scope';

/** Datentyp des Servers und sein Schlüssel im Katalog `workitem:dataTypes`. */
export const DATA_TYPES = {
  text: 'text',
  number: 'number',
  date: 'date',
  boolean: 'boolean',
  select: 'select',
  multi_select: 'multiSelect',
  user: 'user',
} as const;

export type DataType = keyof typeof DATA_TYPES;

export interface FieldOption {
  id: string;
  name: string;
  position: number;
  archived: boolean;
  /** null: unbekannt, nie als „nicht verwendet“ zeigen. */
  inUse: boolean | null;
}

export interface Field {
  id: string;
  key: string;
  name: string;
  dataType: DataType;
  projectId: string | null;
  validation: {
    maxLength?: number;
    min?: number;
    max?: number;
    earliest?: string;
    latest?: string;
  };
  options: FieldOption[];
  /** null: unbekannt, nie als „nicht verwendet“ zeigen. */
  inUse: boolean | null;
  revision: number;
}

/** Nur gesetzte Grenzen; Zahlen als Text, damit sie ungerundet hinausgehen. */
export interface ValidationInput {
  maxLength?: number;
  min?: Decimal;
  max?: Decimal;
  earliest?: string;
  latest?: string;
}

export interface FieldValues {
  name: string;
  validation: ValidationInput;
}

export interface OptionInput {
  id?: string;
  name: string;
  archived: boolean;
}

/** Wert wie am Ticket, siehe Datentyp des Felds. */
export type FieldValue = string | number | boolean | string[];

export interface Binding {
  typeId: string;
  fieldId: string;
  projectId: string | null;
  required: boolean;
  defaultValue: FieldValue | null;
  position: number;
}

export interface BindingInput {
  required: boolean;
  defaultValue: string | boolean | string[] | Decimal | null;
  position: number;
}

export interface FieldApi {
  fieldsPath: string;
  typesPath: string;
  bindingsPath(typeId: string): string;
  find(id: string): Promise<Field>;
  create(key: string, dataType: DataType, values: FieldValues): Promise<Field>;
  update(field: Field, values: FieldValues): Promise<Field>;
  setOptions(field: Field, options: OptionInput[]): Promise<Field>;
  remove(id: string): Promise<void>;
  bind(typeId: string, fieldId: string, input: BindingInput): Promise<void>;
  unbind(typeId: string, fieldId: string): Promise<void>;
}

/** `ETag` eines Felds; Name, Prüfung und Auswahl teilen sich die Revision. */
const etag = (field: Field): string => `"${field.revision}"`;

/** Alle Aufrufe der freien Felder in einem Bereich. */
export function fieldApi(scope: Scope): FieldApi {
  const base = scopeBase(scope);
  const fieldsPath = `${base}/fields`;
  const typesPath = `${base}/work-item-types`;
  const bindingsPath = (typeId: string): string => `${typesPath}/${typeId}/fields`;
  return {
    fieldsPath,
    typesPath,
    bindingsPath,
    find: (id) => apiFetch('GET', `${fieldsPath}/${id}`),
    create: (key, dataType, { name, validation }) =>
      apiFetch('POST', fieldsPath, { key, name, dataType, validation }),
    update: (field, values) => apiFetch('PATCH', `${fieldsPath}/${field.id}`, values, etag(field)),
    setOptions: (field, options) =>
      apiFetch('PUT', `${fieldsPath}/${field.id}/options`, { options }, etag(field)),
    remove: (id) => apiFetch('DELETE', `${fieldsPath}/${id}`),
    bind: (typeId, fieldId, input) => apiFetch('PUT', `${bindingsPath(typeId)}/${fieldId}`, input),
    unbind: (typeId, fieldId) => apiFetch('DELETE', `${bindingsPath(typeId)}/${fieldId}`),
  };
}
