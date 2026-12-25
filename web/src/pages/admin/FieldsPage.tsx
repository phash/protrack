import type { JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';
import { FieldManager } from '../fields/FieldManager';

export function FieldsPage(): JSX.Element {
  const { t } = useTranslation(['workitem', 'project']);
  return (
    <section>
      <h2>{t('workitem:fields.title')}</h2>
      <p>
        <Link to="/konto">{t('project:common.back')}</Link>
      </p>
      <FieldManager scope="global" />
    </section>
  );
}
