import { useCallback, useEffect, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link, useParams } from 'react-router';
import { apiFetch } from '../api/client';
import { useErrorText } from '../api/errorText';
import { useAdminAction } from './admin/adminShared';
import { FieldManager } from './fields/FieldManager';
import { ProjectTokens } from './tokens/ProjectTokens';
import { WorkflowManager } from './workflows/WorkflowManager';
import { TypeManager } from './workItemTypes/TypeManager';
import { AGENT_LIMIT_MODES, AGENT_SELECTABLE_ACTIONS, type AgentLimitMode } from './agentLimit';

interface Named {
  id: string;
  key: string;
  name: string;
}

interface Level extends Named {
  rank: number;
}

interface Project {
  key: string;
  name: string;
  defaultLevelId: string;
  canAdminister: boolean;
  canDeployWorkflows: boolean;
}

interface Membership {
  roleId: string;
  groupId: string;
}

interface AgentLimit {
  mode: AgentLimitMode;
  actions: string[] | null;
}

interface Settings {
  levels: Level[];
  roles: Named[];
  groups: Named[];
  members: Membership[];
  limit: AgentLimit;
}

function loadSettings(base: string): Promise<Settings> {
  return Promise.all([
    apiFetch<Level[]>('GET', `${base}/security-levels`),
    apiFetch<Named[]>('GET', `${base}/roles`),
    apiFetch<Named[]>('GET', `${base}/groups`),
    apiFetch<Membership[]>('GET', `${base}/members`),
    apiFetch<AgentLimit>('GET', `${base}/agent-limit`),
  ]).then(([levels, roles, groups, members, limit]) => ({
    levels,
    roles,
    groups,
    members,
    limit,
  }));
}

function DefaultLevelForm(props: {
  levels: Level[];
  current: string;
  busy: boolean;
  onSave(levelId: string): void;
}): JSX.Element {
  const { t } = useTranslation(['project']);
  const [levelId, setLevelId] = useState(props.current);
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        props.onSave(levelId);
      }}
    >
      <h3>{t('project:settings.defaultLevelTitle')}</h3>
      <p>
        <label>
          {t('project:settings.defaultLevel')}
          <select value={levelId} onChange={(e) => setLevelId(e.target.value)}>
            {props.levels.map((level) => (
              <option key={level.id} value={level.id}>
                {level.name}
              </option>
            ))}
          </select>
        </label>
      </p>
      <button type="submit" disabled={props.busy}>
        {t('project:settings.saveDefaultLevel')}
      </button>
    </form>
  );
}

function MembersSection(props: {
  settings: Settings;
  busy: boolean;
  onAdd(member: Membership): void;
  onRemove(member: Membership): void;
}): JSX.Element {
  const { t } = useTranslation(['project']);
  const { settings } = props;
  const [groupId, setGroupId] = useState('');
  const [roleId, setRoleId] = useState('');
  const nameOf = (list: Named[], id: string): string => list.find((x) => x.id === id)?.name ?? id;
  return (
    <section>
      <h3>{t('project:settings.membersTitle')}</h3>
      {settings.members.length === 0 ? (
        <p>{t('project:settings.noMembers')}</p>
      ) : (
        <ul>
          {settings.members.map((m) => {
            const label = `${nameOf(settings.groups, m.groupId)} – ${nameOf(settings.roles, m.roleId)}`;
            return (
              <li key={`${m.groupId}/${m.roleId}`}>
                <span>{label}</span>{' '}
                <button
                  type="button"
                  disabled={props.busy}
                  aria-label={t('project:common.forName', {
                    action: t('project:settings.remove'),
                    name: label,
                  })}
                  onClick={() => props.onRemove(m)}
                >
                  {t('project:settings.remove')}
                </button>
              </li>
            );
          })}
        </ul>
      )}
      <form
        onSubmit={(event) => {
          event.preventDefault();
          props.onAdd({ roleId, groupId });
        }}
      >
        <p>
          <label>
            {t('project:settings.group')}
            <select required value={groupId} onChange={(e) => setGroupId(e.target.value)}>
              <option value="">{t('project:settings.choose')}</option>
              {settings.groups.map((g) => (
                <option key={g.id} value={g.id}>
                  {g.name}
                </option>
              ))}
            </select>
          </label>
        </p>
        <p>
          <label>
            {t('project:settings.role')}
            <select required value={roleId} onChange={(e) => setRoleId(e.target.value)}>
              <option value="">{t('project:settings.choose')}</option>
              {settings.roles.map((r) => (
                <option key={r.id} value={r.id}>
                  {r.name}
                </option>
              ))}
            </select>
          </label>
        </p>
        <button type="submit" disabled={props.busy}>
          {t('project:settings.add')}
        </button>
      </form>
    </section>
  );
}

function AgentLimitSection(props: {
  limit: AgentLimit;
  busy: boolean;
  onSave(limit: AgentLimit): void;
}): JSX.Element {
  const { t } = useTranslation(['project']);
  const [mode, setMode] = useState<AgentLimitMode>(props.limit.mode);
  // actions null heißt „alle wählbaren Aktionen“.
  const [selected, setSelected] = useState<Set<string>>(
    () => new Set(props.limit.actions ?? AGENT_SELECTABLE_ACTIONS.map((a) => a.key)),
  );
  function toggle(key: string): void {
    const next = new Set(selected);
    if (!next.delete(key)) next.add(key);
    setSelected(next);
  }
  function save(): void {
    // Nie eine leere Liste senden: alle sieben gewählt heißt „keine Einschränkung“ (actions null).
    if (mode === 'read_write' && selected.size === 0) return;
    const restricted = mode === 'read_write' && selected.size < AGENT_SELECTABLE_ACTIONS.length;
    props.onSave({
      mode,
      actions: restricted
        ? AGENT_SELECTABLE_ACTIONS.filter((a) => selected.has(a.key)).map((a) => a.key)
        : null,
    });
  }
  return (
    <form
      onSubmit={(event) => {
        event.preventDefault();
        save();
      }}
    >
      <h3>{t('project:settings.agentLimitTitle')}</h3>
      <p>
        <label>
          {t('project:settings.agentMode')}
          <select value={mode} onChange={(e) => setMode(e.target.value as AgentLimitMode)}>
            {AGENT_LIMIT_MODES.map((m) => (
              <option key={m.value} value={m.value}>
                {t(`project:agentLimit.${m.label}`)}
              </option>
            ))}
          </select>
        </label>
      </p>
      {mode === 'read_write' && (
        <fieldset>
          <legend>{t('project:settings.agentActions')}</legend>
          {AGENT_SELECTABLE_ACTIONS.map((action) => (
            <p key={action.key}>
              <label>
                <input
                  type="checkbox"
                  checked={selected.has(action.key)}
                  onChange={() => toggle(action.key)}
                />
                {t(`project:actions.${action.label}`)}
              </label>
            </p>
          ))}
        </fieldset>
      )}
      {mode === 'read_write' && selected.size === 0 && (
        <p>{t('project:settings.agentActionsEmpty')}</p>
      )}
      <button type="submit" disabled={props.busy || (mode === 'read_write' && selected.size === 0)}>
        {t('project:settings.saveAgentLimit')}
      </button>
    </form>
  );
}

/** Einstellungen eines Projekts für Projektverwalter; wer nur Workflows ausrollen darf, sieht nur diese. Nutzt nur `/api/v1/projects/{key}/…`, nie Admin-Pfade. */
export function ProjectSettingsPage(): JSX.Element {
  const { key = '' } = useParams();
  // `key` setzt beim Wechsel des Projekts den gesamten Zustand zurück.
  return <ProjectSettings key={key} projectKey={key} />;
}

function ProjectSettings(props: { projectKey: string }): JSX.Element {
  const { t } = useTranslation(['project', 'errors', 'workitem']);
  const errorText = useErrorText();
  const key = props.projectKey;
  const base = `/api/v1/projects/${encodeURIComponent(key)}`;
  const [project, setProject] = useState<Project | null>(null);
  const [settings, setSettings] = useState<Settings | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const { error, busy, run } = useAdminAction();
  const [saved, setSaved] = useState(false);
  const [typesVersion, setTypesVersion] = useState(0);
  const [membersVersion, setMembersVersion] = useState(0);

  useEffect(() => {
    let active = true;
    apiFetch<Project>('GET', base)
      .then(async (loaded) => {
        if (!active) return;
        setProject(loaded);
        if (loaded.canAdminister) {
          const all = await loadSettings(base);
          if (active) setSettings(all);
        }
      })
      .catch((e: unknown) => active && setLoadError(errorText(e)));
    return () => {
      active = false;
    };
  }, [base, errorText]);

  /** Mit den Mitgliedern ändern sich auch die eigenen Rechte, im Grenzfall bis zum Verlust von „Verwalten“. */
  const reloadMembers = useCallback(async () => {
    const loaded = await apiFetch<Project>('GET', base);
    setProject(loaded);
    setMembersVersion((v) => v + 1);
    if (!loaded.canAdminister) return;
    const members = await apiFetch<Membership[]>('GET', `${base}/members`);
    setSettings((s) => (s === null ? s : { ...s, members }));
  }, [base]);

  async function change(action: () => Promise<void>): Promise<void> {
    setSaved(false);
    setSaved(await run(action));
  }

  return (
    <section>
      <h2>
        {project === null
          ? t('project:settings.title')
          : t('project:settings.titleFor', { name: project.name })}
      </h2>
      <p>
        <Link to="/projekte">{t('project:settings.backToProjects')}</Link>
      </p>
      {(error ?? loadError) !== null && <p role="alert">{error ?? loadError}</p>}
      {project === null ? (
        loadError === null && <p role="status">{t('project:common.loading')}</p>
      ) : !project.canAdminister ? (
        project.canDeployWorkflows ? (
          <WorkflowManager scope={{ projectKey: key }} mayChange />
        ) : (
          <p>{t('errors:auth.forbidden')}</p>
        )
      ) : settings === null ? (
        loadError === null && <p role="status">{t('project:common.loading')}</p>
      ) : (
        <>
          {saved && <p role="status">{t('project:settings.saved')}</p>}
          <DefaultLevelForm
            levels={settings.levels}
            current={project.defaultLevelId}
            busy={busy}
            onSave={(levelId) =>
              void change(async () => {
                await apiFetch('PUT', `${base}/default-level`, { levelId });
              })
            }
          />
          <MembersSection
            settings={settings}
            busy={busy}
            onAdd={(member) =>
              void change(async () => {
                await apiFetch('POST', `${base}/members`, member);
                await reloadMembers();
              })
            }
            onRemove={(member) =>
              void change(async () => {
                await apiFetch(
                  'DELETE',
                  `${base}/members?roleId=${encodeURIComponent(member.roleId)}&groupId=${encodeURIComponent(member.groupId)}`,
                );
                await reloadMembers();
              })
            }
          />
          <AgentLimitSection
            limit={settings.limit}
            busy={busy}
            onSave={(limit) =>
              void change(async () => {
                await apiFetch('PUT', `${base}/agent-limit`, limit);
              })
            }
          />
          <ProjectTokens projectKey={key} />
          <section>
            <h3>{t('workitem:types.title')}</h3>
            <TypeManager
              scope={{ projectKey: key }}
              onChanged={() => setTypesVersion((v) => v + 1)}
            />
          </section>
          <section>
            <h3>{t('workitem:fields.title')}</h3>
            <FieldManager scope={{ projectKey: key }} typesVersion={typesVersion} />
          </section>
          <WorkflowManager
            // Lädt mit den neuen Rechten von vorn.
            key={membersVersion}
            scope={{ projectKey: key }}
            mayChange={project.canDeployWorkflows}
            typesVersion={typesVersion}
          />
        </>
      )}
    </section>
  );
}
