import { useLayoutEffect, useRef, type JSX, type ReactNode } from 'react';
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
  /** Gesetzt, wenn jemand anderes den Stand geändert hat: bietet an, ihn neu zu laden. */
  onReload?: (() => void) | undefined;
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

  return (
    <Dialog title={props.title} onClose={props.onClose}>
      <form
        onSubmit={(event) => {
          event.preventDefault();
          if (!busy) props.onSubmit();
        }}
      >
        {props.children}
        {error !== null && <p role="alert">{error}</p>}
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
        {/* `disabled` nähme dem Knopf in Chromium den Fokus. */}
        <button ref={submitButton} type="submit" aria-disabled={busy}>
          {props.submit}
        </button>{' '}
        <button type="button" onClick={props.onClose}>
          {t('project:common.cancel')}
        </button>
      </form>
    </Dialog>
  );
}
