import { act, renderHook } from '@testing-library/react';
import type { ReactNode } from 'react';
import { I18nextProvider } from 'react-i18next';
import { expect, test } from 'vitest';
import { ApiError } from '../../api/client';
import { initI18n } from '../../i18n';
import { useAdminAction } from './adminShared';

async function renderAction() {
  const i18n = await initI18n('de');
  const wrapper = (props: { children: ReactNode }) => (
    <I18nextProvider i18n={i18n}>{props.children}</I18nextProvider>
  );
  return renderHook(() => useAdminAction(), { wrapper });
}

test('busy bleibt gesetzt, bis alle laufenden Aktionen beendet sind', async () => {
  const { result } = await renderAction();
  const finish: (() => void)[] = [];
  const action = () => new Promise<void>((resolve) => finish.push(resolve));
  act(() => {
    void result.current.run(action);
    void result.current.run(action);
  });
  expect(result.current.busy).toBe(true);
  await act(async () => finish[0]?.());
  expect(result.current.busy).toBe(true);
  await act(async () => finish[1]?.());
  expect(result.current.busy).toBe(false);
});

test('ein Fehler nennt neben dem Text auch seinen Schlüssel', async () => {
  const { result } = await renderAction();
  await act(async () => {
    await result.current.run(() => Promise.reject(new ApiError(412, 'field.revisionConflict')));
  });
  expect(result.current.error).toContain('inzwischen geändert');
  expect(result.current.errorKey).toBe('field.revisionConflict');
  act(() => result.current.clear());
  expect(result.current.errorKey).toBeNull();
});
