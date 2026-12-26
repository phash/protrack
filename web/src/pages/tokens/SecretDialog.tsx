import { useEffect, useId, useRef, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Dialog } from '../../components/Dialog';

/**
 * Zeigt den Klartext das einzige Mal. Er steht nur im Zustand von [CreateToken] und in diesem Feld; beide verschwinden mit dem
 * Schließen (`tokens.spec.ts` sucht danach im Speicher der Seite). Vor dem Schließen ohne Kopie fragt der Dialog nach.
 */
export function SecretDialog(props: {
  name: string;
  secret: string;
  isCopied: boolean;
  onCopied(): void;
  isAsking: boolean;
  onAsk(isAsking: boolean): void;
  onClose(): void;
}): JSX.Element {
  const { t } = useTranslation(['token']);
  const { name, secret, isCopied, isAsking, onAsk } = props;
  const fieldId = useId();
  const field = useRef<HTMLTextAreaElement>(null);
  const [feedback, setFeedback] = useState<'copied' | 'copyFailed' | null>(null);

  // Nach „Zurück zum Token“ steht der Fokus wieder im Feld, auch wenn die Frage durch „Zurück“ im Browser kam.
  const wasAsking = useRef(false);
  useEffect(() => {
    if (wasAsking.current && !isAsking) field.current?.focus();
    wasAsking.current = isAsking;
  }, [isAsking]);

  async function copy(): Promise<void> {
    try {
      // Fehlt die Zwischenablage (Seite ohne HTTPS), scheitert schon der Zugriff.
      await navigator.clipboard.writeText(secret);
      setFeedback('copied');
      props.onCopied();
    } catch {
      setFeedback('copyFailed');
      field.current?.focus();
      field.current?.select();
    }
  }

  function close(): void {
    if (isCopied) props.onClose();
    else onAsk(true);
  }

  return (
    <Dialog
      title={t('token:secret.title', { name })}
      alert={t('token:secret.text')}
      onClose={isAsking ? () => onAsk(false) : close}
      onClickOutside={close}
    >
      <div inert={isAsking}>
        <p>
          {/* Nicht um das Feld herum: Dessen Inhalt zählte sonst als Teil der Beschriftung. */}
          <label htmlFor={fieldId}>{t('token:secret.label')}</label>
          <textarea
            id={fieldId}
            ref={field}
            readOnly
            rows={2}
            autoComplete="off"
            spellCheck={false}
            translate="no"
            value={secret}
            onFocus={(e) => e.currentTarget.select()}
          />
        </p>
        <p>{t('token:secret.keep')}</p>
        {/* Immer da: Manche Screenreader sagen einen Bereich nicht an, der erst mit seinem Text entsteht. */}
        <p role="status">{feedback !== null && t(`token:secret.${feedback}`)}</p>
        <button type="button" onClick={() => void copy()}>
          {t('token:secret.copy')}
        </button>{' '}
        <button type="button" onClick={close}>
          {t('token:secret.close')}
        </button>
      </div>
      {isAsking && (
        <Dialog
          title={t('token:secret.askTitle')}
          alert={t('token:secret.askText')}
          onClose={() => onAsk(false)}
          onClickOutside={() => undefined}
        >
          <button type="button" onClick={() => onAsk(false)}>
            {t('token:secret.back')}
          </button>{' '}
          <button type="button" onClick={props.onClose}>
            {t('token:secret.closeAnyway')}
          </button>
        </Dialog>
      )}
    </Dialog>
  );
}
