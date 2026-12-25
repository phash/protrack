import { useEffect, useId, useRef, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { apiFetch } from '../../api/client';
import { formatDecimal, parseDecimal } from '../../api/decimal';
import { useErrorText } from '../../api/errorText';
import { FormDialog } from '../../components/FormDialog';
import { ConfirmDialog } from '../admin/adminShared';
import { useManagedList, useRescuedFocus } from '../admin/useManagedList';
import type { Scope } from '../scope';
import type { WorkItemType } from '../workItemTypes/TypeForm';
import { DecimalInput } from './DecimalInput';
import {
  fieldApi,
  type Binding,
  type BindingInput,
  type Field,
  type FieldApi,
  type FieldValue,
} from './fieldApi';
import { useValueText, type Account } from './fieldText';

/** Eingabe eines Standardwerts: Liste von IDs bei der Mehrfachauswahl, sonst der Text der Eingabe, leer = keiner. */
type Draft = string | string[];

function toDraft(field: Field, value: FieldValue | null): Draft {
  if (field.dataType === 'multi_select') return Array.isArray(value) ? value : [];
  if (value === null || Array.isArray(value)) return '';
  return typeof value === 'number' ? formatDecimal(value) : String(value);
}

/** undefined: Die Eingabe ist keine Zahl. */
function toDefault(field: Field, draft: Draft): BindingInput['defaultValue'] | undefined {
  if (Array.isArray(draft)) {
    // In der Reihenfolge der Auswahl, nicht der Klicks.
    const ids = field.options.map((o) => o.id).filter((id) => draft.includes(id));
    return ids.length === 0 ? null : ids;
  }
  if (draft.trim() === '') return null;
  if (field.dataType === 'boolean') return draft === 'true';
  if (field.dataType === 'number') return parseDecimal(draft) ?? undefined;
  return draft;
}

function DefaultValueInput(props: {
  field: Field;
  stored: FieldValue | null;
  draft: Draft;
  invalid: boolean;
  /** null: Dieser Bereich darf keine Konten auflisten. */
  accounts: Account[] | null;
  /** ID des Hinweises zum Standardwert. */
  hintId: string;
  onChange(draft: Draft): void;
}): JSX.Element {
  const { t } = useTranslation(['workitem']);
  const id = useId();
  const { field, stored, draft, accounts, hintId, onChange } = props;
  const valueText = useValueText(accounts ?? []);
  const label = t('workitem:bindings.defaultValue');
  // Archivierte Werte sind nur noch wählbar, wenn sie schon der Standardwert sind.
  const isStored = (id: string): boolean =>
    Array.isArray(stored) ? stored.includes(id) : stored === id;
  const options = field.options.filter((option) => !option.archived || isStored(option.id));

  if (Array.isArray(draft)) {
    return (
      <fieldset aria-describedby={hintId}>
        <legend>{label}</legend>
        {options.length === 0 && <p>{t('workitem:options.empty')}</p>}
        {options.map((option) => (
          <p key={option.id}>
            <label>
              <input
                type="checkbox"
                checked={draft.includes(option.id)}
                onChange={() =>
                  onChange(
                    draft.includes(option.id)
                      ? draft.filter((id) => id !== option.id)
                      : [...draft, option.id],
                  )
                }
              />
              {valueText(field, [option.id])}
            </label>
          </p>
        ))}
      </fieldset>
    );
  }
  if (field.dataType === 'number') {
    return (
      <DecimalInput
        label={label}
        value={draft}
        invalid={props.invalid}
        describedBy={hintId}
        onChange={onChange}
      />
    );
  }
  if (field.dataType === 'text') {
    return (
      <p>
        <label>
          {label}
          <textarea
            aria-describedby={hintId}
            value={draft}
            onChange={(e) => onChange(e.target.value)}
          />
        </label>
      </p>
    );
  }
  if (field.dataType === 'date') {
    return (
      <p>
        <label>
          {label}
          <input
            type="date"
            aria-describedby={hintId}
            value={draft}
            onChange={(e) => onChange(e.target.value)}
          />
        </label>
      </p>
    );
  }
  const choices: { value: string; text: string }[] =
    field.dataType === 'boolean'
      ? [
          { value: 'true', text: t('workitem:types.yes') },
          { value: 'false', text: t('workitem:types.no') },
        ]
      : field.dataType === 'select'
        ? options.map((option) => ({ value: option.id, text: valueText(field, option.id) }))
        : (accounts ?? [])
            .filter((account) => account.status !== 'LOCKED' || isStored(account.id))
            .map((account) => ({ value: account.id, text: account.displayName }));
  // Ein unbekannter gespeicherter Wert bleibt wählbar, damit Speichern ihn nicht still leert.
  if (typeof stored === 'string' && !choices.some((choice) => choice.value === stored)) {
    choices.push({ value: stored, text: valueText(field, stored) });
  }
  const noAccounts = field.dataType === 'user' && accounts === null;
  return (
    <p>
      <label>
        {label}
        <select
          aria-describedby={noAccounts ? `${id}-accounts ${hintId}` : hintId}
          value={draft}
          onChange={(e) => onChange(e.target.value)}
        >
          <option value="">{t('workitem:bindings.noDefault')}</option>
          {choices.map((choice) => (
            <option key={choice.value} value={choice.value}>
              {choice.text}
            </option>
          ))}
        </select>
      </label>{' '}
      {noAccounts && (
        <small id={`${id}-accounts`}>{t('workitem:bindings.accountUnavailable')}</small>
      )}
    </p>
  );
}

function BindingDialog(props: {
  /** null: neue Zuordnung. */
  binding: Binding | null;
  /** Wählbare Felder, beim Bearbeiten nur das eine. */
  candidates: Field[];
  /** Vorgabe für eine neue Zuordnung. */
  nextPosition: number;
  accounts: Account[] | null;
  busy: boolean;
  error: string | null;
  onSave(fieldId: string, input: BindingInput): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['workitem', 'project']);
  const { binding, candidates } = props;
  const id = useId();
  const fieldOf = (fieldId: string): Field | undefined =>
    candidates.find((candidate) => candidate.id === fieldId);
  const stored = binding?.defaultValue ?? null;
  const [fieldId, setFieldId] = useState(binding?.fieldId ?? '');
  const field = fieldOf(fieldId);
  const [required, setRequired] = useState(binding?.required ?? false);
  const [draft, setDraft] = useState<Draft>(() =>
    field === undefined ? '' : toDraft(field, stored),
  );
  const [position, setPosition] = useState(String(binding?.position ?? props.nextPosition));
  const [invalid, setInvalid] = useState(false);
  const defaultArea = useRef<HTMLDivElement>(null);

  function save(): void {
    if (field === undefined) return;
    const defaultValue = toDefault(field, draft);
    if (defaultValue === undefined) {
      setInvalid(true);
      defaultArea.current?.querySelector('input')?.focus();
      return;
    }
    props.onSave(field.id, { required, defaultValue, position: Number(position) });
  }

  return (
    <FormDialog
      title={
        binding === null
          ? t('workitem:bindings.add')
          : t('workitem:bindings.editTitle', { name: field?.name ?? '' })
      }
      submit={t('project:common.save')}
      busy={props.busy}
      error={props.error}
      onSubmit={save}
      onClose={props.onClose}
    >
      {binding === null && (
        <p>
          <label>
            {t('workitem:bindings.field')}
            <select
              required
              value={fieldId}
              onChange={(e) => {
                const chosen = fieldOf(e.target.value);
                setFieldId(e.target.value);
                setDraft(chosen === undefined ? '' : toDraft(chosen, null));
                setInvalid(false);
              }}
            >
              <option value="">{t('workitem:bindings.choose')}</option>
              {candidates.map((candidate) => (
                <option key={candidate.id} value={candidate.id}>
                  {t('workitem:form.candidate', { name: candidate.name, key: candidate.key })}
                </option>
              ))}
            </select>
          </label>{' '}
          {candidates.length === 0 && <small>{t('workitem:bindings.noCandidates')}</small>}
        </p>
      )}
      <p>
        <label>
          <input
            type="checkbox"
            aria-describedby={`${id}-required`}
            checked={required}
            onChange={() => setRequired(!required)}
          />
          {t('workitem:bindings.required')}
        </label>{' '}
        <small id={`${id}-required`}>{t('workitem:bindings.requiredHint')}</small>
      </p>
      {field !== undefined && (
        <div ref={defaultArea}>
          <DefaultValueInput
            field={field}
            stored={stored}
            draft={draft}
            invalid={invalid}
            accounts={props.accounts}
            hintId={`${id}-default`}
            onChange={(next) => {
              setDraft(next);
              setInvalid(false);
            }}
          />
          <small id={`${id}-default`}>{t('workitem:bindings.defaultHint')}</small>
        </div>
      )}
      <p>
        <label>
          {t('workitem:bindings.position')}
          <input
            type="number"
            required
            min={0}
            value={position}
            onChange={(e) => setPosition(e.target.value)}
          />
        </label>
      </p>
    </FormDialog>
  );
}

type OpenDialog = { kind: 'create' } | { kind: 'edit' | 'remove'; binding: Binding; field: Field };

function BindingList(props: {
  api: FieldApi;
  type: WorkItemType;
  fields: Field[];
  /** Ob dieser Bereich das Feld am Typ zuordnen darf. */
  mayBind(field: Field): boolean;
  accounts: Account[] | null;
  /** Ein Wechsel des Datentyps läuft; ein `PUT` schriebe danach den alten Standardwert. */
  locked: boolean;
  onChanged(): void;
}): JSX.Element {
  const { t } = useTranslation(['workitem', 'project']);
  const { api, type, fields, locked } = props;
  const lockId = useId();
  const list = useManagedList<Binding, OpenDialog>(api.bindingsPath(type.id));
  const { items: bindings, loadError, dialog, open } = list;
  const valueText = useValueText(props.accounts ?? []);

  const formOpen = dialog?.kind === 'create' || dialog?.kind === 'edit';
  const formError = formOpen && list.savedFrom === dialog ? list.error : null;
  const pageError = (formError === null ? list.error : null) ?? loadError;
  const addButton = useRescuedFocus(list.reloads, formOpen);

  const all = bindings ?? [];
  const rows = all.flatMap((binding) => {
    const field = fields.find((f) => f.id === binding.fieldId);
    return field === undefined ? [] : [{ binding, field }];
  });
  const lock = { 'aria-disabled': locked, 'aria-describedby': locked ? lockId : undefined };
  function openUnlocked(next: OpenDialog): void {
    if (!locked) open(next);
  }
  const action = (kind: 'edit' | 'remove', text: string, row: (typeof rows)[number]) => (
    <button
      type="button"
      aria-label={t('project:common.forName', { action: text, name: row.field.name })}
      {...lock}
      onClick={() => openUnlocked({ kind, ...row })}
    >
      {text}
    </button>
  );

  return (
    <>
      {pageError !== null && <p role="alert">{pageError}</p>}
      {bindings === null ? (
        loadError === null && <p role="status">{t('project:common.loading')}</p>
      ) : (
        <>
          <p>
            <button
              ref={addButton}
              type="button"
              {...lock}
              onClick={() => openUnlocked({ kind: 'create' })}
            >
              {t('workitem:bindings.add')}
            </button>{' '}
            {locked && <small id={lockId}>{t('workitem:bindings.locked')}</small>}
          </p>
          <table>
            <caption>{t('workitem:bindings.caption', { name: type.name })}</caption>
            <thead>
              <tr>
                <th scope="col">{t('workitem:bindings.field')}</th>
                <th scope="col">{t('workitem:bindings.position')}</th>
                <th scope="col">{t('workitem:bindings.required')}</th>
                <th scope="col">{t('workitem:bindings.defaultValue')}</th>
                <th scope="col">{t('workitem:bindings.scope')}</th>
                <th scope="col">{t('workitem:types.actions')}</th>
              </tr>
            </thead>
            <tbody>
              {rows.length === 0 && (
                <tr>
                  <td colSpan={6}>{t('workitem:bindings.empty')}</td>
                </tr>
              )}
              {rows.map((row) => (
                <tr key={row.field.id}>
                  <th scope="row">
                    {row.field.name} <small>({row.field.key})</small>
                  </th>
                  <td>{row.binding.position}</td>
                  <td>{row.binding.required ? t('workitem:types.yes') : t('workitem:types.no')}</td>
                  <td>{valueText(row.field, row.binding.defaultValue)}</td>
                  <td>
                    {row.binding.projectId === null
                      ? t('workitem:bindings.allProjects')
                      : t('workitem:bindings.oneProject')}
                  </td>
                  <td>
                    {props.mayBind(row.field) ? (
                      <>
                        {action('edit', t('workitem:bindings.edit'), row)}{' '}
                        {action('remove', t('workitem:bindings.remove'), row)}
                      </>
                    ) : (
                      t('workitem:bindings.readOnly')
                    )}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </>
      )}
      {(dialog?.kind === 'create' || dialog?.kind === 'edit') && (
        <BindingDialog
          key={dialog.kind === 'edit' ? dialog.field.id : 'create'}
          binding={dialog.kind === 'edit' ? dialog.binding : null}
          candidates={
            dialog.kind === 'edit'
              ? [dialog.field]
              : fields.filter(
                  (field) => props.mayBind(field) && !all.some((b) => b.fieldId === field.id),
                )
          }
          nextPosition={Math.max(-1, ...all.map((b) => b.position)) + 1}
          accounts={props.accounts}
          busy={list.busy || locked}
          error={formError}
          onSave={(fieldId, input) =>
            void list.save(async () => {
              await api.bind(type.id, fieldId, input);
              props.onChanged();
            })
          }
          onClose={() => open(null)}
        />
      )}
      {dialog?.kind === 'remove' && (
        <ConfirmDialog
          title={t('workitem:bindings.removeTitle')}
          text={t('workitem:bindings.removeText', { field: dialog.field.name, type: type.name })}
          confirm={t('workitem:bindings.remove')}
          onClose={() => open(null)}
          onConfirm={() => {
            const { field } = dialog;
            open(null);
            void list.change(async () => {
              await api.unbind(type.id, field.id);
              props.onChanged();
            });
          }}
        />
      )}
    </>
  );
}

/** Felder eines Typs mit Pflicht, Standardwert und Position. */
export function BindingEditor(props: {
  scope: Scope;
  fields: Field[];
  /** Ändert sich, wenn die Typen neu zu laden sind. */
  typesVersion: number;
  /** Zählt beendete Wechsel eines Datentyps; mit jedem laden die Bindungen neu. */
  finishedMigrations: number;
  /** Sperrt die Zuordnungen, solange ein Datentyp wechselt. */
  locked: boolean;
  /** Nach einer Änderung stimmt die Nutzung der Felder nicht mehr. */
  onChanged(): void;
}): JSX.Element {
  const { t } = useTranslation(['workitem']);
  const errorText = useErrorText();
  const { scope, fields, typesVersion } = props;
  const api = fieldApi(scope);
  const { typesPath } = api;
  const headingId = useId();
  const [types, setTypes] = useState<WorkItemType[]>([]);
  const [accounts, setAccounts] = useState<Account[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [typeId, setTypeId] = useState('');

  useEffect(() => {
    let active = true;
    apiFetch<WorkItemType[]>('GET', typesPath)
      .then((loaded) => {
        if (!active) return;
        setTypes(loaded);
        setError(null);
      })
      .catch((e: unknown) => active && setError(errorText(e)));
    return () => {
      active = false;
    };
  }, [typesPath, typesVersion, errorText]);

  // Konten auflisten darf nur der Administrator; im Projekt gibt es dafür keinen Pfad.
  const needsAccounts = scope === 'global' && fields.some((field) => field.dataType === 'user');
  useEffect(() => {
    if (!needsAccounts) return;
    let active = true;
    apiFetch<Account[]>('GET', '/api/v1/admin/users')
      .then((loaded) => active && setAccounts(loaded))
      .catch((e: unknown) => active && setError(errorText(e)));
    return () => {
      active = false;
    };
  }, [needsAccounts, errorText]);

  const type = types.find((candidate) => candidate.id === typeId);
  // Mit dem Datentyp eines Felds ändern sich seine Standardwerte. Der Schlüssel verwirft dann die alten Bindungen sofort; sonst
  // schriebe das nächste Speichern einen alten Wert über den umgewandelten.
  const dataTypes = fields.map((field) => `${field.id}:${field.dataType}`).join();
  const Heading = scope === 'global' ? 'h3' : 'h4';
  return (
    <section aria-labelledby={headingId}>
      <Heading id={headingId}>{t('workitem:bindings.title')}</Heading>
      {error !== null && <p role="alert">{error}</p>}
      <p>
        <label>
          {t('workitem:bindings.type')}
          <select value={type?.id ?? ''} onChange={(e) => setTypeId(e.target.value)}>
            <option value="">{t('workitem:bindings.choose')}</option>
            {types.map((candidate) => (
              <option key={candidate.id} value={candidate.id}>
                {t('workitem:form.candidate', { name: candidate.name, key: candidate.key })}
              </option>
            ))}
          </select>
        </label>
      </p>
      {type !== undefined && (
        <BindingList
          key={`${type.id} ${props.finishedMigrations} ${dataTypes}`}
          api={api}
          type={type}
          fields={fields}
          // Globales Feld am globalen Typ geht nur in der globalen Verwaltung.
          mayBind={(field) =>
            scope === 'global' || field.projectId !== null || type.projectId !== null
          }
          accounts={scope === 'global' ? accounts : null}
          locked={props.locked}
          onChanged={props.onChanged}
        />
      )}
    </section>
  );
}
