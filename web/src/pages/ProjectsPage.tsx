import { useEffect, useState, type JSX } from 'react';
import { useTranslation } from 'react-i18next';
import { Link } from 'react-router';
import { apiFetch } from '../api/client';
import { useErrorText } from '../api/errorText';

interface VisibleProject {
  id: string;
  key: string;
  name: string;
  canAdminister: boolean;
  canDeployWorkflows: boolean;
}

/** Die Projekte, die der Benutzer sehen darf; „Einstellungen“ nur, wenn er dort etwas ändern darf. */
export function ProjectsPage(): JSX.Element {
  const { t } = useTranslation(['project', 'search']);
  const errorText = useErrorText();
  const [projects, setProjects] = useState<VisibleProject[] | null>(null);
  const [error, setError] = useState<string | null>(null);

  useEffect(() => {
    let active = true;
    apiFetch<VisibleProject[]>('GET', '/api/v1/projects')
      .then((loaded) => active && setProjects(loaded))
      .catch((e: unknown) => active && setError(errorText(e)));
    return () => {
      active = false;
    };
  }, [errorText]);

  return (
    <section>
      <h2>{t('project:projects.title')}</h2>
      <p>
        <Link to="/konto">{t('project:common.back')}</Link>
      </p>
      {error !== null && <p role="alert">{error}</p>}
      {projects === null ? (
        error === null && <p role="status">{t('project:common.loading')}</p>
      ) : projects.length === 0 ? (
        <p>{t('project:projects.empty')}</p>
      ) : (
        <ul>
          {projects.map((project) => (
            <li key={project.id}>
              {project.name} <small>({project.key})</small>{' '}
              <Link
                to={`/projekte/${encodeURIComponent(project.key)}/suche`}
                aria-label={t('project:common.forName', {
                  action: t('search:page.nav'),
                  name: project.name,
                })}
              >
                {t('search:page.nav')}
              </Link>
              {(project.canAdminister || project.canDeployWorkflows) && (
                <>
                  {' '}
                  <Link
                    to={`/projekte/${encodeURIComponent(project.key)}/einstellungen`}
                    aria-label={t('project:common.forName', {
                      action: t('project:projects.settings'),
                      name: project.name,
                    })}
                  >
                    {t('project:projects.settings')}
                  </Link>
                </>
              )}
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
