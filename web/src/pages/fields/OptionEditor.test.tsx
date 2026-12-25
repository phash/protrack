import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { expect, test, vi } from 'vitest';
import { renderWithI18n } from '../../test/renderWithI18n';
import { COLOR } from '../../test/fields';
import type { Field } from './fieldApi';
import { OptionEditor } from './OptionEditor';

const FIELD = COLOR as unknown as Field;

async function renderEditor(more: { field?: Field; current?: Field; error?: string } = {}) {
  const onSave = vi.fn();
  const field = more.field ?? FIELD;
  await renderWithI18n(
    <OptionEditor
      field={field}
      current={more.current ?? field}
      busy={false}
      error={more.error ?? null}
      onSave={onSave}
      onClose={() => undefined}
    />,
  );
  return onSave;
}

const names = () => screen.getAllByRole<HTMLInputElement>('textbox').map((input) => input.value);
const button = (name: string) => screen.getByRole('button', { name });

test('ordnen per Tastatur: Fokus bleibt am verschobenen Wert, die neue Position wird angesagt', async () => {
  const onSave = await renderEditor();
  const user = userEvent.setup();
  button('Nach unten: Rot').focus();
  await user.keyboard('{Enter}');
  expect(names()).toEqual(['Grün', 'Rot', 'Blau']);
  expect(button('Nach unten: Rot')).toHaveFocus();
  expect(screen.getByRole('status')).toHaveTextContent('Rot steht jetzt an Position 2 von 3.');
  await user.keyboard(' ');
  expect(names()).toEqual(['Grün', 'Blau', 'Rot']);
  // Am Ende angekommen: gesperrt, aber der Fokus geht nicht verloren.
  expect(button('Nach unten: Rot')).toHaveFocus();
  expect(button('Nach unten: Rot')).toHaveAttribute('aria-disabled', 'true');
  await user.keyboard('{Enter}');
  expect(names()).toEqual(['Grün', 'Blau', 'Rot']);
  await user.click(button('Speichern'));
  expect(onSave).toHaveBeenCalledWith([
    { id: 'o-green', name: 'Grün', archived: false },
    { id: 'o-blue', name: 'Blau', archived: true },
    { id: 'o-red', name: 'Rot', archived: false },
  ]);
});

test('verwendeter Wert ist nur archivierbar, unbekannte Nutzung wird nicht als „nicht verwendet“ gezeigt', async () => {
  const field = {
    ...FIELD,
    options: FIELD.options.map((o) => (o.id === 'o-green' ? { ...o, inUse: null } : o)),
  };
  const onSave = await renderEditor({ field });
  const user = userEvent.setup();
  expect(button('Löschen: Rot')).toBeDisabled();
  expect(button('Löschen: Rot')).toHaveAccessibleDescription(
    'Verwendet, deshalb nur archivierbar.',
  );
  expect(button('Löschen: Grün')).toBeEnabled();
  expect(button('Löschen: Grün')).toHaveAccessibleDescription(/unbekannt/);
  await user.click(screen.getByRole('checkbox', { name: 'Archiviert: Rot' }));
  expect(screen.getByLabelText('Auswahlwert 1')).toHaveAttribute('readonly');
  await user.click(button('Speichern'));
  expect(onSave.mock.calls[0]?.[0]).toContainEqual({ id: 'o-red', name: 'Rot', archived: true });
});

test('archivierter Wert behält seinen Namen, auch wenn das Archivieren hier erst aufgehoben wird', async () => {
  await renderEditor();
  const blue = screen.getByLabelText('Auswahlwert 3');
  expect(blue).toHaveAttribute('readonly');
  expect(blue).toHaveAccessibleDescription('Ein archivierter Wert behält seinen Namen.');
  await userEvent.click(screen.getByRole('checkbox', { name: 'Archiviert: Blau' }));
  expect(blue).toHaveAttribute('readonly');
  expect(blue).toHaveAccessibleDescription(/Umbenennen geht erst/);
});

test('Umbenennen und danach Archivieren sendet den gespeicherten Namen', async () => {
  const onSave = await renderEditor();
  const user = userEvent.setup();
  await user.type(screen.getByLabelText('Auswahlwert 1'), 'er');
  await user.click(screen.getByRole('checkbox', { name: 'Archiviert: Roter' }));
  await user.click(button('Speichern'));
  expect(onSave.mock.calls[0]?.[0]).toContainEqual({ id: 'o-red', name: 'Rot', archived: true });
});

test('hinzufügen und löschen: neuer Wert ohne ID, gelöschter fehlt und lässt sich zurückholen', async () => {
  const onSave = await renderEditor();
  const user = userEvent.setup();
  await user.click(button('Auswahlwert hinzufügen'));
  expect(screen.getByLabelText('Auswahlwert 4')).toHaveFocus();
  await user.keyboard('Gelb');
  await user.click(button('Löschen: Grün'));
  expect(button('Doch behalten: Grün')).toHaveFocus();
  expect(screen.getByText('Wird beim Speichern gelöscht.')).toBeInTheDocument();
  // Ein gelöschter Wert zählt bei den Positionen nicht mit.
  await user.click(button('Nach unten: Rot'));
  expect(screen.getByRole('status')).toHaveTextContent('Rot steht jetzt an Position 2 von 3.');
  await user.click(button('Speichern'));
  expect(onSave).toHaveBeenLastCalledWith([
    { id: 'o-blue', name: 'Blau', archived: true },
    { id: 'o-red', name: 'Rot', archived: false },
    { name: 'Gelb', archived: false },
  ]);
  await user.click(button('Doch behalten: Grün'));
  expect(button('Löschen: Grün')).toHaveFocus();
  await user.click(button('Speichern'));
  expect(onSave.mock.lastCall?.[0]).toHaveLength(4);
});

test('neuen Wert wieder entfernen: Fokus auf „Auswahlwert hinzufügen“', async () => {
  await renderEditor({ field: { ...FIELD, options: [] } });
  expect(screen.getByText('Es gibt noch keine Auswahlwerte.')).toBeInTheDocument();
  await userEvent.click(button('Auswahlwert hinzufügen'));
  await userEvent.click(button('Löschen: neuer Auswahlwert'));
  expect(button('Auswahlwert hinzufügen')).toHaveFocus();
});

test('wird die Nutzung erst beim Speichern bekannt, nennt der gelöschte Wert den Grund', async () => {
  const current = {
    ...FIELD,
    options: FIELD.options.map((o) => ({ ...o, inUse: true })),
  };
  await renderEditor({ current, error: 'x' });
  expect(within(screen.getByRole('dialog')).getByRole('alert')).toBeInTheDocument();
  expect(button('Löschen: Grün')).toBeDisabled();
});

test('Archivieren und zurücknehmen behält den getippten Namen', async () => {
  const onSave = await renderEditor();
  const user = userEvent.setup();
  await user.type(screen.getByLabelText('Auswahlwert 1'), 'er');
  await user.click(screen.getByRole('checkbox', { name: 'Archiviert: Roter' }));
  expect(screen.getByLabelText('Auswahlwert 1')).toHaveValue('Rot');
  await user.click(screen.getByRole('checkbox', { name: 'Archiviert: Rot' }));
  expect(screen.getByLabelText('Auswahlwert 1')).toHaveValue('Roter');
  await user.click(button('Speichern'));
  expect(onSave.mock.calls[0]?.[0]).toContainEqual({ id: 'o-red', name: 'Roter', archived: false });
});
