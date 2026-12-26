import { useEffect, useId, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { AGENT_SELECTABLE_ACTIONS } from '../agentLimit';
import { formatDate, MAX_LISTED, splitTokens, type AccessToken, type ProjectRef } from './tokenApi';

/** Uhrzeit, jede Minute neu: Ein Token kann ablaufen, während die Seite offen steht. */
function useNow(): number {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), 60_000);
    return () => clearInterval(timer);
  }, []);
  return now;
}

/** Tokens eines Kontos, gültige getrennt von abgelaufenen und widerrufenen. Zeigt nie einen Klartext; den kennt der Server nicht. */
export function TokenList(props: {
  tokens: AccessToken[];
  /** null: noch nicht geladen oder Laden gescheitert; dann steht nur die Anzahl da. */
  projects: ProjectRef[] | null;
  isOwn: boolean;
  onRevoke(token: AccessToken): void;
}): JSX.Element {
  const { t } = useTranslation(['token', 'project']);
  const id = useId();
  const { tokens, projects } = props;
  const { valid, ended } = splitTokens(tokens, useNow());

  function projectText(token: AccessToken): string {
    if (token.allProjects) return props.isOwn ? t('token:list.allOwn') : t('token:list.allOf');
    const ids = token.projectIds ?? [];
    if (projects === null) return t('token:list.projectCount', { count: ids.length });
    const names = projects.filter((p) => ids.includes(p.id)).map((p) => `${p.name} (${p.key})`);
    const hidden = ids.length - names.length;
    if (hidden > 0) names.push(t('token:list.hiddenCount', { count: hidden }));
    return names.join(', ');
  }

  function actionText(token: AccessToken): string {
    return token.actions
      .map((key) => {
        const known = AGENT_SELECTABLE_ACTIONS.find((action) => action.key === key);
        return known === undefined ? key : t(`project:actions.${known.label}`);
      })
      .join(', ');
  }

  function statusText(token: AccessToken): string {
    if (token.revokedAt !== null) {
      return t('token:list.revokedAt', { date: formatDate(token.revokedAt) });
    }
    const date = formatDate(token.expiresAt);
    return valid.includes(token)
      ? t('token:list.validUntil', { date })
      : t('token:list.expiredAt', { date });
  }

  const item = (token: AccessToken, isValid: boolean): JSX.Element => (
    <li key={token.id}>
      <strong>{token.name}</strong>
      <dl>
        <dt>{t('token:list.status')}</dt>
        <dd>{statusText(token)}</dd>
        <dt>{t('token:list.projects')}</dt>
        <dd>{projectText(token)}</dd>
        <dt>{t('token:list.actions')}</dt>
        <dd>{actionText(token)}</dd>
        <dt>{t('token:list.createdAt')}</dt>
        <dd>{formatDate(token.createdAt)}</dd>
      </dl>
      {isValid && (
        <button
          type="button"
          aria-label={t('project:common.forName', {
            action: t('token:revoke.action'),
            name: token.name,
          })}
          onClick={() => props.onRevoke(token)}
        >
          {t('token:revoke.action')}
        </button>
      )}
    </li>
  );

  if (tokens.length === 0) {
    return <p>{props.isOwn ? t('token:list.empty') : t('token:list.emptyFor')}</p>;
  }
  return (
    <>
      <h3 id={`${id}-valid`}>{t('token:list.valid')}</h3>
      {valid.length === 0 ? (
        <p>{t('token:list.noValid')}</p>
      ) : (
        <ul role="list" aria-labelledby={`${id}-valid`}>
          {valid.map((token) => item(token, true))}
        </ul>
      )}
      {ended.length > 0 && (
        <>
          <h3 id={`${id}-ended`}>{t('token:list.ended')}</h3>
          <ul role="list" aria-labelledby={`${id}-ended`}>
            {ended.map((token) => item(token, false))}
          </ul>
        </>
      )}
      {tokens.length >= MAX_LISTED && <p>{t('token:list.limit')}</p>}
    </>
  );
}
