import { render, type RenderResult } from '@testing-library/react';
import type { ReactElement } from 'react';
import { I18nextProvider } from 'react-i18next';
import { initI18n } from '../i18n';

export async function renderWithI18n(ui: ReactElement): Promise<RenderResult> {
  const i18n = await initI18n('de');
  return render(<I18nextProvider i18n={i18n}>{ui}</I18nextProvider>);
}
