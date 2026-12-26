import { useCallback, useEffect, useEffectEvent, useRef } from 'react';
import { useLocation, useNavigate } from 'react-router';

interface LeaveGuard {
  /** Ab jetzt führt „Zurück“ nicht mehr von der Seite. Nur aus einem Klick oder einer Eingabe aufrufen. */
  arm(): void;
  release(): void;
}

const guardOf = (state: unknown): unknown =>
  typeof state === 'object' && state !== null && 'leaveGuard' in state ? state.leaveGuard : null;

/**
 * Hält „Zurück“ und das Neuladen auf, solange etwas verloren ginge. `BrowserRouter` kennt kein Sperren, darum legt `arm` einen zweiten
 * Eintrag mit derselben Adresse in den Verlauf: „Zurück“ trifft zuerst ihn, die Seite bleibt stehen, geht wieder vor und meldet
 * [onAttempt]. `release` nimmt den Eintrag zurück. Gegen einen Sprung um mehrere Einträge auf einmal hilft das nicht.
 */
export function useLeaveGuard(onAttempt: () => void): LeaveGuard {
  const navigate = useNavigate();
  const location = useLocation();
  /** Kennung des eigenen Eintrags; null: nicht gesperrt. */
  const armed = useRef<string | null>(null);
  /** Der eigene Eintrag ist gerade der aktuelle. */
  const isThere = useRef(false);

  const onLocation = useEffectEvent(() => {
    const wasThere = isThere.current;
    isThere.current = armed.current !== null && guardOf(location.state) === armed.current;
    if (armed.current === null || isThere.current || !wasThere) return;
    void navigate(1);
    onAttempt();
  });
  useEffect(() => {
    onLocation();
  }, [location]);

  useEffect(() => {
    function onBeforeUnload(event: BeforeUnloadEvent): void {
      if (armed.current !== null) event.preventDefault();
    }
    window.addEventListener('beforeunload', onBeforeUnload);
    return () => window.removeEventListener('beforeunload', onBeforeUnload);
  }, []);

  function arm(): void {
    if (armed.current !== null) return;
    armed.current = String(Date.now());
    const { pathname, search, hash } = location;
    const state = { ...(location.state as object | null), leaveGuard: armed.current };
    void navigate({ pathname, search, hash }, { state });
  }

  const goBack = useRef(navigate);
  useEffect(() => {
    goBack.current = navigate;
  }, [navigate]);
  const release = useCallback(() => {
    if (armed.current === null) return;
    armed.current = null;
    isThere.current = false;
    // `navigate` legt den Eintrag sofort an; ob der Effekt oben ihn schon gesehen hat, zählt nicht. Nach „Zurück“ steht der Schritt vor
    // schon aus, und dieser folgt ihm.
    void goBack.current(-1);
  }, []);

  return { arm, release };
}
