import { useCallback, useEffect, useState, type FormEvent, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';
import { apiFetch } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import { useAdminAction } from './adminShared';

interface Named {
  id: string;
  key: string;
  name: string;
}

interface Project extends Named {
  timeZone: string;
}

interface PermissionScheme extends Named {
  grants: Record<string, string[]>;
}

interface Catalog {
  projects: Project[];
  roles: Named[];
  groups: Named[];
  permissionSchemes: PermissionScheme[];
  securitySchemes: Named[];
}

const ADMIN = '/api/v1/admin';
const DEFAULT_TIME_ZONE = 'Europe/Berlin';

function loadCatalog(): Promise<Catalog> {
  return Promise.all([
    apiFetch<Project[]>('GET', `${ADMIN}/projects`),
    apiFetch<Named[]>('GET', `${ADMIN}/roles`),
    apiFetch<Named[]>('GET', `${ADMIN}/groups`),
    apiFetch<PermissionScheme[]>('GET', `${ADMIN}/permission-schemes`),
    apiFetch<Named[]>('GET', `${ADMIN}/security-schemes`),
  ]).then(([projects, roles, groups, permissionSchemes, securitySchemes]) => ({
    projects,
    roles,
    groups,
    permissionSchemes,
    securitySchemes,
  }));
}

function ProjectForm(props: {
  catalog: Catalog;
  busy: boolean;
  onCreate(body: Record<string, unknown>): Promise<boolean>;
}): JSX.Element {
  const { t } = useTranslation(['project']);
  const { catalog } = props;
  const [key, setKey] = useState('');
  const [name, setName] = useState('');
  const [timeZone, setTimeZone] = useState(DEFAULT_TIME_ZONE);
  const [permissionChoice, setPermissionChoice] = useState('');
  const [securityChoice, setSecurityChoice] = useState('');
  const [groupId, setGroupId] = useState('');
  const [roleChoice, setRoleChoice] = useState('');

  const permissionSchemeId = permissionChoice || (catalog.permissionSchemes[0]?.id ?? '');
  const securitySchemeId = securityChoice || (catalog.securitySchemes[0]?.id ?? '');
  const scheme = catalog.permissionSchemes.find((s) => s.id === permissionSchemeId);
  // Nur Rollen mit „verwalten“ im Rechteschema können die Projektleitung stellen (project.leadRoleNotAdmin).
  const leadRoles = catalog.roles.filter((r) => scheme?.grants[r.id]?.includes('administer'));
  const roleId =
    roleChoice !== '' && leadRoles.some((r) => r.id === roleChoice)
      ? roleChoice
      : leadRoles.length === 1
        ? (leadRoles[0]?.id ?? '')
        : '';

  function submit(event: FormEvent): void {
    event.preventDefault();
    const lead = groupId !== '' && roleId !== '' ? { groupId, roleId } : undefined;
    void props
      .onCreate({ key, name, timeZone, permissionSchemeId, securitySchemeId, lead })
      .then((ok) => {
        if (!ok) return;
        setKey('');
        setName('');
        setGroupId('');
        setRoleChoice('');
      });
  }

  const select = (
    label: string,
    value: string,
    set: (v: string) => void,
    options: Named[],
    empty?: string,
  ): JSX.Element => (
    <p>
      <label>
        {label}
        <select value={value} onChange={(e) => set(e.target.value)}>
          {empty !== undefined && <option value="">{empty}</option>}
          {options.map((o) => (
            <option key={o.id} value={o.id}>
              {o.name}
            </option>
          ))}
        </select>
      </label>
    </p>
  );

  return (
    <form onSubmit={submit}>
      <h3>{t('project:projects.createTitle')}</h3>
      <p>
        <label>
          {t('project:common.key')}
          <input required autoComplete="off" value={key} onChange={(e) => setKey(e.target.value)} />
        </label>
      </p>
      <p>
        <label>
          {t('project:common.name')}
          <input required value={name} onChange={(e) => setName(e.target.value)} />
        </label>
      </p>
      <p>
        <label>
          {t('project:projects.timeZone')}
          <input required value={timeZone} onChange={(e) => setTimeZone(e.target.value)} />
        </label>
      </p>
      {select(
        t('project:projects.permissionScheme'),
        permissionSchemeId,
        (v) => {
          setPermissionChoice(v);
          setRoleChoice('');
        },
        catalog.permissionSchemes,
      )}
      {select(
        t('project:projects.securityScheme'),
        securitySchemeId,
        setSecurityChoice,
        catalog.securitySchemes,
      )}
      {select(
        t('project:projects.leadGroup'),
        groupId,
        setGroupId,
        catalog.groups,
        t('project:projects.noLead'),
      )}
      {select(
        t('project:projects.leadRole'),
        roleId,
        setRoleChoice,
        leadRoles,
        t('project:projects.noLead'),
      )}
      <button type="submit" disabled={props.busy}>
        {t('project:common.create')}
      </button>
    </form>
  );
}

export function ProjectsAdminPage(): JSX.Element {
  const { t } = useTranslation(['project']);
  const errorText = useErrorText();
  const [catalog, setCatalog] = useState<Catalog | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const { error, busy, run } = useAdminAction();
  const [version, setVersion] = useState(0);
  const reload = useCallback(() => setVersion((v) => v + 1), []);

  useEffect(() => {
    let active = true;
    loadCatalog()
      .then((loaded) => active && setCatalog(loaded))
      .catch((e: unknown) => active && setLoadError(errorText(e)));
    return () => {
      active = false;
    };
  }, [version, errorText]);

  async function create(body: Record<string, unknown>): Promise<boolean> {
    const ok = await run(async () => {
      await apiFetch('POST', `${ADMIN}/projects`, body);
    });
    reload();
    return ok;
  }

  return (
    <section>
      <h2>{t('project:projects.title')}</h2>
      <p>
        <Link to="/konto">{t('project:common.back')}</Link>
      </p>
      {(error ?? loadError) !== null && <p role="alert">{error ?? loadError}</p>}
      {catalog === null ? (
        loadError === null && <p role="status">{t('project:common.loading')}</p>
      ) : (
        <>
          <ProjectForm catalog={catalog} busy={busy} onCreate={create} />
          {catalog.projects.length === 0 ? (
            <p>{t('project:projects.empty')}</p>
          ) : (
            <ul>
              {catalog.projects.map((project) => (
                <li key={project.id}>
                  {project.name} <small>({project.key})</small>{' '}
                  <Link
                    to={`/projekte/${encodeURIComponent(project.key)}/einstellungen`}
                    aria-label={t('project:common.forName', {
                      action: t('project:projects.settings'),
                      name: project.name,
                    })}
                  >
                    {t('project:projects.settings')}
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </>
      )}
    </section>
  );
}
