import { useCallback, useEffect, useState, type FormEvent, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';
import { apiFetch } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import { Dialog } from '../../components/Dialog';

interface ManagedAccount {
  id: string;
  login: string;
  displayName: string;
  status: 'INVITED' | 'ACTIVE' | 'LOCKED';
}

interface ManagedGroup {
  id: string;
  key: string;
  name: string;
  memberIds: string[];
}

const GROUPS = '/api/v1/admin/groups';

function RenameDialog(props: {
  group: ManagedGroup;
  onSave(name: string): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['admin']);
  const [name, setName] = useState(props.group.name);
  return (
    <Dialog title={t('admin:groups.renameTitle')} onClose={props.onClose}>
      <form
        onSubmit={(event) => {
          event.preventDefault();
          props.onSave(name);
        }}
      >
        <p>
          <label>
            {t('admin:groups.name')}
            <input required value={name} onChange={(e) => setName(e.target.value)} />
          </label>
        </p>
        <button type="submit">{t('admin:common.save')}</button>{' '}
        <button type="button" onClick={props.onClose}>
          {t('admin:common.cancel')}
        </button>
      </form>
    </Dialog>
  );
}

function DeleteDialog(props: {
  group: ManagedGroup;
  onConfirm(): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['admin']);
  return (
    <Dialog title={t('admin:groups.deleteTitle')} onClose={props.onClose}>
      <p>{t('admin:groups.deleteText', { name: props.group.name })}</p>
      <button type="button" onClick={props.onClose}>
        {t('admin:common.cancel')}
      </button>{' '}
      <button type="button" onClick={props.onConfirm}>
        {t('admin:groups.deleteConfirm')}
      </button>
    </Dialog>
  );
}

function GroupCard(props: {
  group: ManagedGroup;
  users: ManagedAccount[];
  busy: boolean;
  onRename(): void;
  onDelete(): void;
  onAdd(userId: string): void;
  onRemove(userId: string): void;
}): JSX.Element {
  const { t } = useTranslation(['admin']);
  const { group, users } = props;
  const [chosen, setChosen] = useState('');
  const members = group.memberIds.flatMap((id) => users.filter((u) => u.id === id));
  // Auswahl: aktive und eingeladene Konten, die noch nicht Mitglied sind.
  const candidates = users.filter((u) => u.status !== 'LOCKED' && !group.memberIds.includes(u.id));
  const forGroup = (action: string): string =>
    t('admin:groups.forGroup', { action, name: group.name });

  return (
    <li>
      <h3>
        {group.name} <small>({group.key})</small>
      </h3>
      <p>
        <button
          type="button"
          aria-label={forGroup(t('admin:groups.rename'))}
          onClick={props.onRename}
        >
          {t('admin:groups.rename')}
        </button>{' '}
        <button
          type="button"
          aria-label={forGroup(t('admin:groups.delete'))}
          onClick={props.onDelete}
        >
          {t('admin:groups.delete')}
        </button>
      </p>
      <h4>{t('admin:groups.members')}</h4>
      {members.length === 0 ? (
        <p>{t('admin:groups.noMembers')}</p>
      ) : (
        <ul>
          {members.map((member) => (
            <li key={member.id}>
              {member.login} ({member.displayName}){' '}
              <button
                type="button"
                disabled={props.busy}
                aria-label={t('admin:groups.forMember', {
                  action: t('admin:groups.remove'),
                  login: member.login,
                  name: group.name,
                })}
                onClick={() => props.onRemove(member.id)}
              >
                {t('admin:groups.remove')}
              </button>
            </li>
          ))}
        </ul>
      )}
      <p>
        <label>
          {t('admin:groups.addMember')}
          <select value={chosen} onChange={(e) => setChosen(e.target.value)}>
            <option value="">{t('admin:groups.choose')}</option>
            {candidates.map((u) => (
              <option key={u.id} value={u.id}>
                {u.login} ({u.displayName})
              </option>
            ))}
          </select>
        </label>{' '}
        <button
          type="button"
          disabled={props.busy || chosen === ''}
          aria-label={forGroup(t('admin:groups.add'))}
          onClick={() => {
            props.onAdd(chosen);
            setChosen('');
          }}
        >
          {t('admin:groups.add')}
        </button>
      </p>
    </li>
  );
}

export function GroupsPage(): JSX.Element {
  const { t } = useTranslation(['admin']);
  const errorText = useErrorText();
  const [groups, setGroups] = useState<ManagedGroup[] | null>(null);
  const [users, setUsers] = useState<ManagedAccount[]>([]);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [key, setKey] = useState('');
  const [name, setName] = useState('');
  const [renaming, setRenaming] = useState<ManagedGroup | null>(null);
  const [deleting, setDeleting] = useState<ManagedGroup | null>(null);

  const [version, setVersion] = useState(0);
  const load = useCallback(() => {
    setVersion((v) => v + 1);
    return Promise.resolve();
  }, []);

  useEffect(() => {
    let active = true;
    Promise.all([
      apiFetch<ManagedGroup[]>('GET', GROUPS),
      apiFetch<ManagedAccount[]>('GET', '/api/v1/admin/users'),
    ])
      .then(([loadedGroups, loadedUsers]) => {
        if (!active) return;
        setGroups(loadedGroups);
        setUsers(loadedUsers);
      })
      .catch((e: unknown) => active && setError(errorText(e)));
    return () => {
      active = false;
    };
  }, [version, errorText]);

  async function run(action: () => Promise<void>): Promise<boolean> {
    setError(null);
    setBusy(true);
    try {
      await action();
      await load();
      return true;
    } catch (e) {
      setError(errorText(e));
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function create(event: FormEvent): Promise<void> {
    event.preventDefault();
    const ok = await run(async () => {
      await apiFetch('POST', GROUPS, { key, name });
    });
    if (ok) {
      setKey('');
      setName('');
    }
  }

  return (
    <section>
      <h2>{t('admin:groups.title')}</h2>
      <p>
        <Link to="/konto">{t('admin:common.back')}</Link>
      </p>
      {error !== null && <p role="alert">{error}</p>}
      <form onSubmit={(event) => void create(event)}>
        <h3>{t('admin:groups.createTitle')}</h3>
        <p>
          <label>
            {t('admin:groups.key')}
            <input
              name="key"
              required
              autoComplete="off"
              value={key}
              onChange={(e) => setKey(e.target.value)}
            />
          </label>
        </p>
        <p>
          <label>
            {t('admin:groups.name')}
            <input
              name="name"
              required
              autoComplete="off"
              value={name}
              onChange={(e) => setName(e.target.value)}
            />
          </label>
        </p>
        <button type="submit" disabled={busy}>
          {t('admin:groups.create')}
        </button>
      </form>
      {groups === null ? (
        <p role="status">{t('admin:common.loading')}</p>
      ) : groups.length === 0 ? (
        <p>{t('admin:groups.empty')}</p>
      ) : (
        <ul>
          {groups.map((group) => (
            <GroupCard
              key={group.id}
              group={group}
              users={users}
              busy={busy}
              onRename={() => setRenaming(group)}
              onDelete={() => setDeleting(group)}
              onAdd={(userId) =>
                void run(async () => {
                  await apiFetch('PUT', `${GROUPS}/${group.id}/members/${userId}`);
                })
              }
              onRemove={(userId) =>
                void run(async () => {
                  await apiFetch('DELETE', `${GROUPS}/${group.id}/members/${userId}`);
                })
              }
            />
          ))}
        </ul>
      )}
      {renaming !== null && (
        <RenameDialog
          group={renaming}
          onClose={() => setRenaming(null)}
          onSave={(newName) => {
            const target = renaming;
            setRenaming(null);
            void run(async () => {
              await apiFetch('PATCH', `${GROUPS}/${target.id}`, { name: newName });
            });
          }}
        />
      )}
      {deleting !== null && (
        <DeleteDialog
          group={deleting}
          onClose={() => setDeleting(null)}
          onConfirm={() => {
            const target = deleting;
            setDeleting(null);
            void run(async () => {
              await apiFetch('DELETE', `${GROUPS}/${target.id}`);
            });
          }}
        />
      )}
    </section>
  );
}
