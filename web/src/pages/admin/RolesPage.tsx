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

const ROLES = '/api/v1/admin/roles';

export function RolesPage(): JSX.Element {
  const { t } = useTranslation(['project']);
  const errorText = useErrorText();
  const [roles, setRoles] = useState<Role[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [renaming, setRenaming] = useState<Role | null>(null);
  const [deleting, setDeleting] = useState<Role | null>(null);
  const { error, busy, run } = useAdminAction();
  const [version, setVersion] = useState(0);
  const reload = useCallback(() => setVersion((v) => v + 1), []);

  useEffect(() => {
    let active = true;
    apiFetch<Role[]>('GET', ROLES)
      .then((loaded) => active && setRoles(loaded))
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
      <h2>{t('project:roles.title')}</h2>
      <p>
        <Link to="/konto">{t('project:common.back')}</Link>
      </p>
      {(error ?? loadError) !== null && <p role="alert">{error ?? loadError}</p>}
      <KeyNameForm
        title={t('project:roles.createTitle')}
        busy={busy}
        onCreate={({ key, name }) =>
          change(async () => {
            await apiFetch('POST', ROLES, { key, name });
          })
        }
      />
      {roles === null ? (
        <p role="status">{t('project:common.loading')}</p>
      ) : roles.length === 0 ? (
        <p>{t('project:roles.empty')}</p>
      ) : (
        <ul>
          {roles.map((role) => (
            <li key={role.id}>
              {role.name} <small>({role.key})</small>{' '}
              <button
                type="button"
                aria-label={t('project:common.forName', {
                  action: t('project:common.rename'),
                  name: role.name,
                })}
                onClick={() => setRenaming(role)}
              >
                {t('project:common.rename')}
              </button>{' '}
              <button
                type="button"
                aria-label={t('project:common.forName', {
                  action: t('project:common.delete'),
                  name: role.name,
                })}
                onClick={() => setDeleting(role)}
              >
                {t('project:common.delete')}
              </button>
            </li>
          ))}
        </ul>
      )}
      {renaming !== null && (
        <NameDialog
          title={t('project:roles.renameTitle')}
          initial={renaming.name}
          onClose={() => setRenaming(null)}
          onSave={(name) => {
            const target = renaming;
            setRenaming(null);
            void change(async () => {
              await apiFetch('PATCH', `${ROLES}/${target.id}`, { name });
            });
          }}
        />
      )}
      {deleting !== null && (
        <ConfirmDialog
          title={t('project:roles.deleteTitle')}
          text={t('project:roles.deleteText', { name: deleting.name })}
          onClose={() => setDeleting(null)}
          onConfirm={() => {
            const target = deleting;
            setDeleting(null);
            void change(async () => {
              await apiFetch('DELETE', `${ROLES}/${target.id}`);
            });
          }}
        />
      )}
    </section>
  );
}
