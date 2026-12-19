import { useCallback, useEffect, useState, type FormEvent, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';
import { apiFetch } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import { Dialog } from '../../components/Dialog';
import { useAdminAction } from './adminShared';

interface Named {
  id: string;
  key: string;
  name: string;
}

interface Project extends Named {
  timeZone: string;
  permissionSchemeId: string;
  securitySchemeId: string;
}

interface Level extends Named {
  rank: number;
}

interface SecurityScheme extends Named {
  levels: Level[];
}

interface PermissionScheme extends Named {
  grants: Record<string, string[]>;
}

interface Catalog {
  projects: Project[];
  roles: Named[];
  groups: Named[];
  permissionSchemes: PermissionScheme[];
  securitySchemes: SecurityScheme[];
}

const ADMIN = '/api/v1/admin';
const DEFAULT_TIME_ZONE = 'Europe/Berlin';

function loadCatalog(): Promise<Catalog> {
  return Promise.all([
    apiFetch<Project[]>('GET', `${ADMIN}/projects`),
    apiFetch<Named[]>('GET', `${ADMIN}/roles`),
    apiFetch<Named[]>('GET', `${ADMIN}/groups`),
    apiFetch<PermissionScheme[]>('GET', `${ADMIN}/permission-schemes`),
    apiFetch<SecurityScheme[]>('GET', `${ADMIN}/security-schemes`),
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

interface Changes {
  name: string;
  timeZone: string;
  permissionSchemeId: string;
  securitySchemeId: string;
  defaultLevelId: string;
}

/** Bearbeiten eines Projekts; der Schlüssel bleibt unveränderlich (nur angezeigt). */
function EditDialog(props: {
  project: Project;
  catalog: Catalog;
  onSave(changes: Changes): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['project']);
  const { project, catalog } = props;
  const [name, setName] = useState(project.name);
  const [timeZone, setTimeZone] = useState(project.timeZone);
  const [permissionSchemeId, setPermissionSchemeId] = useState(project.permissionSchemeId);
  const [securitySchemeId, setSecuritySchemeId] = useState(project.securitySchemeId);
  const [levelChoice, setLevelChoice] = useState('');
  const schemeChanged = securitySchemeId !== project.securitySchemeId;
  const levels = catalog.securitySchemes.find((s) => s.id === securitySchemeId)?.levels ?? [];
  const defaultLevelId =
    levelChoice !== '' && levels.some((l) => l.id === levelChoice)
      ? levelChoice
      : (levels[0]?.id ?? '');
  const select = (
    label: string,
    value: string,
    set: (v: string) => void,
    options: Named[],
  ): JSX.Element => (
    <p>
      <label>
        {label}
        <select value={value} onChange={(e) => set(e.target.value)}>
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
    <Dialog title={t('project:projects.editTitle')} onClose={props.onClose}>
      <form
        onSubmit={(event) => {
          event.preventDefault();
          props.onSave({ name, timeZone, permissionSchemeId, securitySchemeId, defaultLevelId });
        }}
      >
        <p>
          <label>
            {t('project:common.key')}
            <input disabled value={project.key} readOnly />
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
          setPermissionSchemeId,
          catalog.permissionSchemes,
        )}
        {select(
          t('project:projects.securityScheme'),
          securitySchemeId,
          (v) => {
            setSecuritySchemeId(v);
            setLevelChoice('');
          },
          catalog.securitySchemes,
        )}
        {schemeChanged &&
          select(t('project:projects.newDefaultLevel'), defaultLevelId, setLevelChoice, levels)}
        <button type="submit">{t('project:common.save')}</button>{' '}
        <button type="button" onClick={props.onClose}>
          {t('project:common.cancel')}
        </button>
      </form>
    </Dialog>
  );
}

export function ProjectsAdminPage(): JSX.Element {
  const { t } = useTranslation(['project']);
  const errorText = useErrorText();
  const [catalog, setCatalog] = useState<Catalog | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const { error, busy, run } = useAdminAction();
  const [editing, setEditing] = useState<Project | null>(null);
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

  async function update(project: Project, c: Changes): Promise<void> {
    const path = `${ADMIN}/projects/${encodeURIComponent(project.key)}`;
    await run(async () => {
      if (c.name !== project.name || c.timeZone !== project.timeZone) {
        await apiFetch('PATCH', path, { name: c.name, timeZone: c.timeZone });
      }
      if (c.permissionSchemeId !== project.permissionSchemeId) {
        await apiFetch('PUT', `${path}/permission-scheme`, { schemeId: c.permissionSchemeId });
      }
      if (c.securitySchemeId !== project.securitySchemeId) {
        await apiFetch('PUT', `${path}/security-scheme`, {
          schemeId: c.securitySchemeId,
          defaultLevelId: c.defaultLevelId,
        });
      }
    });
    reload();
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
                  </Link>{' '}
                  <button
                    type="button"
                    aria-label={t('project:common.forName', {
                      action: t('project:projects.edit'),
                      name: project.name,
                    })}
                    onClick={() => setEditing(project)}
                  >
                    {t('project:projects.edit')}
                  </button>
                </li>
              ))}
            </ul>
          )}
          {editing !== null && (
            <EditDialog
              project={editing}
              catalog={catalog}
              onClose={() => setEditing(null)}
              onSave={(changes) => {
                const target = editing;
                setEditing(null);
                void update(target, changes);
              }}
            />
          )}
        </>
      )}
    </section>
  );
}
