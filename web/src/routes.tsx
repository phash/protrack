import type { JSX } from 'react';
import { Outlet, Route, Routes } from 'react-router';
import { App } from './App';
import { RequireAdmin, RequireSession } from './auth/RequireSession';
import { SessionProvider } from './auth/SessionContext';
import { GanttSpikePage } from './gantt/GanttSpikePage';
import { AccountPage } from './pages/AccountPage';
import { FieldsPage } from './pages/admin/FieldsPage';
import { GroupsPage } from './pages/admin/GroupsPage';
import { ProjectsAdminPage } from './pages/admin/ProjectsAdminPage';
import { PermissionSchemesPage } from './pages/admin/PermissionSchemesPage';
import { RolesPage } from './pages/admin/RolesPage';
import { SecuritySchemesPage } from './pages/admin/SecuritySchemesPage';
import { UsersPage } from './pages/admin/UsersPage';
import { WorkflowsPage } from './pages/admin/WorkflowsPage';
import { WorkItemTypesPage } from './pages/admin/WorkItemTypesPage';
import { LoginPage } from './pages/LoginPage';
import { ProjectSettingsPage } from './pages/ProjectSettingsPage';
import { ProjectsPage } from './pages/ProjectsPage';
import { SearchPage } from './pages/search/SearchPage';
import { SetPasswordPage } from './pages/SetPasswordPage';
import { TokensPage } from './pages/tokens/TokensPage';
import { UserTokensPage } from './pages/tokens/UserTokensPage';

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
          <Route path="/konto/tokens" element={<TokensPage />} />
          <Route path="/projekte" element={<ProjectsPage />} />
          <Route path="/projekte/:key/suche" element={<SearchPage />} />
          <Route path="/suche" element={<SearchPage />} />
          <Route path="/projekte/:key/einstellungen" element={<ProjectSettingsPage />} />
          <Route element={<RequireAdmin />}>
            <Route path="/verwaltung/konten" element={<UsersPage />} />
            <Route path="/verwaltung/konten/:id/tokens" element={<UserTokensPage />} />
            <Route path="/verwaltung/gruppen" element={<GroupsPage />} />
            <Route path="/verwaltung/rollen" element={<RolesPage />} />
            <Route path="/verwaltung/rechteschemata" element={<PermissionSchemesPage />} />
            <Route path="/verwaltung/sichtbarkeitsschemata" element={<SecuritySchemesPage />} />
            <Route path="/verwaltung/typen" element={<WorkItemTypesPage />} />
            <Route path="/verwaltung/felder" element={<FieldsPage />} />
            <Route path="/verwaltung/workflows" element={<WorkflowsPage />} />
            <Route path="/verwaltung/projekte" element={<ProjectsAdminPage />} />
          </Route>
        </Route>
      </Route>
    </Routes>
  );
}
