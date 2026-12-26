import { useEffect, useState, type FormEvent, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link, useNavigate } from 'react-router';
import { apiFetch } from '../api/client';
import { useErrorText } from '../api/errorText';
import { useSession } from '../auth/SessionContext';
import { loadTokens, OWN_TOKENS } from './tokens/tokenApi';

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
  const [changed, setChanged] = useState<'plain' | 'revoked' | 'kept' | null>(null);
  /** null, solange die Zahl der gültigen Tokens unbekannt ist. */
  const [validTokens, setValidTokens] = useState<number | null>(null);
  const [isCountFailed, setIsCountFailed] = useState(false);
  const [revokeTokens, setRevokeTokens] = useState(false);
  const [countRequest, setCountRequest] = useState(0);

  useEffect(() => {
    let active = true;
    loadTokens(OWN_TOKENS)
      .then(({ valid }) => {
        if (!active) return;
        setValidTokens(valid.length);
        setIsCountFailed(false);
      })
      .catch(() => {
        if (!active) return;
        setValidTokens(null);
        setIsCountFailed(true);
      });
    return () => {
      active = false;
    };
  }, [countRequest]);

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
      // Ohne gültige Tokens steht kein Kästchen da; ein früherer Haken gilt dann nicht.
      const isRevoking = revokeTokens && validTokens !== 0;
      await apiFetch<void>('PUT', '/api/v1/session/password', {
        oldPassword,
        newPassword,
        revokeTokens: isRevoking,
      });
      setOldPassword('');
      setNewPassword('');
      setConfirmation('');
      setRevokeTokens(false);
      setChanged(isRevoking ? 'revoked' : (validTokens ?? 0) > 0 ? 'kept' : 'plain');
      if (isRevoking) setValidTokens(0);
      setCountRequest((n) => n + 1);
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
        {validTokens === 0 ? (
          <p>{t('token:password.none')}</p>
        ) : (
          <>
            <p>
              <label>
                <input
                  type="checkbox"
                  aria-describedby="revoke-tokens-hint"
                  checked={revokeTokens}
                  onChange={(e) => setRevokeTokens(e.target.checked)}
                />
                {validTokens === null
                  ? t('token:password.revoke')
                  : t('token:password.revokeCount', { count: validTokens })}
              </label>
            </p>
            <p id="revoke-tokens-hint">
              {t('token:password.hint')}
              {isCountFailed && <> {t('token:password.countFailed')}</>}
            </p>
          </>
        )}
        {error !== null && <p role="alert">{error}</p>}
        {changed !== null && (
          <p role="status">
            {t('auth:account.changed')}
            {changed !== 'plain' && <> {t(`token:password.${changed}`)}</>}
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
