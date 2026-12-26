import { useCallback } from 'react';
import { useTranslation } from 'react-i18next';
import { ApiError } from './client';
import { API_ERROR_KEYS, CLIENT_ERROR_KEYS, UNKNOWN_ERROR_KEY } from './errorKeys';

/** Liefert eine Funktion, die einen Fehler übersetzt; unbekannte Schlüssel und fremde Fehler zeigen den allgemeinen Text. */
export function useErrorText(): (error: unknown) => string {
  const { t } = useTranslation(['errors']);
  return useCallback(
    (error: unknown) => {
      const keys: readonly string[] = [...API_ERROR_KEYS, ...CLIENT_ERROR_KEYS];
      const known = error instanceof ApiError && keys.includes(error.key);
      const key = known ? error.key : UNKNOWN_ERROR_KEY;
      return (t as (key: string) => string)(`errors:${key}`);
    },
    [t],
  );
}
