import { createInstance, type i18n } from 'i18next';
import common from '../locales/de/common.json';
import gantt from '../locales/de/gantt.json';

export const NAMESPACES = ['common', 'gantt'] as const;

const resources = { de: { common, gantt } };

function onMissingKey(_lngs: readonly string[], ns: string, key: string): void {
  const message = `missing translation key: ${ns}:${key}`;
  if (import.meta.env.PROD) {
    console.error(message);
    return;
  }
  throw new Error(message);
}

export async function initI18n(locale: 'de'): Promise<i18n> {
  const instance = createInstance();
  await instance.init({
    lng: locale,
    fallbackLng: false,
    ns: NAMESPACES,
    defaultNS: 'common',
    resources,
    interpolation: { escapeValue: false },
    returnNull: false,
    saveMissing: true,
    missingKeyHandler: onMissingKey,
  });
  return instance;
}
