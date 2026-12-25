import { useCallback } from 'react';
import { useTranslation } from 'react-i18next';
import { formatDecimal } from '../../api/decimal';
import type { Field, FieldValue } from './fieldApi';

export interface Account {
  id: string;
  displayName: string;
  status: string;
}

/** `JJJJ-MM-TT` als `TT.MM.JJJJ`, ohne Umweg über eine Zeitzone. */
export const formatDate = (value: string): string => value.split('-').reverse().join('.');

/** Liefert eine Funktion, die einen Wert eines Felds als Text zeigt. */
export function useValueText(
  accounts: Account[],
): (field: Field, value: FieldValue | null) => string {
  const { t } = useTranslation(['workitem']);
  return useCallback(
    (field, value) => {
      const optionName = (id: string): string => {
        const option = field.options.find((o) => o.id === id);
        if (option === undefined) return t('workitem:bindings.unknownOption');
        return option.archived
          ? t('workitem:fields.optionArchived', { name: option.name })
          : option.name;
      };
      if (value === null) return t('workitem:bindings.noDefault');
      if (typeof value === 'boolean')
        return value ? t('workitem:types.yes') : t('workitem:types.no');
      if (typeof value === 'number') return formatDecimal(value);
      if (Array.isArray(value)) return value.map(optionName).join(', ');
      if (field.dataType === 'select') return optionName(value);
      if (field.dataType === 'date') return formatDate(value);
      if (field.dataType === 'user') {
        return accounts.find((a) => a.id === value)?.displayName ?? t('workitem:bindings.account');
      }
      return value;
    },
    [t, accounts],
  );
}
