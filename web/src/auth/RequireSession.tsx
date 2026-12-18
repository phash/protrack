import type { JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Navigate, Outlet, useLocation } from 'react-router';
import { useSession } from './SessionContext';

/** Schützt Unterrouten: ohne Sitzung weiter nach `/anmelden?weiter=<pfad>`; schlug die Prüfung fehl, eine Fehlermeldung. */
export function RequireSession(): JSX.Element {
  const { account, loading, failed } = useSession();
  const { pathname, search } = useLocation();
  const { t } = useTranslation(['auth', 'errors']);
  if (loading) return <p role="status">{t('auth:session.loading')}</p>;
  // Ließ sich die Sitzung nicht prüfen, nicht so tun, als sei niemand angemeldet.
  if (failed && account === null) return <p role="alert">{t('errors:client.unknown')}</p>;
  if (account === null) {
    return <Navigate to={`/anmelden?weiter=${encodeURIComponent(pathname + search)}`} replace />;
  }
  return <Outlet />;
}

/** Nur für Administratoren; sonst die Seite „Kein Zugriff“. Gehört unter [RequireSession]. */
export function RequireAdmin(): JSX.Element {
  const { account } = useSession();
  const { t } = useTranslation(['auth']);
  if (account?.isAdmin !== true) {
    return (
      <section>
        <h2>{t('auth:admin.forbiddenTitle')}</h2>
        <p>{t('auth:admin.forbiddenText')}</p>
      </section>
    );
  }
  return <Outlet />;
}
