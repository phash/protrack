import { useEffect, useState, type FormEvent, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link, useParams } from 'react-router';
import { apiFetch } from '../api/client';
import { useErrorText } from '../api/errorText';

interface LinkInfo {
  login: string;
  purpose: 'INVITE' | 'RESET';
}

type LinkState =
  | { phase: 'checking' }
  | { phase: 'open'; info: LinkInfo }
  | { phase: 'done' }
  | { phase: 'invalid'; message: string };

export function SetPasswordPage(): JSX.Element {
  const { t } = useTranslation(['auth']);
  const errorText = useErrorText();
  const { token = '' } = useParams();
  const [state, setState] = useState<LinkState>({ phase: 'checking' });
  const [password, setPassword] = useState('');
  const [confirmation, setConfirmation] = useState('');
  const [submitting, setSubmitting] = useState(false);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    apiFetch<LinkInfo>('GET', `/api/v1/password-links/${encodeURIComponent(token)}`)
      .then((info) => active && setState({ phase: 'open', info }))
      .catch((e: unknown) => active && setState({ phase: 'invalid', message: errorText(e) }));
    return () => {
      active = false;
    };
  }, [token, errorText]);

  async function submit(event: FormEvent): Promise<void> {
    event.preventDefault();
    setError(null);
    if (password !== confirmation) {
      setError(t('auth:setPassword.mismatch'));
      return;
    }
    setSubmitting(true);
    try {
      await apiFetch<void>('POST', `/api/v1/password-links/${encodeURIComponent(token)}`, {
        password,
      });
      setState({ phase: 'done' });
    } catch (e) {
      setError(errorText(e));
      setSubmitting(false);
    }
  }

  return (
    <section>
      <h2>{t('auth:setPassword.title')}</h2>
      {state.phase === 'checking' && <p role="status">{t('auth:setPassword.loading')}</p>}
      {state.phase === 'invalid' && <p role="alert">{state.message}</p>}
      {state.phase === 'done' && (
        <>
          <p role="status">{t('auth:setPassword.done')}</p>
          <Link to="/anmelden">{t('auth:setPassword.toLogin')}</Link>
        </>
      )}
      {state.phase === 'open' && (
        <form onSubmit={(event) => void submit(event)}>
          <p>
            {t('auth:setPassword.forLogin')}: <strong>{state.info.login}</strong>
          </p>
          <p>
            <label>
              {t('auth:setPassword.newPassword')}
              <input
                name="password"
                type="password"
                autoComplete="new-password"
                required
                value={password}
                onChange={(e) => setPassword(e.target.value)}
              />
            </label>
          </p>
          <p>
            <label>
              {t('auth:setPassword.confirmPassword')}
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
          {error !== null && <p role="alert">{error}</p>}
          <button type="submit" disabled={submitting}>
            {submitting ? t('auth:setPassword.submitting') : t('auth:setPassword.submit')}
          </button>
        </form>
      )}
    </section>
  );
}
