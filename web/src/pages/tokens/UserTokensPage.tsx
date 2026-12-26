import { useEffect, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { useParams } from 'react-router';
import { apiFetch } from '../../api/client';
import { TokenManager } from './TokenManager';

/** Zugangstokens eines beliebigen Kontos, für Administratoren. */
export function UserTokensPage(): JSX.Element {
  const { t } = useTranslation(['token']);
  const { id = '' } = useParams();
  const [login, setLogin] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    apiFetch<{ id: string; login: string }[]>('GET', '/api/v1/admin/users')
      .then((users) => active && setLogin(users.find((user) => user.id === id)?.login ?? null))
      // Ohne den Namen bleibt die Überschrift allgemein; ob das Konto fehlt, sagt die Liste der Tokens.
      .catch(() => active && setLogin(null));
    return () => {
      active = false;
    };
  }, [id]);

  return (
    <TokenManager
      key={id}
      title={login === null ? t('token:page.title') : t('token:page.titleFor', { login })}
      back={{ to: '/verwaltung/konten', label: t('token:page.backToUsers') }}
      isOwn={false}
      listPath={`/api/v1/admin/users/${encodeURIComponent(id)}/tokens`}
      revokePath="/api/v1/admin/tokens"
      projectsPath="/api/v1/admin/projects"
    />
  );
}
