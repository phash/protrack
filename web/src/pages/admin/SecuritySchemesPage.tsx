import { useCallback, useEffect, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';
import { apiFetch } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import { Dialog } from '../../components/Dialog';
import { ConfirmDialog, KeyNameForm, NameDialog, useAdminAction } from './adminShared';
import { checkedLevels, clearanceForClick } from './clearanceMatrix';

interface Role {
  id: string;
  key: string;
  name: string;
}

interface Level {
  id: string;
  key: string;
  name: string;
  rank: number;
}

interface SecurityScheme {
  id: string;
  key: string;
  name: string;
  levels: Level[];
  clearances: Record<string, string>;
}

const SCHEMES = '/api/v1/admin/security-schemes';

type Target = { scheme: SecurityScheme; level: Level };

function AddLevelDialog(props: {
  after: Target;
  onSave(key: string, name: string): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['project']);
  const [key, setKey] = useState('');
  const [name, setName] = useState('');
  return (
    <Dialog
      title={t('project:securitySchemes.addLevelTitle', { name: props.after.level.name })}
      onClose={props.onClose}
    >
      <form
        onSubmit={(event) => {
          event.preventDefault();
          props.onSave(key, name);
        }}
      >
        <p>
          <label>
            {t('project:common.key')}
            <input
              required
              autoComplete="off"
              value={key}
              onChange={(e) => setKey(e.target.value)}
            />
          </label>
        </p>
        <p>
          <label>
            {t('project:common.name')}
            <input
              required
              autoComplete="off"
              value={name}
              onChange={(e) => setName(e.target.value)}
            />
          </label>
        </p>
        <button type="submit">{t('project:securitySchemes.addLevelConfirm')}</button>{' '}
        <button type="button" onClick={props.onClose}>
          {t('project:common.cancel')}
        </button>
      </form>
    </Dialog>
  );
}

function SchemeCard(props: {
  scheme: SecurityScheme;
  roles: Role[];
  busy: boolean;
  onRename(): void;
  onDelete(): void;
  onAddAfter(level: Level): void;
  onRenameLevel(level: Level): void;
  onDeleteLevel(level: Level): void;
  onClearance(roleId: string, levelId: string | null): void;
}): JSX.Element {
  const { t } = useTranslation(['project']);
  const { scheme, roles } = props;
  const forName = (action: string, name: string): string =>
    t('project:common.forName', { action, name });

  return (
    <li>
      <h3>
        {scheme.name} <small>({scheme.key})</small>
      </h3>
      <p>
        <button
          type="button"
          aria-label={forName(t('project:common.rename'), scheme.name)}
          onClick={props.onRename}
        >
          {t('project:common.rename')}
        </button>{' '}
        <button
          type="button"
          aria-label={forName(t('project:common.delete'), scheme.name)}
          onClick={props.onDelete}
        >
          {t('project:common.delete')}
        </button>
      </p>
      <h4>{t('project:securitySchemes.levels')}</h4>
      <ol start={0}>
        {scheme.levels.map((level) => (
          <li key={level.id}>
            {level.name} <small>({level.key})</small>{' '}
            <button
              type="button"
              aria-label={t('project:securitySchemes.addAfterLabel', {
                name: level.name,
                scheme: scheme.name,
              })}
              onClick={() => props.onAddAfter(level)}
            >
              {t('project:securitySchemes.addAfter')}
            </button>{' '}
            <button
              type="button"
              aria-label={forName(t('project:common.rename'), level.name)}
              onClick={() => props.onRenameLevel(level)}
            >
              {t('project:common.rename')}
            </button>
            {level.rank > 0 && (
              <>
                {' '}
                <button
                  type="button"
                  aria-label={forName(t('project:common.delete'), level.name)}
                  onClick={() => props.onDeleteLevel(level)}
                >
                  {t('project:common.delete')}
                </button>
              </>
            )}
          </li>
        ))}
      </ol>
      {roles.length === 0 ? (
        <p>{t('project:securitySchemes.noRoles')}</p>
      ) : (
        <table>
          <caption>{t('project:securitySchemes.matrix', { name: scheme.name })}</caption>
          <thead>
            <tr>
              <th scope="col">{t('project:securitySchemes.role')}</th>
              {scheme.levels.map((level) => (
                <th key={level.id} scope="col">
                  {level.name}
                </th>
              ))}
            </tr>
          </thead>
          <tbody>
            {roles.map((role) => {
              const current = scheme.clearances[role.id] ?? null;
              const checked = checkedLevels(scheme.levels, current);
              return (
                <tr key={role.id}>
                  <th scope="row">{role.name}</th>
                  {scheme.levels.map((level) => (
                    <td key={level.id}>
                      <input
                        type="checkbox"
                        // Rang 0 sieht jede Rolle; nur ohne Freigabe ist ein Klick darauf wirkungslos.
                        disabled={props.busy || (level.rank === 0 && current === null)}
                        checked={checked.has(level.id)}
                        aria-label={t('project:securitySchemes.cell', {
                          role: role.name,
                          level: level.name,
                          scheme: scheme.name,
                        })}
                        onChange={() =>
                          props.onClearance(
                            role.id,
                            clearanceForClick(scheme.levels, level.id, current),
                          )
                        }
                      />
                    </td>
                  ))}
                </tr>
              );
            })}
          </tbody>
        </table>
      )}
    </li>
  );
}

export function SecuritySchemesPage(): JSX.Element {
  const { t } = useTranslation(['project']);
  const errorText = useErrorText();
  const [schemes, setSchemes] = useState<SecurityScheme[] | null>(null);
  const [roles, setRoles] = useState<Role[]>([]);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [renaming, setRenaming] = useState<SecurityScheme | null>(null);
  const [deleting, setDeleting] = useState<SecurityScheme | null>(null);
  const [adding, setAdding] = useState<Target | null>(null);
  const [renamingLevel, setRenamingLevel] = useState<Target | null>(null);
  const [deletingLevel, setDeletingLevel] = useState<Target | null>(null);
  const { error, busy, run } = useAdminAction();
  const [version, setVersion] = useState(0);
  const reload = useCallback(() => setVersion((v) => v + 1), []);

  useEffect(() => {
    let active = true;
    Promise.all([
      apiFetch<SecurityScheme[]>('GET', SCHEMES),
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
      <h2>{t('project:securitySchemes.title')}</h2>
      <p>
        <Link to="/konto">{t('project:common.back')}</Link>
      </p>
      {(error ?? loadError) !== null && <p role="alert">{error ?? loadError}</p>}
      <KeyNameForm
        title={t('project:securitySchemes.createTitle')}
        busy={busy}
        extra
        onCreate={({ key, name, extraKey, extraName }) =>
          change(async () => {
            await apiFetch('POST', SCHEMES, {
              key,
              name,
              firstLevelKey: extraKey,
              firstLevelName: extraName,
            });
          })
        }
      />
      {schemes === null ? (
        <p role="status">{t('project:common.loading')}</p>
      ) : schemes.length === 0 ? (
        <p>{t('project:securitySchemes.empty')}</p>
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
              onAddAfter={(level) => setAdding({ scheme, level })}
              onRenameLevel={(level) => setRenamingLevel({ scheme, level })}
              onDeleteLevel={(level) => setDeletingLevel({ scheme, level })}
              onClearance={(roleId, levelId) =>
                void change(async () => {
                  await apiFetch('PUT', `${SCHEMES}/${scheme.id}/clearances/${roleId}`, {
                    levelId,
                  });
                })
              }
            />
          ))}
        </ul>
      )}
      {renaming !== null && (
        <NameDialog
          title={t('project:securitySchemes.renameTitle')}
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
          title={t('project:securitySchemes.deleteTitle')}
          text={t('project:securitySchemes.deleteText', { name: deleting.name })}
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
      {adding !== null && (
        <AddLevelDialog
          after={adding}
          onClose={() => setAdding(null)}
          onSave={(key, name) => {
            const target = adding;
            setAdding(null);
            void change(async () => {
              await apiFetch('POST', `${SCHEMES}/${target.scheme.id}/levels`, {
                key,
                name,
                afterLevelId: target.level.id,
              });
            });
          }}
        />
      )}
      {renamingLevel !== null && (
        <NameDialog
          title={t('project:securitySchemes.renameLevelTitle')}
          initial={renamingLevel.level.name}
          onClose={() => setRenamingLevel(null)}
          onSave={(name) => {
            const target = renamingLevel;
            setRenamingLevel(null);
            void change(async () => {
              await apiFetch('PATCH', `${SCHEMES}/${target.scheme.id}/levels/${target.level.id}`, {
                name,
              });
            });
          }}
        />
      )}
      {deletingLevel !== null && (
        <ConfirmDialog
          title={t('project:securitySchemes.deleteLevelTitle')}
          text={t('project:securitySchemes.deleteLevelText', { name: deletingLevel.level.name })}
          onClose={() => setDeletingLevel(null)}
          onConfirm={() => {
            const target = deletingLevel;
            setDeletingLevel(null);
            void change(async () => {
              await apiFetch('DELETE', `${SCHEMES}/${target.scheme.id}/levels/${target.level.id}`);
            });
          }}
        />
      )}
    </section>
  );
}
