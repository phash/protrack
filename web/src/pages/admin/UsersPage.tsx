import { useCallback, useEffect, useState, type FormEvent, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';
import { ApiError, apiFetch } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import { Dialog } from '../../components/Dialog';

type AccountStatus = 'INVITED' | 'ACTIVE' | 'LOCKED';

interface ManagedAccount {
  id: string;
  login: string;
  displayName: string;
  status: AccountStatus;
  isAdmin: boolean;
}

interface IssuedLink {
  login: string;
  url: string;
  expiresAt: string;
}

const USERS = '/api/v1/admin/users';

/** Der Link liegt nur im Zustand des geöffneten Dialogs; Schließen setzt ihn auf `null`. */
function LinkDialog(props: { link: IssuedLink; onClose(): void }): JSX.Element {
  const { t } = useTranslation(['admin']);
  const { link, onClose } = props;
  const [feedback, setFeedback] = useState<string | null>(null);

  async function copy(): Promise<void> {
    try {
      await navigator.clipboard.writeText(link.url);
      setFeedback(t('admin:link.copied'));
    } catch {
      setFeedback(t('admin:link.copyFailed'));
    }
  }

  return (
    <Dialog title={t('admin:link.title', { login: link.login })} onClose={onClose}>
      <p>{t('admin:link.onceHint')}</p>
      <p>
        <label>
          {t('admin:link.url')}
          <input readOnly value={link.url} onFocus={(e) => e.currentTarget.select()} />
        </label>
      </p>
      <p>{t('admin:link.expires', { date: new Date(link.expiresAt).toLocaleString('de-DE') })}</p>
      {feedback !== null && <p role="status">{feedback}</p>}
      <p>
        <button type="button" onClick={() => void copy()}>
          {t('admin:link.copy')}
        </button>{' '}
        <button type="button" onClick={onClose}>
          {t('admin:common.close')}
        </button>
      </p>
    </Dialog>
  );
}

export function UsersPage(): JSX.Element {
  const { t } = useTranslation(['admin', 'token']);
  const errorText = useErrorText();
  const [users, setUsers] = useState<ManagedAccount[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [login, setLogin] = useState('');
  const [displayName, setDisplayName] = useState('');
  const [isAdmin, setIsAdmin] = useState(false);
  const [busy, setBusy] = useState(false);
  const [link, setLink] = useState<IssuedLink | null>(null);

  const [version, setVersion] = useState(0);
  const load = useCallback(() => {
    setVersion((v) => v + 1);
    return Promise.resolve();
  }, []);

  useEffect(() => {
    let active = true;
    apiFetch<ManagedAccount[]>('GET', USERS)
      .then((loaded) => active && setUsers(loaded))
      .catch((e: unknown) => active && setError(errorText(e)));
    return () => {
      active = false;
    };
  }, [version, errorText]);

  /** Führt eine Aktion aus, lädt die Liste neu und zeigt Fehler übersetzt. */
  async function run(action: () => Promise<void>): Promise<boolean> {
    setError(null);
    setBusy(true);
    try {
      await action();
      await load();
      return true;
    } catch (e) {
      setError(errorText(e));
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function create(event: FormEvent): Promise<void> {
    event.preventDefault();
    const ok = await run(async () => {
      await apiFetch('POST', USERS, { login, displayName, isAdmin });
    });
    if (ok) {
      setLogin('');
      setDisplayName('');
      setIsAdmin(false);
    }
  }

  function patch(account: ManagedAccount, body: Record<string, unknown>): Promise<boolean> {
    return run(async () => {
      await apiFetch('PATCH', `${USERS}/${account.id}`, body);
    });
  }

  /** Entsperren: mit Passwort `ACTIVE`, ohne Passwort verlangt der Server `INVITED`. */
  function unlock(account: ManagedAccount): Promise<boolean> {
    return run(async () => {
      try {
        await apiFetch('PATCH', `${USERS}/${account.id}`, { status: 'ACTIVE' });
      } catch (e) {
        if (!(e instanceof ApiError) || e.key !== 'user.invalidTransition') throw e;
        await apiFetch('PATCH', `${USERS}/${account.id}`, { status: 'INVITED' });
      }
    });
  }

  /** Über `run`, damit `busy` einen zweiten Klick sperrt: jeder neue Link macht den vorigen ungültig. */
  function issueLink(account: ManagedAccount): Promise<boolean> {
    return run(async () => {
      const issued = await apiFetch<{ url: string; expiresAt: string }>(
        'POST',
        `${USERS}/${account.id}/password-links`,
      );
      setLink({ login: account.login, url: issued.url, expiresAt: issued.expiresAt });
    });
  }

  const label = (action: string, account: ManagedAccount): string =>
    t('admin:users.forAccount', { action, login: account.login });

  return (
    <section>
      <h2>{t('admin:users.title')}</h2>
      <p>
        <Link to="/konto">{t('admin:common.back')}</Link>
      </p>
      {error !== null && <p role="alert">{error}</p>}
      <form onSubmit={(event) => void create(event)}>
        <h3>{t('admin:users.createTitle')}</h3>
        <p>
          <label>
            {t('admin:users.login')}
            <input
              name="login"
              required
              autoComplete="off"
              value={login}
              onChange={(e) => setLogin(e.target.value)}
            />
          </label>
        </p>
        <p>
          <label>
            {t('admin:users.displayName')}
            <input
              name="displayName"
              required
              autoComplete="off"
              value={displayName}
              onChange={(e) => setDisplayName(e.target.value)}
            />
          </label>
        </p>
        <p>
          <label>
            <input
              type="checkbox"
              checked={isAdmin}
              onChange={(e) => setIsAdmin(e.target.checked)}
            />
            {t('admin:users.isAdmin')}
          </label>
        </p>
        <button type="submit" disabled={busy}>
          {t('admin:users.create')}
        </button>
      </form>
      {users === null ? (
        <p role="status">{t('admin:common.loading')}</p>
      ) : (
        <table aria-label={t('admin:users.listLabel')}>
          <thead>
            <tr>
              <th scope="col">{t('admin:users.login')}</th>
              <th scope="col">{t('admin:users.displayName')}</th>
              <th scope="col">{t('admin:users.status')}</th>
              <th scope="col">{t('admin:users.admin')}</th>
              <th scope="col">{t('admin:users.actions')}</th>
            </tr>
          </thead>
          <tbody>
            {users.map((account) => (
              <tr key={account.id}>
                <td>{account.login}</td>
                <td>{account.displayName}</td>
                <td>
                  {t(
                    `admin:status.${account.status.toLowerCase() as 'invited' | 'active' | 'locked'}`,
                  )}
                </td>
                <td>{account.isAdmin ? t('admin:users.yes') : t('admin:users.no')}</td>
                <td>
                  {account.status === 'LOCKED' ? (
                    <button
                      type="button"
                      disabled={busy}
                      aria-label={label(t('admin:users.unlock'), account)}
                      onClick={() => void unlock(account)}
                    >
                      {t('admin:users.unlock')}
                    </button>
                  ) : (
                    <button
                      type="button"
                      disabled={busy}
                      aria-label={label(t('admin:users.lock'), account)}
                      onClick={() => void patch(account, { status: 'LOCKED' })}
                    >
                      {t('admin:users.lock')}
                    </button>
                  )}{' '}
                  <button
                    type="button"
                    disabled={busy}
                    aria-label={label(
                      account.isAdmin ? t('admin:users.removeAdmin') : t('admin:users.makeAdmin'),
                      account,
                    )}
                    onClick={() => void patch(account, { isAdmin: !account.isAdmin })}
                  >
                    {account.isAdmin ? t('admin:users.removeAdmin') : t('admin:users.makeAdmin')}
                  </button>{' '}
                  {account.status !== 'LOCKED' && (
                    <button
                      type="button"
                      disabled={busy}
                      aria-label={label(t('admin:users.issueLink'), account)}
                      onClick={() => void issueLink(account)}
                    >
                      {t('admin:users.issueLink')}
                    </button>
                  )}{' '}
                  <Link
                    to={`/verwaltung/konten/${account.id}/tokens`}
                    aria-label={label(t('token:page.manage'), account)}
                  >
                    {t('token:page.manage')}
                  </Link>
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {link !== null && <LinkDialog link={link} onClose={() => setLink(null)} />}
    </section>
  );
}
