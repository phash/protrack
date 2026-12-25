import type { JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';
import { WorkflowManager } from '../workflows/WorkflowManager';

export function WorkflowsPage(): JSX.Element {
  const { t } = useTranslation(['workflow', 'project']);
  return (
    <section>
      <h2>{t('workflow:workflows.title')}</h2>
      <p>
        <Link to="/konto">{t('project:common.back')}</Link>
      </p>
      <WorkflowManager scope="global" mayChange />
    </section>
  );
}
