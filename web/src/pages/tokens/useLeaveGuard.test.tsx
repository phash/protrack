import { act, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { expect, test, vi } from 'vitest';
import { Route, Routes, useNavigate } from 'react-router';
import { renderApp } from '../../test/renderApp';
import { useLeaveGuard } from './useLeaveGuard';

const onAttempt = vi.fn();

function Guarded() {
  const guard = useLeaveGuard(onAttempt);
  const navigate = useNavigate();
  return (
    <>
      <button
        onClick={() => {
          guard.arm();
          guard.release();
        }}
      >
        Kurz sperren
      </button>
      <button onClick={guard.arm}>Sperren</button>
      <button onClick={guard.release}>Freigeben</button>
      <button onClick={() => void navigate(-1)}>Zurück</button>
    </>
  );
}

function Start() {
  const navigate = useNavigate();
  return <button onClick={() => void navigate('/seite')}>Weiter</button>;
}

async function open() {
  onAttempt.mockClear();
  await renderApp(
    <Routes>
      <Route path="/" element={<Start />} />
      <Route path="/seite" element={<Guarded />} />
    </Routes>,
    '/',
    false,
  );
  const user = userEvent.setup();
  const press = async (name: string) => {
    await user.click(screen.getByRole('button', { name }));
    await act(async () => Promise.resolve());
  };
  await press('Weiter');
  return press;
}

test('Freigeben vor dem ersten Effekt lässt keinen Eintrag im Verlauf zurück', async () => {
  const press = await open();
  await press('Kurz sperren');
  await press('Zurück');
  expect(screen.getByRole('button', { name: 'Weiter' })).toBeInTheDocument();
  expect(onAttempt).not.toHaveBeenCalled();
});

test('hält Zurück auf und lässt nach dem Freigeben keinen Eintrag zurück', async () => {
  const press = await open();
  await press('Sperren');
  await press('Zurück');
  expect(onAttempt).toHaveBeenCalledTimes(1);
  await press('Freigeben');
  await press('Zurück');
  expect(screen.getByRole('button', { name: 'Weiter' })).toBeInTheDocument();
});
