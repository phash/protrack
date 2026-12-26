import type { JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { OWN_TOKENS } from './tokenApi';
import { TokenManager } from './TokenManager';

/** Die eigenen Zugangstokens. */
export function TokensPage(): JSX.Element {
  const { t } = useTranslation(['token', 'project']);
  return (
    <TokenManager
      title={t('token:page.title')}
      back={{ to: '/konto', label: t('project:common.back') }}
      isOwn
      listPath={OWN_TOKENS}
      revokePath={OWN_TOKENS}
      projectsPath="/api/v1/projects"
    />
  );
}
