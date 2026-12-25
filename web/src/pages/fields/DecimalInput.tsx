import { useId, type JSX, type Ref } from 'react';
import { useTranslation } from 'react-i18next';

/** Texteingabe einer Zahl. `type="number"` schiede aus: Manche Browser runden dort die Eingabe. */
export function DecimalInput({
  label,
  value,
  invalid,
  ref,
  onChange,
}: {
  label: string;
  value: string;
  invalid: boolean;
  ref?: Ref<HTMLInputElement>;
  onChange(value: string): void;
}): JSX.Element {
  const { t } = useTranslation(['workitem']);
  const id = useId();
  return (
    <p>
      <label>
        {label}
        <input
          ref={ref}
          inputMode="decimal"
          autoComplete="off"
          aria-invalid={invalid}
          aria-describedby={invalid ? `${id}-error ${id}-hint` : `${id}-hint`}
          value={value}
          onChange={(e) => onChange(e.target.value)}
        />
      </label>{' '}
      <small id={`${id}-hint`}>{t('workitem:fieldForm.numberHint')}</small>
      {invalid && (
        <>
          {' '}
          <strong id={`${id}-error`} role="alert">
            {t('workitem:fieldForm.numberInvalid')}
          </strong>
        </>
      )}
    </p>
  );
}
