import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useMemo,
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
  const [account, setAccount] = useState<Account | null>(null);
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
  }, []);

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
  }, []);

  // Endet die Sitzung auf dem Server (Ablauf, Sperre, Passwort über Link), meldet jede Anfrage 401 `auth.required`;
  // dann das Konto vergessen, damit `RequireSession` zur Anmeldung führt und die Anmeldeseite nicht mehr weiterleitet.
  useEffect(() => onSessionRequired(() => setAccount(null)), []);

  const login = useCallback(async (loginName: string, password: string) => {
    const loggedIn = await apiFetch<Account>('POST', '/api/v1/session', {
      login: loginName,
      password,
    });
    setAccount(loggedIn);
    setFailed(false);
  }, []);

  const logout = useCallback(async () => {
    await apiFetch<void>('DELETE', '/api/v1/session');
    setAccount(null);
  }, []);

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
