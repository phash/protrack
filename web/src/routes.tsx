import type { JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link, Outlet, Route, Routes } from 'react-router';
import { App } from './App';
import { RequireAdmin, RequireSession } from './auth/RequireSession';
import { SessionProvider } from './auth/SessionContext';
import { GanttSpikePage } from './gantt/GanttSpikePage';
import { AccountPage } from './pages/AccountPage';
import { LoginPage } from './pages/LoginPage';
import { SetPasswordPage } from './pages/SetPasswordPage';

/** Rahmen der Seiten mit Sitzung; die Gantt-Spike-Seite unter `/` kommt ohne ihn und ohne API-Aufruf aus. */
function SessionLayout(): JSX.Element {
  return (
    <SessionProvider>
      <App>
        <Outlet />
      </App>
    </SessionProvider>
  );
}

/** Platzhalter, bis S1-1b die Verwaltungsseiten liefert. */
function AdminAreaPage(props: { area: 'accountsTitle' | 'groupsTitle' }): JSX.Element {
  const { t } = useTranslation(['auth']);
  return (
    <section>
      <h2>{t(`auth:admin.${props.area}`)}</h2>
      <Link to="/konto">{t('auth:admin.back')}</Link>
    </section>
  );
}

export function AppRoutes(): JSX.Element {
  return (
    <Routes>
      <Route
        path="/"
        element={
          <App>
            <GanttSpikePage />
          </App>
        }
      />
      <Route element={<SessionLayout />}>
        <Route path="/anmelden" element={<LoginPage />} />
        <Route path="/passwort-setzen/:token" element={<SetPasswordPage />} />
        <Route element={<RequireSession />}>
          <Route path="/konto" element={<AccountPage />} />
          <Route element={<RequireAdmin />}>
            <Route path="/verwaltung/konten" element={<AdminAreaPage area="accountsTitle" />} />
            <Route path="/verwaltung/gruppen" element={<AdminAreaPage area="groupsTitle" />} />
          </Route>
        </Route>
      </Route>
    </Routes>
  );
}
