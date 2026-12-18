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
import { ApiError, apiFetch } from '../api/client';

export interface Account {
  id: string;
  login: string;
  displayName: string;
  isAdmin: boolean;
}

export interface SessionValue {
  account: Account | null;
  loading: boolean;
  login(login: string, password: string): Promise<void>;
  logout(): Promise<void>;
  refresh(): Promise<void>;
}

const SessionContext = createContext<SessionValue | null>(null);

async function loadAccount(): Promise<Account | null> {
  try {
    return await apiFetch<Account>('GET', '/api/v1/session');
  } catch (error) {
    // Keine Sitzung ist der Normalfall vor der Anmeldung; andere Fehler gelten ebenfalls als nicht angemeldet.
    if (error instanceof ApiError) return null;
    throw error;
  }
}

export function SessionProvider(props: { children: ReactNode }): JSX.Element {
  const [account, setAccount] = useState<Account | null>(null);
  const [loading, setLoading] = useState(true);

  const refresh = useCallback(async () => {
    setAccount(await loadAccount());
    setLoading(false);
  }, []);

  useEffect(() => {
    let active = true;
    void loadAccount().then((loaded) => {
      if (!active) return;
      setAccount(loaded);
      setLoading(false);
    });
    return () => {
      active = false;
    };
  }, []);

  const login = useCallback(async (loginName: string, password: string) => {
    const loggedIn = await apiFetch<Account>('POST', '/api/v1/session', {
      login: loginName,
      password,
    });
    setAccount(loggedIn);
  }, []);

  const logout = useCallback(async () => {
    await apiFetch<void>('DELETE', '/api/v1/session');
    setAccount(null);
  }, []);

  const value = useMemo(
    () => ({ account, loading, login, logout, refresh }),
    [account, loading, login, logout, refresh],
  );
  return <SessionContext value={value}>{props.children}</SessionContext>;
}

export function useSession(): SessionValue {
  const value = useContext(SessionContext);
  if (value === null) throw new Error('useSession braucht einen SessionProvider');
  return value;
}
