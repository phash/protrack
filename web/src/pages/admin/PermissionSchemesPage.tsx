import { useCallback, useEffect, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';
import { apiFetch } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import { ConfirmDialog, KeyNameForm, NameDialog, useAdminAction } from './adminShared';

interface Role {
  id: string;
  key: string;
  name: string;
}

type AgentLimit = 'off' | 'read' | 'read_write';

interface PermissionScheme {
  id: string;
  key: string;
  name: string;
  agentLimitDefault: AgentLimit;
  grants: Record<string, string[]>;
}

/** Die 13 Aktionen in der Reihenfolge des Servers; `label` ist der Schlüssel im Katalog `project:actions`. */
const ACTIONS = [
  { key: 'view', label: 'view' },
  { key: 'create', label: 'create' },
  { key: 'edit', label: 'edit' },
  { key: 'transition', label: 'transition' },
  { key: 'approve', label: 'approve' },
  { key: 'plan', label: 'plan' },
  { key: 'set_baseline', label: 'setBaseline' },
  { key: 'close_version', label: 'closeVersion' },
  { key: 'publish_release', label: 'publishRelease' },
  { key: 'deploy_workflow', label: 'deployWorkflow' },
  { key: 'start_migration', label: 'startMigration' },
  { key: 'approve_plugin', label: 'approvePlugin' },
  { key: 'administer', label: 'administer' },
] as const;

const LIMITS = [
  { value: 'off', label: 'off' },
  { value: 'read', label: 'read' },
  { value: 'read_write', label: 'readWrite' },
] as const;

const SCHEMES = '/api/v1/admin/permission-schemes';

function SchemeCard(props: {
  scheme: PermissionScheme;
  roles: Role[];
  busy: boolean;
  onRename(): void;
  onDelete(): void;
  onLimit(mode: AgentLimit): void;
  onGrants(roleId: string, actions: string[]): void;
}): JSX.Element {
  const { t } = useTranslation(['project']);
  const { scheme, roles } = props;
  const forScheme = (action: string): string =>
    t('project:common.forName', { action, name: scheme.name });

  function toggle(role: Role, action: string, on: boolean): void {
    const current = scheme.grants[role.id] ?? [];
    const next = ACTIONS.map((a) => a.key).filter((key) =>
      key === action ? on : current.includes(key),
    );
    props.onGrants(role.id, next);
  }

  return (
    <li>
      <h3>
        {scheme.name} <small>({scheme.key})</small>
      </h3>
      <p>
        <button
          type="button"
          aria-label={forScheme(t('project:common.rename'))}
          onClick={props.onRename}
        >
          {t('project:common.rename')}
        </button>{' '}
        <button
          type="button"
          aria-label={forScheme(t('project:common.delete'))}
          onClick={props.onDelete}
        >
          {t('project:common.delete')}
        </button>
      </p>
      <p>
        <label>
          {t('project:permissionSchemes.agentLimit', { name: scheme.name })}
          <select
            value={scheme.agentLimitDefault}
            disabled={props.busy}
            onChange={(e) => props.onLimit(e.target.value as AgentLimit)}
          >
            {LIMITS.map((limit) => (
              <option key={limit.value} value={limit.value}>
                {t(`project:agentLimit.${limit.label}`)}
              </option>
            ))}
          </select>
        </label>
      </p>
      {roles.length === 0 ? (
        <p>{t('project:permissionSchemes.noRoles')}</p>
      ) : (
        <table>
          <caption>{t('project:permissionSchemes.matrix', { name: scheme.name })}</caption>
          <thead>
            <tr>
              <th scope="col">{t('project:permissionSchemes.role')}</th>
              {ACTIONS.map((a) => (
                <th key={a.key} scope="col">
                  {t(`project:actions.${a.label}`)}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {roles.map((role) => (
              <tr key={role.id}>
                <th scope="row">{role.name}</th>
                {ACTIONS.map((a) => (
                  <td key={a.key}>
                    <input
                      type="checkbox"
                      disabled={props.busy}
                      checked={(scheme.grants[role.id] ?? []).includes(a.key)}
                      aria-label={t('project:permissionSchemes.cell', {
                        action: t(`project:actions.${a.label}`),
                        role: role.name,
                        scheme: scheme.name,
                      })}
                      onChange={(e) => toggle(role, a.key, e.target.checked)}
                    />
                  </td>
                ))}
              </tr>
            ))}
          </tbody>
        </table>
      )}
    </li>
  );
}

export function PermissionSchemesPage(): JSX.Element {
  const { t } = useTranslation(['project']);
  const errorText = useErrorText();
  const [schemes, setSchemes] = useState<PermissionScheme[] | null>(null);
  const [roles, setRoles] = useState<Role[]>([]);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [renaming, setRenaming] = useState<PermissionScheme | null>(null);
  const [deleting, setDeleting] = useState<PermissionScheme | null>(null);
  const { error, busy, run } = useAdminAction();
  const [version, setVersion] = useState(0);
  const reload = useCallback(() => setVersion((v) => v + 1), []);

  useEffect(() => {
    let active = true;
    Promise.all([
      apiFetch<PermissionScheme[]>('GET', SCHEMES),
      apiFetch<Role[]>('GET', '/api/v1/admin/roles'),
    ])
      .then(([loadedSchemes, loadedRoles]) => {
        if (!active) return;
        setSchemes(loadedSchemes);
        setRoles(loadedRoles);
      })
      .catch((e: unknown) => active && setLoadError(errorText(e)));
    return () => {
      active = false;
    };
  }, [version, errorText]);

  async function change(action: () => Promise<void>): Promise<boolean> {
    const ok = await run(action);
    reload();
    return ok;
  }

  return (
    <section>
      <h2>{t('project:permissionSchemes.title')}</h2>
      <p>
        <Link to="/konto">{t('project:common.back')}</Link>
      </p>
      {(error ?? loadError) !== null && <p role="alert">{error ?? loadError}</p>}
      <KeyNameForm
        title={t('project:permissionSchemes.createTitle')}
        busy={busy}
        onCreate={({ key, name }) =>
          change(async () => {
            await apiFetch('POST', SCHEMES, { key, name });
          })
        }
      />
      {schemes === null ? (
        <p role="status">{t('project:common.loading')}</p>
      ) : schemes.length === 0 ? (
        <p>{t('project:permissionSchemes.empty')}</p>
      ) : (
        <ul>
          {schemes.map((scheme) => (
            <SchemeCard
              key={scheme.id}
              scheme={scheme}
              roles={roles}
              busy={busy}
              onRename={() => setRenaming(scheme)}
              onDelete={() => setDeleting(scheme)}
              onLimit={(mode) =>
                void change(async () => {
                  await apiFetch('PATCH', `${SCHEMES}/${scheme.id}`, { agentLimitDefault: mode });
                })
              }
              onGrants={(roleId, actions) =>
                void change(async () => {
                  await apiFetch('PUT', `${SCHEMES}/${scheme.id}/grants/${roleId}`, { actions });
                })
              }
            />
          ))}
        </ul>
      )}
      {renaming !== null && (
        <NameDialog
          title={t('project:permissionSchemes.renameTitle')}
          initial={renaming.name}
          onClose={() => setRenaming(null)}
          onSave={(name) => {
            const target = renaming;
            setRenaming(null);
            void change(async () => {
              await apiFetch('PATCH', `${SCHEMES}/${target.id}`, { name });
            });
          }}
        />
      )}
      {deleting !== null && (
        <ConfirmDialog
          title={t('project:permissionSchemes.deleteTitle')}
          text={t('project:permissionSchemes.deleteText', { name: deleting.name })}
          onClose={() => setDeleting(null)}
          onConfirm={() => {
            const target = deleting;
            setDeleting(null);
            void change(async () => {
              await apiFetch('DELETE', `${SCHEMES}/${target.id}`);
            });
          }}
        />
      )}
    </section>
  );
}
