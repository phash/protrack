import type { JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';
import { TypeManager } from '../workItemTypes/TypeManager';

export function WorkItemTypesPage(): JSX.Element {
  const { t } = useTranslation(['workitem', 'project']);
  return (
    <section>
      <h2>{t('workitem:types.title')}</h2>
      <p>
        <Link to="/konto">{t('project:common.back')}</Link>
      </p>
      <TypeManager scope="global" />
    </section>
  );
}
