import { useEffect, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { useParams } from 'react-router';
import { apiFetch } from '../../api/client';
import { TokenManager } from './TokenManager';

/** Zugangstokens eines beliebigen Kontos, für Administratoren. */
export function UserTokensPage(): JSX.Element {
  const { t } = useTranslation(['token']);
  const { id = '' } = useParams();
  /** Die Konten und die Seite, für die sie zuletzt geladen wurden, auch wenn das Laden scheiterte. */
  const [loaded, setLoaded] = useState<{ pageId: string; users: { id: string; login: string }[] }>({
    pageId: '',
    users: [],
  });
  // Erst hier zugeordnet: Beim Wechsel des Kontos liegt noch die vorige Liste vor, und ein Name gehört immer zur ID der Seite.
  const login = loaded.users.find((user) => user.id === id)?.login;
  const isLoading = login === undefined && loaded.pageId !== id;

  useEffect(() => {
    let active = true;
    apiFetch<{ id: string; login: string }[]>('GET', '/api/v1/admin/users')
      .then((users) => active && setLoaded({ pageId: id, users }))
      // Dann heißt das Konto „unbekannt“; ob es fehlt, sagt die Liste der Tokens.
      .catch(() => active && setLoaded((old) => ({ ...old, pageId: id })));
    return () => {
      active = false;
    };
  }, [id]);

  function text(kind: 'title' | 'account'): string {
    if (login !== undefined) return t(`token:page.${kind}For`, { login });
    return t(isLoading ? `token:page.${kind}Loading` : `token:page.${kind}Unknown`);
  }

  return (
    <TokenManager
      key={id}
      title={text('title')}
      account={text('account')}
      back={{ to: '/verwaltung/konten', label: t('token:page.backToUsers') }}
      isOwn={false}
      listPath={`/api/v1/admin/users/${encodeURIComponent(id)}/tokens`}
      revokePath="/api/v1/admin/tokens"
      projectsPath="/api/v1/admin/projects"
    />
  );
}
