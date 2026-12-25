import { fireEvent, screen } from '@testing-library/react';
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

test('meldet Klicks außerhalb und hält sie von der Seite fern, nicht aber Markieren über den Rand', async () => {
  const onClickOutside = vi.fn();
  const onBehind = vi.fn();
  await renderWithI18n(
    <>
      <button type="button" onClick={onBehind}>
        Dahinter
      </button>
      <Dialog title="Titel" onClose={vi.fn()} onClickOutside={onClickOutside}>
        <input aria-label="Feld" />
      </Dialog>
    </>,
  );
  const field = screen.getByLabelText('Feld');
  // Innen gedrückt, außerhalb losgelassen: Der Klick trifft den gemeinsamen Vorfahren.
  fireEvent.mouseDown(field);
  fireEvent.click(document.body);
  expect(onClickOutside).not.toHaveBeenCalled();
  const behind = screen.getByText('Dahinter');
  fireEvent.mouseDown(behind);
  fireEvent.click(behind);
  expect(onClickOutside).toHaveBeenCalledTimes(1);
  expect(onBehind).not.toHaveBeenCalled();
});
