import { useEffect, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';
import { apiFetch } from '../../api/client';
import { Dialog } from '../../components/Dialog';
import { useManagedList, useRescuedFocus } from '../admin/useManagedList';
import { CreateToken, type CreateOutcome } from './CreateToken';
import { TokenList } from './TokenList';
import { formatCreated, REVOKED_JUST_NOW, type AccessToken } from './tokenApi';
import { useProjects } from './useProjects';

type OpenDialog = { kind: 'create' } | { kind: 'revoke'; token: AccessToken };

function RevokeDialog(props: {
  token: AccessToken;
  account: string | undefined;
  busy: boolean;
  error: string | null;
  onConfirm(): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['token', 'project']);
  const { token, account, busy } = props;
  // Namen sind nicht eindeutig; das Datum unterscheidet zwei gleiche.
  const text = t(token.valid ? 'token:revoke.text' : 'token:revoke.textExpired', {
    name: token.name,
    date: formatCreated(token.createdAt),
  });
  return (
    <Dialog
      title={t('token:revoke.title')}
      alert={account === undefined ? text : `${account}: ${text}`}
      onClose={props.onClose}
      onClickOutside={props.onClose}
    >
      {props.error !== null && <p role="alert">{props.error}</p>}
      <button type="button" onClick={props.onClose}>
        {t('project:common.cancel')}
      </button>{' '}
      <button
        type="button"
        aria-disabled={busy}
        onClick={() => {
          if (!busy) props.onConfirm();
        }}
      >
        {t('token:revoke.confirm')}
      </button>
    </Dialog>
  );
}

/** Tokens eines Kontos ansehen und widerrufen; anlegen kann jeder nur seine eigenen. */
export function TokenManager(props: {
  title: string;
  back: { to: string; label: string };
  isOwn: boolean;
  /** Wem die Tokens gehören, für die Rückfrage beim Widerruf; fehlt bei den eigenen. */
  account?: string;
  listPath: string;
  /** Pfad zum Widerrufen ohne die ID des Tokens. */
  revokePath: string;
  projectsPath: string;
}): JSX.Element {
  const { t } = useTranslation(['token', 'project']);
  const { isOwn } = props;
  const list = useManagedList<AccessToken, OpenDialog>(props.listPath);
  const projects = useProjects(props.projectsPath);
  const { items: tokens, loadError, dialog, open } = list;
  const [revoked, setRevoked] = useState<string | null>(null);
  const [lostAnswers, setLostAnswers] = useState(0);
  const heading = useRescuedFocus<HTMLHeadingElement>(list.reloads, dialog !== null);

  // Nach einer verlorenen Antwort zählt die Liste, nicht der Knopf zum Anlegen, zu dem der Dialog den Fokus zurückgibt.
  useEffect(() => {
    if (lostAnswers > 0) heading.current?.focus();
  }, [lostAnswers, heading]);

  function openDialog(next: OpenDialog): void {
    setRevoked(null);
    open(next);
  }

  function closeCreate(outcome: CreateOutcome): void {
    open(null);
    if (outcome === null) return;
    if (outcome === 'lost') {
      reloadBlank();
      setLostAnswers((n) => n + 1);
    } else {
      list.setItems((old) => [outcome.token, ...(old ?? [])]);
      list.reload();
    }
  }

  /** Lädt neu und zeigt bis dahin nichts: Nach einer verlorenen Antwort täuschte der alte Stand vor, der Token sei nicht entstanden. */
  function reloadBlank(): void {
    list.setItems(null);
    list.reload();
  }

  function revoke(token: AccessToken): void {
    void list.save(async () => {
      await apiFetch('DELETE', `${props.revokePath}/${token.id}`);
      // Gilt auch, wenn das Neuladen danach scheitert.
      const now = { valid: false, revokedAt: REVOKED_JUST_NOW };
      list.setItems(
        (old) => old?.map((item) => (item.id === token.id ? { ...item, ...now } : item)) ?? null,
      );
      setRevoked(token.name);
    });
  }

  const revokeError = dialog?.kind === 'revoke' && list.savedFrom === dialog ? list.error : null;
  const pageError = (revokeError === null ? list.error : null) ?? loadError;
  return (
    <section className="tokens">
      <h2 ref={heading} tabIndex={-1}>
        {props.title}
      </h2>
      <p>
        <Link to={props.back.to}>{props.back.label}</Link>
      </p>
      {isOwn && (
        <>
          <p>{t('token:page.intro')}</p>
          <p>
            <button type="button" onClick={() => openDialog({ kind: 'create' })}>
              {t('token:page.create')}
            </button>
          </p>
        </>
      )}
      <p role="status">{revoked !== null && t('token:revoke.done', { name: revoked })}</p>
      {pageError !== null && <p role="alert">{pageError}</p>}
      {loadError !== null && (
        <p>
          <button
            type="button"
            onClick={() => {
              // Der Knopf verschwindet mit dem Fehler.
              heading.current?.focus();
              list.reload();
            }}
          >
            {t('project:common.reload')}
          </button>
        </p>
      )}
      {/* Über der Liste: Unter hundert Einträgen lägen die Knöpfe außerhalb des Fensters. */}
      {dialog?.kind === 'create' && (
        <CreateToken
          projects={projects}
          list={{ tokens, error: loadError, reload: reloadBlank }}
          onClose={closeCreate}
        />
      )}
      {dialog?.kind === 'revoke' && (
        <RevokeDialog
          token={dialog.token}
          account={props.account}
          busy={list.busy}
          error={revokeError}
          onConfirm={() => revoke(dialog.token)}
          onClose={() => open(null)}
        />
      )}
      {tokens !== null ? (
        <TokenList
          tokens={tokens}
          projects={projects.projects}
          isOwn={isOwn}
          onRevoke={(token) => openDialog({ kind: 'revoke', token })}
        />
      ) : (
        loadError === null && <p role="status">{t('token:list.loading')}</p>
      )}
    </section>
  );
}
