import { useEffect, useState, type FormEvent, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link, useNavigate } from 'react-router';
import { apiFetch } from '../api/client';
import { useErrorText } from '../api/errorText';
import { useSession } from '../auth/SessionContext';
import { OWN_TOKENS, type AccessToken } from './tokens/tokenApi';

export function AccountPage(): JSX.Element | null {
  const { t } = useTranslation(['auth', 'search', 'token']);
  const errorText = useErrorText();
  const { account, logout } = useSession();
  const navigate = useNavigate();
  const [oldPassword, setOldPassword] = useState('');
  const [newPassword, setNewPassword] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  /** Was nach dem Wechsel mit den Zugangstokens gilt; null: nichts geändert. */
  const [changed, setChanged] = useState<'revoked' | 'kept' | null>(null);
  /** Beim Laden der Seite gültige Tokens, nur ein Hinweis; null: unbekannt oder überholt. */
  const [validTokens, setValidTokens] = useState<number | null>(null);
  const [isCountFailed, setIsCountFailed] = useState(false);
  const [revokeTokens, setRevokeTokens] = useState(false);

  useEffect(() => {
    let active = true;
    apiFetch<AccessToken[]>('GET', OWN_TOKENS)
      .then((tokens) => active && setValidTokens(tokens.filter((token) => token.valid).length))
      .catch(() => active && setIsCountFailed(true));
    return () => {
      active = false;
    };
  }, []);

  if (account === null) return null;

  async function submit(event: FormEvent): Promise<void> {
    event.preventDefault();
    setError(null);
    setChanged(null);
    if (newPassword !== confirmation) {
      setError(t('auth:account.mismatch'));
      return;
    }
    setSubmitting(true);
    try {
      await apiFetch<void>('PUT', '/api/v1/session/password', {
        oldPassword,
        newPassword,
        // Genau die Wahl des Menschen: Die Zahl kann überholt sein, etwa weil gerade jemand anderes einen Token anlegt.
        revokeTokens,
      });
      setOldPassword('');
      setNewPassword('');
      setConfirmation('');
      setRevokeTokens(false);
      setChanged(revokeTokens ? 'revoked' : 'kept');
      setValidTokens(null);
      setIsCountFailed(false);
    } catch (e) {
      setError(errorText(e));
    } finally {
      setSubmitting(false);
    }
  }

  async function signOut(): Promise<void> {
    try {
      await logout();
      void navigate('/anmelden');
    } catch (e) {
      setError(errorText(e));
    }
  }

  return (
    <section>
      <h2>{t('auth:account.title')}</h2>
      <dl>
        <dt>{t('auth:account.displayName')}</dt>
        <dd>{account.displayName}</dd>
        <dt>{t('auth:account.login')}</dt>
        <dd>{account.login}</dd>
      </dl>
      <nav aria-label={t('auth:account.mainNav')}>
        <Link to="/projekte">{t('auth:account.projects')}</Link>{' '}
        <Link to="/suche">{t('search:page.nav')}</Link>{' '}
        <Link to="/konto/tokens">{t('token:page.manage')}</Link>
      </nav>
      {account.isAdmin && (
        <nav aria-label={t('auth:account.adminNav')}>
          <Link to="/verwaltung/konten">{t('auth:account.manageAccounts')}</Link>{' '}
          <Link to="/verwaltung/gruppen">{t('auth:account.manageGroups')}</Link>{' '}
          <Link to="/verwaltung/rollen">{t('auth:account.manageRoles')}</Link>{' '}
          <Link to="/verwaltung/rechteschemata">{t('auth:account.managePermissionSchemes')}</Link>{' '}
          <Link to="/verwaltung/sichtbarkeitsschemata">
            {t('auth:account.manageSecuritySchemes')}
          </Link>{' '}
          <Link to="/verwaltung/typen">{t('auth:account.manageTypes')}</Link>{' '}
          <Link to="/verwaltung/felder">{t('auth:account.manageFields')}</Link>{' '}
          <Link to="/verwaltung/workflows">{t('auth:account.manageWorkflows')}</Link>{' '}
          <Link to="/verwaltung/projekte">{t('auth:account.manageProjects')}</Link>
        </nav>
      )}
      <h3>{t('auth:account.passwordTitle')}</h3>
      <form onSubmit={(event) => void submit(event)}>
        <p>
          <label>
            {t('auth:account.oldPassword')}
            <input
              name="oldPassword"
              type="password"
              autoComplete="current-password"
              required
              value={oldPassword}
              onChange={(e) => setOldPassword(e.target.value)}
            />
          </label>
        </p>
        <p>
          <label>
            {t('auth:account.newPassword')}
            <input
              name="newPassword"
              type="password"
              autoComplete="new-password"
              required
              value={newPassword}
              onChange={(e) => setNewPassword(e.target.value)}
            />
          </label>
        </p>
        <p>
          <label>
            {t('auth:account.confirmPassword')}
            <input
              name="confirmation"
              type="password"
              autoComplete="new-password"
              required
              value={confirmation}
              onChange={(e) => setConfirmation(e.target.value)}
            />
          </label>
        </p>
        <p>
          <label>
            <input
              type="checkbox"
              aria-describedby="revoke-tokens-hint"
              checked={revokeTokens}
              onChange={(e) => setRevokeTokens(e.target.checked)}
            />
            {t('token:password.revoke')}
          </label>
        </p>
        <p id="revoke-tokens-hint">
          {t('token:password.hint')}
          {validTokens !== null && <> {t('token:password.count', { count: validTokens })}</>}
          {isCountFailed && <> {t('token:password.countFailed')}</>}
        </p>
        {error !== null && <p role="alert">{error}</p>}
        {changed !== null && (
          <p role="status">
            {t('auth:account.changed')} {t(`token:password.${changed}`)}
          </p>
        )}
        <button type="submit" disabled={submitting}>
          {submitting ? t('auth:account.submitting') : t('auth:account.submit')}
        </button>
      </form>
      <p>
        <button type="button" onClick={() => void signOut()}>
          {t('auth:account.logout')}
        </button>
      </p>
    </section>
  );
}
