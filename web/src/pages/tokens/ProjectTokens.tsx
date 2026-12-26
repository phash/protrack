import { useId, useRef, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { apiFetch } from '../../api/client';
import { useManagedList } from '../admin/useManagedList';
import { formatCreated, formatDate, MAX_LISTED, type UsedToken } from './tokenApi';

/** Tokens, die im Projekt gewirkt haben, für dieses Projekt sperren und freigeben. */
export function ProjectTokens(props: { projectKey: string }): JSX.Element {
  const { t } = useTranslation(['token', 'project']);
  const headingId = useId();
  const heading = useRef<HTMLHeadingElement>(null);
  const path = `/api/v1/projects/${encodeURIComponent(props.projectKey)}/tokens`;
  const list = useManagedList<UsedToken, never>(path);
  const { items: tokens, loadError, busy } = list;
  const [done, setDone] = useState<string | null>(null);
  const error = list.error ?? loadError;

  async function toggle(token: UsedToken): Promise<void> {
    if (busy) return;
    setDone(null);
    await list.change(async () => {
      await apiFetch(token.isBlocked ? 'DELETE' : 'PUT', `${path}/${token.id}/block`);
      const { id, name, isBlocked } = token;
      // Gilt auch, wenn das Neuladen danach scheitert.
      list.setItems(
        (old) =>
          old?.map((item) => (item.id === id ? { ...item, isBlocked: !isBlocked } : item)) ?? null,
      );
      setDone(
        isBlocked
          ? t('token:project.unblockedDone', { name })
          : t('token:project.blockedDone', { name }),
      );
    });
  }

  return (
    <section className="tokens" aria-labelledby={headingId}>
      <h3 id={headingId} ref={heading} tabIndex={-1}>
        {t('token:project.title')}
      </h3>
      <p>{t('token:project.intro')}</p>
      <p>{t('token:project.blockHint')}</p>
      {/* Immer da: Manche Screenreader sagen einen Bereich nicht an, der erst mit seinem Text entsteht. */}
      <p role="status">{done}</p>
      {error !== null && <p role="alert">{error}</p>}
      {loadError !== null && (
        <p>
          <button
            type="button"
            onClick={() => {
              // Der Knopf verschwindet mit dem Fehler.
              heading.current?.focus();
              list.reload();
            }}
          >
            {t('project:common.reload')}
          </button>
        </p>
      )}
      {tokens === null ? (
        loadError === null && <p role="status">{t('token:list.loading')}</p>
      ) : tokens.length === 0 ? (
        <p>{t('token:project.empty')}</p>
      ) : (
        <ul role="list" aria-labelledby={headingId}>
          {tokens.map((token) => {
            const action = token.isBlocked ? t('token:project.unblock') : t('token:project.block');
            const name = t('token:project.distinctName', {
              name: token.name,
              user: token.user.displayName,
              date: formatCreated(token.createdAt),
            });
            return (
              <li key={token.id}>
                <strong>{token.name}</strong>
                <dl>
                  <dt>{t('token:project.user')}</dt>
                  <dd>{token.user.displayName}</dd>
                  <dt>{t('token:list.createdAt')}</dt>
                  <dd>{formatCreated(token.createdAt)}</dd>
                  <dt>{t('token:list.lastUsedAt')}</dt>
                  <dd>{formatDate(token.lastUsedAt)}</dd>
                  <dt>{t('token:list.status')}</dt>
                  <dd>
                    {t('token:project.state', {
                      validity: token.valid ? t('token:project.valid') : t('token:project.ended'),
                      block: token.isBlocked
                        ? t('token:project.blocked')
                        : t('token:project.allowed'),
                    })}
                  </dd>
                </dl>
                {/* `disabled` nähme dem Knopf in Chromium den Fokus. */}
                <button
                  type="button"
                  aria-disabled={busy}
                  aria-label={t('project:common.forName', { action, name })}
                  onClick={() => void toggle(token)}
                >
                  {action}
                </button>
              </li>
            );
          })}
        </ul>
      )}
      {tokens !== null && tokens.length >= MAX_LISTED && <p>{t('token:project.limit')}</p>}
    </section>
  );
}
