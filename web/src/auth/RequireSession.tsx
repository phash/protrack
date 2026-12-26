import type { JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Navigate, Outlet, useLocation } from 'react-router';
import { useSession } from './SessionContext';

/** Schützt Unterrouten: ohne Sitzung weiter nach `/anmelden?weiter=<pfad>`; schlug die Prüfung fehl, eine Fehlermeldung. */
export function RequireSession(): JSX.Element {
  const { account, loading, failed } = useSession();
  const { pathname, search, hash, state } = useLocation();
  const { t } = useTranslation(['auth', 'errors']);
  if (loading) return <p role="status">{t('auth:session.loading')}</p>;
  // Ließ sich die Sitzung nicht prüfen, nicht so tun, als sei niemand angemeldet.
  if (failed && account === null) return <p role="alert">{t('errors:client.unknown')}</p>;
  if (account === null) {
    // Der Teil hinter `#` trägt Suchtexte. In `weiter` stünde er nach einem Neuladen in Protokollen.
    const target = `/anmelden?weiter=${encodeURIComponent(pathname + search)}${hash}`;
    return <Navigate to={target} state={state} replace />;
  }
  // Wechselt das Konto, ohne dass die Seite verschwand, gehören ihre Eingaben und Daten jemand anderem: neu aufbauen.
  return <Outlet key={account.id} />;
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
