import {
  useEffect,
  useEffectEvent,
  useId,
  useRef,
  type JSX,
  type KeyboardEvent,
  type ReactNode,
} from 'react';

const FOCUSABLE =
  'button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), a[href], [tabindex]:not([tabindex="-1"])';

interface DialogProps {
  title: string;
  /** Text einer Rückfrage; macht aus dem Dialog einen `alertdialog`. */
  alert?: string;
  onClose(): void;
  /** Gesetzt: Ein Klick außerhalb löst nur dies aus und wirkt nicht auf die Seite dahinter. */
  onClickOutside?: (() => void) | undefined;
  children: ReactNode;
}

/**
 * Modaler Dialog ohne native `<dialog>`: `role="dialog"`, `aria-modal`, beschriftet über die Überschrift.
 * Der Fokus geht beim Öffnen in den Dialog, Tab bleibt darin, Escape schließt, beim Schließen kehrt der Fokus zurück.
 */
export function Dialog(props: DialogProps): JSX.Element {
  const { title, alert, onClose, onClickOutside, children } = props;
  const titleId = useId();
  const ref = useRef<HTMLDivElement>(null);

  useEffect(() => {
    const previous = document.activeElement;
    const root = ref.current;
    (root?.querySelector<HTMLElement>(FOCUSABLE) ?? root)?.focus();
    return () => {
      if (previous instanceof HTMLElement && previous.isConnected) previous.focus();
    };
  }, []);

  const isGuarded = onClickOutside !== undefined;
  const reportOutside = useEffectEvent(() => onClickOutside?.());
  useEffect(() => {
    if (!isGuarded) return;
    // Wer im Dialog Text markiert und außerhalb loslässt, hat nicht außerhalb geklickt.
    let startedInside = false;
    const isInside = (event: MouseEvent): boolean =>
      event.target instanceof Node && ref.current?.contains(event.target) === true;
    function onMouseDown(event: MouseEvent): void {
      startedInside = isInside(event);
      // Sonst nähme schon der Druck dem Dialog den Fokus.
      if (!startedInside) event.preventDefault();
    }
    function onClick(event: MouseEvent): void {
      const isOutside = !isInside(event) && !startedInside;
      startedInside = false;
      if (!isOutside) return;
      event.preventDefault();
      event.stopPropagation();
      reportOutside();
    }
    document.addEventListener('mousedown', onMouseDown, true);
    document.addEventListener('click', onClick, true);
    return () => {
      document.removeEventListener('mousedown', onMouseDown, true);
      document.removeEventListener('click', onClick, true);
    };
  }, [isGuarded]);

  function onKeyDown(event: KeyboardEvent<HTMLDivElement>): void {
    if (event.key === 'Escape') {
      event.stopPropagation();
      onClose();
      return;
    }
    if (event.key !== 'Tab' || ref.current === null) return;
    // Eine Rückfrage liegt in einem anderen Dialog; dessen Runde beginnt woanders.
    event.stopPropagation();
    const items = Array.from(ref.current.querySelectorAll<HTMLElement>(FOCUSABLE));
    const first = items[0];
    const last = items[items.length - 1];
    if (first === undefined || last === undefined) return;
    if (event.shiftKey && document.activeElement === first) {
      event.preventDefault();
      last.focus();
    } else if (!event.shiftKey && document.activeElement === last) {
      event.preventDefault();
      first.focus();
    }
  }

  return (
    <div
      ref={ref}
      role={alert === undefined ? 'dialog' : 'alertdialog'}
      aria-modal="true"
      aria-labelledby={titleId}
      aria-describedby={alert === undefined ? undefined : `${titleId}-text`}
      tabIndex={-1}
      onKeyDown={onKeyDown}
    >
      <h3 id={titleId}>{title}</h3>
      {alert !== undefined && <p id={`${titleId}-text`}>{alert}</p>}
      {children}
    </div>
  );
}
