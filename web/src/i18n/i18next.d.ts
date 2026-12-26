import 'i18next';
import type admin from '../locales/de/admin.json';
import type auth from '../locales/de/auth.json';
import type common from '../locales/de/common.json';
import type errors from '../locales/de/errors.json';
import type gantt from '../locales/de/gantt.json';
import type project from '../locales/de/project.json';
import type search from '../locales/de/search.json';
import type token from '../locales/de/token.json';
import type workflow from '../locales/de/workflow.json';
import type workitem from '../locales/de/workitem.json';

declare module 'i18next' {
  interface CustomTypeOptions {
    defaultNS: 'common';
    resources: {
      common: typeof common;
      gantt: typeof gantt;
      auth: typeof auth;
      errors: typeof errors;
      admin: typeof admin;
      project: typeof project;
      workitem: typeof workitem;
      workflow: typeof workflow;
      search: typeof search;
      token: typeof token;
    };
  }
}
