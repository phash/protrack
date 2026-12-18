import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, test, vi } from 'vitest';
import { Route, Routes } from 'react-router';
import { mockFetch, problem } from '../test/mockFetch';
import { renderApp } from '../test/renderApp';
import { LoginPage } from './LoginPage';

afterEach(() => vi.unstubAllGlobals());

const ADA = { id: 'u1', login: 'ada', displayName: 'Ada Lovelace', isAdmin: false };

function page() {
  return (
    <Routes>
      <Route path="/anmelden" element={<LoginPage />} />
      <Route path="/konto" element={<p>Kontoseite</p>} />
      <Route path="/verwaltung/konten" element={<p>Verwaltungsseite</p>} />
    </Routes>
  );
}

async function fillAndSubmit(): Promise<void> {
  const user = userEvent.setup();
  await user.type(await screen.findByLabelText('Anmeldename'), 'ada');
  await user.type(screen.getByLabelText('Passwort'), 'geheimes-passwort');
  await user.click(screen.getByRole('button', { name: 'Anmelden' }));
}

test('login page shows translated auth.invalid on 401', async () => {
  mockFetch((call) =>
    call.method === 'POST' ? problem(401, 'auth.invalid') : problem(401, 'auth.required'),
  );
  await renderApp(page(), '/anmelden');
  await fillAndSubmit();
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'Anmeldename oder Passwort ist falsch.',
  );
  expect(screen.getByRole('button', { name: 'Anmelden' })).toBeEnabled();
});

test('login redirects to weiter parameter', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  const { calls } = mockFetch((call) =>
    call.method === 'POST' ? { json: ADA } : problem(401, 'auth.required'),
  );
  await renderApp(page(), '/anmelden?weiter=/verwaltung/konten');
  await fillAndSubmit();
  expect(await screen.findByText('Verwaltungsseite')).toBeInTheDocument();
  const post = calls.find((c) => c.method === 'POST');
  expect(post?.body).toEqual({ login: 'ada', password: 'geheimes-passwort' });
});

test('login ohne weiter führt zum Konto und fremde Ziele werden ignoriert', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  mockFetch((call) => (call.method === 'POST' ? { json: ADA } : problem(401, 'auth.required')));
  await renderApp(page(), '/anmelden?weiter=//evil.example');
  await fillAndSubmit();
  await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/konto'));
});

test('angemeldete Person wird von /anmelden weitergeleitet', async () => {
  mockFetch(() => ({ json: ADA }));
  await renderApp(page(), '/anmelden');
  expect(await screen.findByText('Kontoseite')).toBeInTheDocument();
});

test.each(['/\t/evil', '/\\evil', '//evil.example', 'https://evil.example', '/\nevil'])(
  'login ignoriert unsicheres Ziel %j',
  async (target) => {
    document.cookie = 'XSRF-TOKEN=t; path=/';
    mockFetch((call) => (call.method === 'POST' ? { json: ADA } : problem(401, 'auth.required')));
    await renderApp(page(), `/anmelden?weiter=${encodeURIComponent(target)}`);
    await fillAndSubmit();
    await waitFor(() => expect(screen.getByTestId('location')).toHaveTextContent('/konto'));
  },
);

test('login erlaubt Pfad mit Suchparameter', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  mockFetch((call) => (call.method === 'POST' ? { json: ADA } : problem(401, 'auth.required')));
  await renderApp(page(), `/anmelden?weiter=${encodeURIComponent('/verwaltung/konten?x=1')}`);
  await fillAndSubmit();
  await waitFor(() =>
    expect(screen.getByTestId('location')).toHaveTextContent('/verwaltung/konten?x=1'),
  );
});
