import { render, type RenderResult } from '@testing-library/react';
import { I18nextProvider } from 'react-i18next';
import { MemoryRouter, useLocation } from 'react-router';
import { initI18n } from '../i18n';
import { SessionProvider } from '../auth/SessionContext';
import type { ReactElement } from 'react';

function LocationProbe(): ReactElement {
  const { pathname, search } = useLocation();
  return <span data-testid="location">{pathname + search}</span>;
}

/** Rendert mit Übersetzung, Router und Sitzung; `data-testid="location"` zeigt den aktuellen Pfad. */
export async function renderApp(
  ui: ReactElement,
  entry = '/',
  withSession = true,
): Promise<RenderResult> {
  const i18n = await initI18n('de');
  const content = withSession ? <SessionProvider>{ui}</SessionProvider> : ui;
  return render(
    <I18nextProvider i18n={i18n}>
      <MemoryRouter initialEntries={[entry]}>
        {content}
        <LocationProbe />
      </MemoryRouter>
    </I18nextProvider>,
  );
}
