import { useCallback, useEffect, useState } from 'react';
import { apiFetch } from '../../api/client';
import { useErrorText } from '../../api/errorText';
import type { ProjectRef } from './tokenApi';

export interface ProjectList {
  /** null, bis die Liste geladen ist. */
  projects: ProjectRef[] | null;
  error: string | null;
  reload(): void;
}

export function useProjects(path: string): ProjectList {
  const errorText = useErrorText();
  const [projects, setProjects] = useState<ProjectRef[] | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [request, setRequest] = useState(0);

  useEffect(() => {
    let active = true;
    apiFetch<ProjectRef[]>('GET', path)
      .then((loaded) => {
        if (!active) return;
        setProjects(loaded);
        setError(null);
      })
      .catch((e: unknown) => active && setError(errorText(e)));
    return () => {
      active = false;
    };
  }, [path, request, errorText]);

  return { projects, error, reload: useCallback(() => setRequest((n) => n + 1), []) };
}
