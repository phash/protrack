import { useLayoutEffect, useRef, useState, type JSX, type ReactNode } from 'react';
import { useTranslation } from 'react-i18next';
import { Dialog } from './Dialog';

/**
 * Dialog mit Formular, Fehlerzeile und den Knöpfen zum Absenden und Abbrechen. Während `busy` sendet er nichts, der Knopf
 * behält aber den Fokus.
 */
export function FormDialog(props: {
  title: string;
  /** Beschriftung des Knopfs zum Absenden. */
  submit: string;
  busy: boolean;
  error: string | null;
  /** Steht direkt unter der Fehlerzeile, zum Beispiel ein Knopf, der den Fehler behebt. */
  errorAction?: ReactNode;
  /** Gesetzt, wenn jemand anderes den Stand geändert hat: bietet an, ihn neu zu laden. */
  onReload?: (() => void) | undefined;
  /** Gesetzt, solange Schließen Eingaben verwürfe: Dann fragt der Dialog vorher nach. */
  hasChanges?: boolean;
  onSubmit(): void;
  onClose(): void;
  children: ReactNode;
}): JSX.Element {
  const { t } = useTranslation(['project']);
  const { busy, error, onReload } = props;

  // Nach einem Fehler kann das Feld mit dem Fokus gesperrt oder verschwunden sein; ohne Fokus im Dialog
  // wirken weder Escape noch Tab. Ohne Abhängigkeiten: Das Feld kann auch erst mit der neu geladenen Liste verschwinden.
  const submitButton = useRef<HTMLButtonElement>(null);
  useLayoutEffect(() => {
    const active = document.activeElement;
    if (error !== null && (active === document.body || active?.matches(':disabled') === true)) {
      submitButton.current?.focus();
    }
  });

  const [isAsking, setIsAsking] = useState(false);
  /** Wo der Fokus vor der Rückfrage stand; dorthin kehrt er zurück. */
  const askedFrom = useRef<Element | null>(null);
  /** Gesendet lässt sich nichts mehr verwerfen; der Dialog bleibt, bis die Antwort da ist. */
  const isSending = busy && props.hasChanges === true;
  const stay = (): void => setIsAsking(false);
  function close(): void {
    if (props.hasChanges !== true) {
      props.onClose();
      return;
    }
    if (isAsking || isSending) return;
    askedFrom.current = document.activeElement;
    setIsAsking(true);
  }
  useLayoutEffect(() => {
    const origin = askedFrom.current;
    if (isAsking || origin === null) return;
    askedFrom.current = null;
    if (origin instanceof HTMLElement && origin !== document.body && origin.isConnected) {
      origin.focus();
    } else {
      submitButton.current?.focus();
    }
  }, [isAsking]);

  return (
    <Dialog
      title={props.title}
      onClose={isAsking ? stay : close}
      onClickOutside={props.hasChanges === true ? close : undefined}
    >
      <div inert={isAsking}>
        <form
          onSubmit={(event) => {
            event.preventDefault();
            if (!busy) props.onSubmit();
          }}
        >
          {props.children}
          {error !== null && <p role="alert">{error}</p>}
          {props.errorAction}
          {onReload !== undefined && (
            <p>
              {t('project:common.reloadHint')}{' '}
              <button
                type="button"
                aria-disabled={busy}
                onClick={() => {
                  if (!busy) onReload();
                }}
              >
                {t('project:common.reload')}
              </button>
            </p>
          )}
          {isSending && <p role="status">{t('project:common.sending')}</p>}
          {/* `disabled` nähme dem Knopf in Chromium den Fokus. */}
          <button ref={submitButton} type="submit" aria-disabled={busy}>
            {props.submit}
          </button>{' '}
          <button type="button" aria-disabled={isSending || undefined} onClick={close}>
            {t('project:common.cancel')}
          </button>
        </form>
      </div>
      {isAsking && (
        <Dialog
          title={t('project:common.discardTitle')}
          alert={t('project:common.discardText')}
          onClose={stay}
          // Beantwortet die Frage nicht, hält aber den Fokus in ihr: `inert` reicht Klicks an den Dialog darunter weiter.
          onClickOutside={() => undefined}
        >
          <button type="button" onClick={stay}>
            {t('project:common.keepEditing')}
          </button>{' '}
          <button type="button" onClick={props.onClose}>
            {t('project:common.discard')}
          </button>
        </Dialog>
      )}
    </Dialog>
  );
}
