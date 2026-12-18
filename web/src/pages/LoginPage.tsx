import { useState, type FormEvent, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Navigate, useSearchParams } from 'react-router';
import { useErrorText } from '../api/errorText';
import { useSession } from '../auth/SessionContext';

/** Nur Pfade der eigenen Anwendung als Ziel zulassen (kein `//host`, kein `https://…`). */
function safeTarget(raw: string | null): string {
  return raw !== null && /^\/(?![/\\])/.test(raw) ? raw : '/konto';
}

export function LoginPage(): JSX.Element {
  const { t } = useTranslation(['auth']);
  const errorText = useErrorText();
  const { account, loading, login } = useSession();
  const [params] = useSearchParams();
  const [name, setName] = useState('');
  const [password, setPassword] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  if (loading) return <p role="status">{t('auth:session.loading')}</p>;
  if (account !== null) return <Navigate to={safeTarget(params.get('weiter'))} replace />;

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
