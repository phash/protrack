import type { JSX, ReactNode } from 'react';
import { useTranslation } from 'react-i18next';

export function App(props: { children?: ReactNode }): JSX.Element {
  const { t } = useTranslation(['common']);
  return (
    <main>
      <h1>{t('common:app.title')}</h1>
      {props.children}
    </main>
  );
}
