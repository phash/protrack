import { useEffect, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { useParams } from 'react-router';
import { apiFetch } from '../../api/client';
import { TokenManager } from './TokenManager';

/** Zugangstokens eines beliebigen Kontos, für Administratoren. */
export function UserTokensPage(): JSX.Element {
  const { t } = useTranslation(['token']);
  const { id = '' } = useParams();
  const [users, setUsers] = useState<{ id: string; login: string }[]>([]);
  // Erst hier zugeordnet: Beim Wechsel des Kontos liegt noch die vorige Liste vor, und ein Name gehört immer zur ID der Seite.
  const login = users.find((user) => user.id === id)?.login;

  useEffect(() => {
    let active = true;
    apiFetch<{ id: string; login: string }[]>('GET', '/api/v1/admin/users')
      .then((loaded) => active && setUsers(loaded))
      // Dann heißt das Konto „unbekannt“; ob es fehlt, sagt die Liste der Tokens.
      .catch(() => undefined);
    return () => {
      active = false;
    };
  }, [id]);

  return (
    <TokenManager
      key={id}
      title={
        login === undefined ? t('token:page.titleUnknown') : t('token:page.titleFor', { login })
      }
      account={
        login === undefined ? t('token:page.accountUnknown') : t('token:page.account', { login })
      }
      back={{ to: '/verwaltung/konten', label: t('token:page.backToUsers') }}
      isOwn={false}
      listPath={`/api/v1/admin/users/${encodeURIComponent(id)}/tokens`}
      revokePath="/api/v1/admin/tokens"
      projectsPath="/api/v1/admin/projects"
    />
  );
}
