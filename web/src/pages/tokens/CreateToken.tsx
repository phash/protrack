import { useId, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { useErrorText } from '../../api/errorText';
import { useSession } from '../../auth/SessionContext';
import { Dialog } from '../../components/Dialog';
import { FormDialog } from '../../components/FormDialog';
import { AGENT_SELECTABLE_ACTIONS } from '../agentLimit';
import { SecretDialog } from './SecretDialog';
import { createToken, formatCreated, type AccessToken } from './tokenApi';
import { useLeaveGuard } from './useLeaveGuard';
import type { ProjectList } from './useProjects';

const DEFAULT_DAYS = '30';
const MAX_PROJECTS = 100;

/** Wie das Anlegen ausging: mit Token, mit verlorener Antwort oder gar nicht. */
export type CreateOutcome = { token: AccessToken } | 'lost' | null;

interface TokenListState {
  /** null, solange die Liste lädt oder ihr Laden gescheitert ist. */
  tokens: AccessToken[] | null;
  error: string | null;
  reload(): void;
}

type Phase =
  | { kind: 'form' }
  | { kind: 'secret'; token: AccessToken; secret: string }
  /** `knownIds`: Tokens, die beim Absenden in der Liste standen; null, wenn sie nicht geladen war. */
  | { kind: 'lost'; knownIds: ReadonlySet<string> | null };

function toggled(set: ReadonlySet<string>, key: string): Set<string> {
  const next = new Set(set);
  if (!next.delete(key)) next.add(key);
  return next;
}

/** Nach einer verlorenen Antwort: Ob der Token entstanden ist, weiß nur die Liste, und auch die erst nach einem Moment. */
function LostDialog(props: {
  name: string;
  knownIds: ReadonlySet<string> | null;
  list: TokenListState;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['token']);
  const { knownIds, list } = props;
  const name = props.name.trim();
  const [hasReloaded, setHasReloaded] = useState(false);

  function found(): string | null {
    if (!hasReloaded || (list.tokens === null && list.error !== null)) return null;
    if (list.tokens === null) return t('token:list.loading');
    const newest = list.tokens
      .filter((token) => token.name === name && token.revokedAt === null)
      // Namen sind nicht eindeutig, und die Uhr des Geräts kann falsch gehen: Neu ist, was vorher nicht dastand.
      .filter((token) => knownIds?.has(token.id) !== true)
      .map((token) => token.createdAt)
      .sort((a, b) => Date.parse(b) - Date.parse(a))[0];
    if (newest === undefined) {
      return t(knownIds === null ? 'token:lost.missingUnsure' : 'token:lost.missing', { name });
    }
    return t(knownIds === null ? 'token:lost.foundUnsure' : 'token:lost.found', {
      name,
      date: formatCreated(newest),
    });
  }

  return (
    <Dialog
      title={t('token:lost.title')}
      alert={t('token:lost.text', { name })}
      onClose={props.onClose}
      onClickOutside={() => undefined}
    >
      <p>{t('token:lost.advice')}</p>
      <p role="status">{found()}</p>
      {hasReloaded && list.error !== null && <p role="alert">{list.error}</p>}
      <button
        type="button"
        onClick={() => {
          setHasReloaded(true);
          list.reload();
        }}
      >
        {t('token:lost.reload')}
      </button>{' '}
      <button type="button" onClick={props.onClose}>
        {t('token:lost.toList')}
      </button>
    </Dialog>
  );
}

/**
 * Anlegen eines Tokens vom Formular bis zum Klartext. Ab dem Absenden hält die Seite „Zurück“ und Neuladen auf, denn der Klartext kommt
 * nur in dieser einen Antwort. Solange er dasteht, ruft hier nichts den Server: Ein 401 führte zur Anmeldung und verlöre ihn.
 */
export function CreateToken(props: {
  projects: ProjectList;
  /** Die Liste der Seite, zum Nachsehen nach einer verlorenen Antwort. */
  list: TokenListState;
  onClose(outcome: CreateOutcome): void;
}): JSX.Element {
  const { t } = useTranslation(['token', 'project', 'errors']);
  const errorText = useErrorText();
  const { logout } = useSession();
  const id = useId();
  const { projects } = props;

  const [name, setName] = useState('');
  const [days, setDays] = useState(DEFAULT_DAYS);
  const [isForAll, setIsForAll] = useState(false);
  const [projectIds, setProjectIds] = useState<ReadonlySet<string>>(new Set());
  const [actions, setActions] = useState<ReadonlySet<string>>(new Set(['view']));

  const [phase, setPhase] = useState<Phase>({ kind: 'form' });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<{ text: string; mustLogIn: boolean } | null>(null);
  const [isCopied, setIsCopied] = useState(false);
  const [isAsking, setIsAsking] = useState(false);
  const guard = useLeaveGuard(() => {
    if (phase.kind === 'secret') setIsAsking(true);
  });

  async function submit(): Promise<void> {
    // Ein Projekt, das nach dem Neuladen fehlt, ist auch nicht mehr abwählbar.
    const chosen = (projects.projects ?? []).filter((p) => projectIds.has(p.id)).map((p) => p.id);
    if (!isForAll && (chosen.length === 0 || chosen.length > MAX_PROJECTS)) {
      setError({ text: t('errors:token.projectsInvalid'), mustLogIn: false });
      return;
    }
    setError(null);
    setBusy(true);
    const known = props.list.tokens;
    const knownIds = known === null ? null : new Set(known.map((token) => token.id));
    guard.arm();
    const result = await createToken({
      name,
      ...(isForAll ? { allProjects: true } : { projectIds: chosen }),
      actions: AGENT_SELECTABLE_ACTIONS.filter((a) => actions.has(a.key)).map((a) => a.key),
      validDays: Number(days),
    });
    setBusy(false);
    if (result.kind === 'created') {
      setPhase({ kind: 'secret', token: result.token, secret: result.secret });
      return;
    }
    guard.release();
    if (result.kind === 'lost') {
      setPhase({ kind: 'lost', knownIds });
      return;
    }
    const { key } = result.error;
    setError({ text: errorText(result.error), mustLogIn: key === 'token.loginOutdated' });
    if (key === 'project.notFound') projects.reload();
  }

  async function signOut(): Promise<void> {
    setBusy(true);
    try {
      // `RequireSession` führt zur Anmeldung und danach hierher zurück.
      await logout();
    } catch (e) {
      setError({ text: errorText(e), mustLogIn: true });
      setBusy(false);
    }
  }

  if (phase.kind === 'secret') {
    const { token, secret } = phase;
    return (
      <SecretDialog
        name={token.name}
        secret={secret}
        isCopied={isCopied}
        onCopied={() => {
          setIsCopied(true);
          guard.release();
        }}
        isAsking={isAsking}
        onAsk={setIsAsking}
        onClose={() => {
          guard.release();
          props.onClose({ token });
        }}
      />
    );
  }

  if (phase.kind === 'lost') {
    return (
      <LostDialog
        name={name}
        knownIds={phase.knownIds}
        list={props.list}
        onClose={() => props.onClose('lost')}
      />
    );
  }

  const hasChanges =
    name !== '' || days !== DEFAULT_DAYS || isForAll || projectIds.size > 0 || actions.size > 1;
  return (
    <FormDialog
      title={t('token:create.title')}
      submit={t('token:create.submit')}
      busy={busy}
      error={error?.text ?? null}
      errorAction={
        error?.mustLogIn === true && (
          <p>
            <button
              type="button"
              aria-disabled={busy}
              aria-describedby={`${id}-logout`}
              onClick={() => {
                if (!busy) void signOut();
              }}
            >
              {t('token:create.logout')}
            </button>{' '}
            <span id={`${id}-logout`}>{t('token:create.logoutHint')}</span>
          </p>
        )
      }
      hasChanges={hasChanges}
      onSubmit={() => void submit()}
      onClose={() => props.onClose(null)}
    >
      <p>{t('token:create.whose')}</p>
      <p>{t('token:create.once')}</p>
      <p>
        <label>
          {t('token:create.name')}
          <input
            required
            autoComplete="off"
            aria-describedby={`${id}-name`}
            value={name}
            onChange={(e) => setName(e.target.value)}
          />
        </label>{' '}
        <small id={`${id}-name`}>{t('token:create.nameHint')}</small>
      </p>
      <p>
        <label>
          {t('token:create.validDays')}
          <input
            type="number"
            required
            min={1}
            max={90}
            step={1}
            aria-describedby={`${id}-days`}
            value={days}
            onChange={(e) => setDays(e.target.value)}
          />
        </label>{' '}
        <small id={`${id}-days`}>{t('token:create.validDaysHint')}</small>
      </p>
      <fieldset>
        <legend>{t('token:create.projects')}</legend>
        <p>
          <label>
            <input
              type="radio"
              name={`${id}-scope`}
              checked={!isForAll}
              onChange={() => setIsForAll(false)}
            />
            {t('token:create.onlySome')}
          </label>
        </p>
        {!isForAll && (
          <div className="tokens-choices">
            {projects.projects?.map((project) => (
              <label key={project.id}>
                <input
                  type="checkbox"
                  checked={projectIds.has(project.id)}
                  onChange={() => setProjectIds(toggled(projectIds, project.id))}
                />
                {`${project.name} (${project.key})`}
              </label>
            ))}
            {projects.projects?.length === 0 && <p>{t('token:create.projectsEmpty')}</p>}
            {projects.projects === null && projects.error === null && (
              <p role="status">{t('token:create.projectsLoading')}</p>
            )}
            {projects.error !== null && (
              <>
                <p role="alert">{t('token:create.projectsFailed', { error: projects.error })}</p>
                <button type="button" onClick={projects.reload}>
                  {t('token:create.projectsReload')}
                </button>
              </>
            )}
          </div>
        )}
        <p>
          <label>
            <input
              type="radio"
              name={`${id}-scope`}
              checked={isForAll}
              onChange={() => setIsForAll(true)}
            />
            {t('token:create.all')}
          </label>
        </p>
      </fieldset>
      <fieldset aria-describedby={`${id}-actions`}>
        <legend>{t('token:create.actions')}</legend>
        <p id={`${id}-actions`}>{t('token:create.actionsHint')}</p>
        {AGENT_SELECTABLE_ACTIONS.map((action) => (
          <p key={action.key}>
            <label>
              <input
                type="checkbox"
                disabled={action.key === 'view'}
                checked={actions.has(action.key)}
                onChange={() => setActions(toggled(actions, action.key))}
              />
              {t(`project:actions.${action.label}`)}
            </label>
          </p>
        ))}
      </fieldset>
    </FormDialog>
  );
}
