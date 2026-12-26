import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
  useRef,
  useState,
  type JSX,
  type ReactNode,
} from 'react';
import { ApiError, apiFetch, onSessionRequired } from '../api/client';

export interface Account {
  id: string;
  login: string;
  displayName: string;
  isAdmin: boolean;
}

export interface SessionValue {
  account: Account | null;
  loading: boolean;
  /** Die Sitzung ließ sich nicht prüfen (Serverfehler, Netz); nicht dasselbe wie „nicht angemeldet“. */
  failed: boolean;
  login(login: string, password: string): Promise<void>;
  logout(): Promise<void>;
  refresh(): Promise<void>;
}

/** Abstand zur zweiten Frage: So lange darf das Cookie der neuen Sitzung nach einem Passwortwechsel unterwegs sein. */
const SECOND_CHECK_MS = 1000;

const SessionContext = createContext<SessionValue | null>(null);

/** Liefert das eigene Konto oder `null` bei 401; andere Fehler (500, Netz) gehen an den Aufrufer. */
async function loadAccount(): Promise<Account | null> {
  try {
    return await apiFetch<Account>('GET', '/api/v1/session');
  } catch (error) {
    // Keine Sitzung ist der Normalfall vor der Anmeldung.
    if (error instanceof ApiError && error.status === 401) return null;
    throw error;
  }
}

export function SessionProvider(props: { children: ReactNode }): JSX.Element {
  const [account, showAccount] = useState<Account | null>(null);
  /** Zuletzt gesetztes Konto, für die Prüfung außerhalb des Renderns. */
  const current = useRef<Account | null>(null);
  const setAccount = useCallback((next: Account | null) => {
    current.current = next;
    showAccount(next);
  }, []);
  const check = useRef<Promise<boolean> | null>(null);
  const [loading, setLoading] = useState(true);
  const [failed, setFailed] = useState(false);

  const refresh = useCallback(async () => {
    try {
      setAccount(await loadAccount());
      setFailed(false);
    } catch {
      setAccount(null);
      setFailed(true);
    } finally {
      setLoading(false);
    }
  }, [setAccount]);

  useEffect(() => {
    let active = true;
    loadAccount()
      .then((loaded) => {
        if (active) setAccount(loaded);
      })
      .catch(() => {
        if (active) setFailed(true);
      })
      .finally(() => {
        if (active) setLoading(false);
      });
    return () => {
      active = false;
    };
  }, [setAccount]);

  /**
   * Ein 401 heißt noch nicht, dass die Sitzung zu Ende ist: Neben dem eigenen Passwortwechsel lehnt der Server Anfragen mit dem alten Cookie
   * ab, bis das neue da ist. Erst wenn auch zwei Fragen nach der Sitzung 401 ergeben, das Konto vergessen; sonst verlöre die Seite
   * ungespeicherte Eingaben. Scheitert die Prüfung selbst (Netz, 500), ist nichts bewiesen und das Konto bleibt.
   */
  const checkSession = useCallback(async (): Promise<boolean> => {
    const before = current.current;
    // Eine Anmeldung oder Abmeldung während der Prüfung gilt; ihr Ergebnis ist dann überholt.
    const isOutdated = () => current.current !== before;
    if (before === null) return false;
    for (const wait of [0, SECOND_CHECK_MS]) {
      if (wait > 0) await new Promise((resolve) => setTimeout(resolve, wait));
      if (isOutdated()) return false;
      let found: Account | null;
      try {
        found = await loadAccount();
      } catch {
        return false;
      }
      if (isOutdated()) return false;
      if (found !== null) {
        const isSame = found.id === before.id;
        // Ein anderes Konto (Anmeldung in einem anderen Tab) baut die Seite neu auf, siehe `RequireSession`.
        if (!isSame) setAccount(found);
        return isSame;
      }
    }
    // `RequireSession` führt nun zur Anmeldung, und die Anmeldeseite leitet nicht mehr weiter.
    setAccount(null);
    return false;
  }, [setAccount]);

  // Gleichzeitige Meldungen teilen sich eine Prüfung.
  useEffect(
    () =>
      onSessionRequired(() => {
        check.current ??= checkSession().finally(() => {
          check.current = null;
        });
        return check.current;
      }),
    [checkSession],
  );

  const login = useCallback(
    async (loginName: string, password: string) => {
      const loggedIn = await apiFetch<Account>('POST', '/api/v1/session', {
        login: loginName,
        password,
      });
      setAccount(loggedIn);
      setFailed(false);
    },
    [setAccount],
  );

  const logout = useCallback(async () => {
    await apiFetch<void>('DELETE', '/api/v1/session');
    setAccount(null);
  }, [setAccount]);

  const value = useMemo(
    () => ({ account, loading, failed, login, logout, refresh }),
    [account, loading, failed, login, logout, refresh],
  );
  return <SessionContext value={value}>{props.children}</SessionContext>;
}

export function useSession(): SessionValue {
  const value = useContext(SessionContext);
  if (value === null) throw new Error('useSession braucht einen SessionProvider');
  return value;
}
