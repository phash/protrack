import {
  useCallback,
  useEffect,
  useEffectEvent,
  useRef,
  useState,
  type Dispatch,
  type RefObject,
  type SetStateAction,
} from 'react';
import { ApiError, apiFetch } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import { useAdminAction } from './adminShared';

export interface ManagedList<T, D> {
  /** null, bis die Liste geladen ist. */
  items: T[] | null;
  setItems: Dispatch<SetStateAction<T[] | null>>;
  loadError: string | null;
  /** Schlüssel zu [loadError], wenn der Fehler vom Server kommt. */
  loadErrorKey: string | null;
  /** Lädt neu, weil sich an anderer Stelle der Seite etwas geändert hat. */
  reload(): void;
  /** Wie oft die Liste nach einer eigenen Änderung neu geladen ist; Auslöser für [useRescuedFocus]. */
  reloads: number;
  dialog: D | null;
  open(next: D | null): void;
  /** Führt eine Änderung aus und lädt die Liste danach neu, auch nach einem Fehler. */
  change(action: () => Promise<void>): Promise<boolean>;
  /**
   * Wie [change] aus dem offenen Dialog. Bei Erfolg folgt `next`, ohne Angabe schließt der Dialog; bei einem Fehler bleibt
   * er mit den Eingaben offen. Ein Dialog, der inzwischen einem anderen gewichen ist, ändert nichts mehr.
   */
  save(action: () => Promise<D | null | void>): Promise<void>;
  busy: boolean;
  error: string | null;
  errorKey: string | null;
  /** Dialog, dessen Speichern zuletzt lief; nur in ihm darf der Fehler stehen, sonst auf der Seite. */
  savedFrom: D | null;
}

/** Liste einer Verwaltungsseite mit Anlegen, Bearbeiten und Löschen über Dialoge. */
export function useManagedList<T, D extends object>(path: string): ManagedList<T, D> {
  const errorText = useErrorText();
  const [items, setItems] = useState<T[] | null>(null);
  const [loadError, setLoadError] = useState<{ text: string; key: string | null } | null>(null);
  const [dialog, setDialog] = useState<D | null>(null);
  const [savedFrom, setSavedFrom] = useState<D | null>(null);
  const { error, errorKey, busy, run, clear } = useAdminAction();
  const [request, setRequest] = useState({ afterChange: false });
  const [reloads, setReloads] = useState(0);

  useEffect(() => {
    let active = true;
    apiFetch<T[]>('GET', path)
      .then((loaded) => {
        if (!active) return;
        setItems(loaded);
        setLoadError(null);
        if (request.afterChange) setReloads((n) => n + 1);
      })
      .catch((e: unknown) => {
        if (active) setLoadError({ text: errorText(e), key: e instanceof ApiError ? e.key : null });
      });
    return () => {
      active = false;
    };
  }, [path, request, errorText]);

  const reload = useCallback(() => setRequest({ afterChange: false }), []);

  async function change(action: () => Promise<void>): Promise<boolean> {
    const ok = await run(action);
    setRequest({ afterChange: true });
    return ok;
  }

  return {
    items,
    setItems,
    loadError: loadError?.text ?? null,
    loadErrorKey: loadError?.key ?? null,
    reload,
    reloads,
    dialog,
    open(next) {
      clear();
      setDialog(next);
    },
    change,
    async save(action) {
      const saved = dialog;
      setSavedFrom(saved);
      let next: D | null = null;
      const ok = await change(async () => {
        next = (await action()) ?? null;
      });
      if (ok) setDialog((current) => (current === saved ? next : current));
    },
    busy,
    error,
    errorKey,
    savedFrom,
  };
}

/**
 * Verschwindet mit der nach einer Änderung neu geladenen Liste die Zeile mit dem Fokus, geht er auf das zurückgegebene Element,
 * meist den Knopf zum Anlegen, statt verloren. Bei offenem Formular bleibt er dort; das Element liegt dann hinter dem Dialog.
 */
export function useRescuedFocus<E extends HTMLElement = HTMLButtonElement>(
  reloads: number,
  formOpen: boolean,
): RefObject<E | null> {
  const target = useRef<E>(null);
  const rescue = useEffectEvent(() => {
    if (!formOpen && document.activeElement === document.body) target.current?.focus();
  });
  useEffect(() => {
    if (reloads > 0) rescue();
  }, [reloads]);
  return target;
}
