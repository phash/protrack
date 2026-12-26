import { createInstance, type i18n } from 'i18next';
import admin from '../locales/de/admin.json';
import auth from '../locales/de/auth.json';
import common from '../locales/de/common.json';
import errors from '../locales/de/errors.json';
import gantt from '../locales/de/gantt.json';
import project from '../locales/de/project.json';
import search from '../locales/de/search.json';
import token from '../locales/de/token.json';
import workflow from '../locales/de/workflow.json';
import workitem from '../locales/de/workitem.json';

export const NAMESPACES = [
  'common',
  'gantt',
  'auth',
  'errors',
  'admin',
  'project',
  'workitem',
  'workflow',
  'search',
  'token',
] as const;

const resources = {
  de: { common, gantt, auth, errors, admin, project, workitem, workflow, search, token },
};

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
