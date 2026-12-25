import { useId, useRef, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { formatDecimal, parseDecimal } from '../../api/decimal';
import { FormDialog } from '../../components/FormDialog';
import { DecimalInput } from './DecimalInput';
import {
  DATA_TYPES,
  type DataType,
  type Field,
  type FieldValues,
  type ValidationInput,
} from './fieldApi';

/** Dialog zum Anlegen (`field` null) und Bearbeiten eines Felds mit den Prüfungen seines Datentyps. */
export function FieldFormDialog(props: {
  /** Stand beim Öffnen; auf ihm beruht die Änderung. */
  field: Field | null;
  busy: boolean;
  error: string | null;
  onReload?: (() => void) | undefined;
  onSave(key: string, dataType: DataType, values: FieldValues): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['workitem', 'project']);
  const { field } = props;
  const id = useId();
  const limits = field?.validation ?? {};
  const decimal = (value: number | undefined): string =>
    value === undefined ? '' : formatDecimal(value);
  const [key, setKey] = useState(field?.key ?? '');
  const [name, setName] = useState(field?.name ?? '');
  const [dataType, setDataType] = useState<DataType>(field?.dataType ?? 'text');
  const [maxLength, setMaxLength] = useState(limits.maxLength?.toString() ?? '');
  const [min, setMin] = useState(decimal(limits.min));
  const [max, setMax] = useState(decimal(limits.max));
  const [earliest, setEarliest] = useState(limits.earliest ?? '');
  const [latest, setLatest] = useState(limits.latest ?? '');
  const [invalid, setInvalid] = useState<'min' | 'max' | null>(null);
  const minInput = useRef<HTMLInputElement>(null);
  const maxInput = useRef<HTMLInputElement>(null);

  function save(): void {
    const validation: ValidationInput = {};
    if (dataType === 'text' && maxLength !== '') validation.maxLength = Number(maxLength);
    if (dataType === 'number') {
      for (const [limit, text, input] of [
        ['min', min, minInput],
        ['max', max, maxInput],
      ] as const) {
        if (text.trim() === '') continue;
        const parsed = parseDecimal(text);
        if (parsed === null) {
          setInvalid(limit);
          input.current?.focus();
          return;
        }
        validation[limit] = parsed;
      }
    }
    if (dataType === 'date') {
      if (earliest !== '') validation.earliest = earliest;
      if (latest !== '') validation.latest = latest;
    }
    props.onSave(key, dataType, { name, validation });
  }

  const dateInput = (
    label: string,
    value: string,
    onChange: (value: string) => void,
  ): JSX.Element => (
    <p>
      <label>
        {label}
        <input type="date" value={value} onChange={(e) => onChange(e.target.value)} />
      </label>
    </p>
  );
  const hasValidation = dataType === 'text' || dataType === 'number' || dataType === 'date';

  return (
    <FormDialog
      title={field === null ? t('workitem:fields.create') : t('workitem:fields.editTitle')}
      submit={field === null ? t('project:common.create') : t('project:common.save')}
      busy={props.busy}
      error={props.error}
      onReload={props.onReload}
      onSubmit={save}
      onClose={props.onClose}
    >
      <p>
        <label>
          {t('project:common.key')}
          <input
            required
            autoComplete="off"
            disabled={field !== null}
            aria-describedby={field === null ? undefined : `${id}-key`}
            value={key}
            onChange={(e) => setKey(e.target.value)}
          />
        </label>{' '}
        {field !== null && <small id={`${id}-key`}>{t('workitem:form.keyReason')}</small>}
      </p>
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
          {t('workitem:fields.dataType')}
          <select
            disabled={field !== null}
            aria-describedby={`${id}-type`}
            value={dataType}
            onChange={(e) => {
              setDataType(e.target.value as DataType);
              setInvalid(null);
            }}
          >
            {(Object.keys(DATA_TYPES) as DataType[]).map((type) => (
              <option key={type} value={type}>
                {t(`workitem:dataTypes.${DATA_TYPES[type]}`)}
              </option>
            ))}
          </select>
        </label>{' '}
        <small id={`${id}-type`}>
          {field !== null
            ? t('workitem:fieldForm.dataTypeReason')
            : (dataType === 'select' || dataType === 'multi_select') &&
              t('workitem:fieldForm.optionsHint')}
        </small>
      </p>
      <fieldset aria-describedby={`${id}-validation`}>
        <legend>{t('workitem:fields.validation')}</legend>
        <p id={`${id}-validation`}>
          {hasValidation
            ? t('workitem:fieldForm.validationHint')
            : t('workitem:fieldForm.noValidation')}
        </p>
        {dataType === 'text' && (
          <p>
            <label>
              {t('workitem:fieldForm.maxLength')}
              <input
                type="number"
                min={1}
                max={2000}
                value={maxLength}
                onChange={(e) => setMaxLength(e.target.value)}
              />
            </label>
          </p>
        )}
        {dataType === 'number' && (
          <>
            <DecimalInput
              ref={minInput}
              label={t('workitem:fieldForm.min')}
              value={min}
              invalid={invalid === 'min'}
              onChange={(value) => {
                setMin(value);
                setInvalid(null);
              }}
            />
            <DecimalInput
              ref={maxInput}
              label={t('workitem:fieldForm.max')}
              value={max}
              invalid={invalid === 'max'}
              onChange={(value) => {
                setMax(value);
                setInvalid(null);
              }}
            />
          </>
        )}
        {dataType === 'date' && (
          <>
            {dateInput(t('workitem:fieldForm.earliest'), earliest, setEarliest)}
            {dateInput(t('workitem:fieldForm.latest'), latest, setLatest)}
          </>
        )}
      </fieldset>
    </FormDialog>
  );
}
