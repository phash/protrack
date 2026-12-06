import { screen } from '@testing-library/react';
import { expect, test } from 'vitest';
import { App } from './App';
import { renderWithI18n } from './test/renderWithI18n';

test('App zeigt den Titel aus dem Katalog und ihre Kinder in der main-Landmarke', async () => {
  await renderWithI18n(
    <App>
      <span data-testid="child" />
    </App>,
  );
  expect(screen.getAllByRole('main')).toHaveLength(1);
  expect(screen.getByRole('main')).toContainElement(screen.getByTestId('child'));
  expect(screen.getByRole('heading', { level: 1, name: 'ProTrack' })).toBeInTheDocument();
});
