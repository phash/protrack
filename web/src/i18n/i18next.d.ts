import 'i18next';
import type common from '../locales/de/common.json';
import type gantt from '../locales/de/gantt.json';

declare module 'i18next' {
  interface CustomTypeOptions {
    defaultNS: 'common';
    resources: { common: typeof common; gantt: typeof gantt };
  }
}
