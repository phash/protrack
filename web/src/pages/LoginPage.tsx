import { useState, type FormEvent, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Navigate, useLocation, useSearchParams } from 'react-router';
import { useErrorText } from '../api/errorText';
import { useSession } from '../auth/SessionContext';

/**
 * Nur Pfade der eigenen Anwendung als Ziel zulassen: kein `//host`, kein `https://…`, keine Steuerzeichen
 * (Browser entfernen Tab und Zeilenumbruch beim Auflösen) und kein Ziel, das auf einen anderen Ursprung auflöst.
 */
function safeTarget(raw: string | null): string {
  const fallback = '/konto';
  if (raw === null || !/^\/(?![/\\])/.test(raw)) return fallback;
  // eslint-disable-next-line no-control-regex
  if (/[\u0000-\u001f\u007f]/.test(raw)) return fallback;
  try {
    return new URL(raw, window.location.origin).origin === window.location.origin ? raw : fallback;
  } catch {
    return fallback;
  }
}

export function LoginPage(): JSX.Element {
  const { t } = useTranslation(['auth']);
  const errorText = useErrorText();
  const { account, loading, login } = useSession();
  const [params] = useSearchParams();
  const { hash, state } = useLocation();
  const [name, setName] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  if (loading) return <p role="status">{t('auth:session.loading')}</p>;
  if (account !== null) {
    const target = safeTarget(params.get('weiter'));
    return <Navigate to={target.includes('#') ? target : target + hash} state={state} replace />;
  }

  async function submit(event: FormEvent): Promise<void> {
    event.preventDefault();
    setSubmitting(true);
    setError(null);
    try {
      await login(name, password);
    } catch (e) {
      setError(errorText(e));
      setSubmitting(false);
    }
  }

  return (
    <section>
      <h2>{t('auth:login.title')}</h2>
      <form onSubmit={(event) => void submit(event)}>
        <p>
          <label>
            {t('auth:login.login')}
            <input
              name="login"
              autoComplete="username"
              required
              value={name}
              onChange={(e) => setName(e.target.value)}
            />
          </label>
        </p>
        <p>
          <label>
            {t('auth:login.password')}
            <input
              name="password"
              type="password"
              autoComplete="current-password"
              required
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
          </label>
        </p>
        {error !== null && <p role="alert">{error}</p>}
        <button type="submit" disabled={submitting}>
          {submitting ? t('auth:login.submitting') : t('auth:login.submit')}
        </button>
      </form>
    </section>
  );
}
