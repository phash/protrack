import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { expect, test, vi } from 'vitest';
import { renderWithI18n } from '../test/renderWithI18n';
import { Dialog } from './Dialog';

test('Dialog is labelled, takes focus and closes on Escape', async () => {
  const onClose = vi.fn();
  await renderWithI18n(
    <Dialog title="Titel" onClose={onClose}>
      <button type="button">Eins</button>
    </Dialog>,
  );
  const dialog = screen.getByRole('dialog', { name: 'Titel' });
  expect(dialog).toHaveAttribute('aria-modal', 'true');
  expect(dialog).toContainElement(document.activeElement as HTMLElement);
  await userEvent.setup().keyboard('{Escape}');
  expect(onClose).toHaveBeenCalledTimes(1);
});
