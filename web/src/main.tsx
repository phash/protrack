import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { I18nextProvider } from 'react-i18next';
import { App } from './App';
import { GanttSpikePage } from './gantt/GanttSpikePage';
import { initI18n } from './i18n';

const i18n = await initI18n('de');
document.title = i18n.t('common:app.title');

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <I18nextProvider i18n={i18n}>
      <App>
        <GanttSpikePage />
      </App>
    </I18nextProvider>
  </StrictMode>,
);
