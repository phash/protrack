import { StrictMode } from 'react';
import { createRoot } from 'react-dom/client';
import { I18nextProvider } from 'react-i18next';
import { BrowserRouter } from 'react-router';
import { initI18n } from './i18n';
import { AppRoutes } from './routes';
import './index.css';

const i18n = await initI18n('de');
document.title = i18n.t('common:app.title');

createRoot(document.getElementById('root')!).render(
  <StrictMode>
    <I18nextProvider i18n={i18n}>
      <BrowserRouter>
        <AppRoutes />
      </BrowserRouter>
    </I18nextProvider>
  </StrictMode>,
);
