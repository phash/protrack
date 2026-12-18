import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, test, vi } from 'vitest';
import { Route, Routes } from 'react-router';
import { mockFetch, problem } from '../test/mockFetch';
import { renderApp } from '../test/renderApp';
import { SetPasswordPage } from './SetPasswordPage';

afterEach(() => vi.unstubAllGlobals());

function page() {
  return (
    <Routes>
      <Route path="/passwort-setzen/:token" element={<SetPasswordPage />} />
    </Routes>
  );
}

test('set password page shows login from link and rejects mismatching confirmation without request', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  const { calls } = mockFetch(() => ({ json: { login: 'ada', purpose: 'INVITE' } }));
  await renderApp(page(), '/passwort-setzen/tok-1', false);
  expect(await screen.findByText('ada')).toBeInTheDocument();
  expect(calls.map((c) => `${c.method} ${c.path}`)).toEqual(['GET /api/v1/password-links/tok-1']);

  const user = userEvent.setup();
  await user.type(screen.getByLabelText('Neues Passwort'), 'ein-langes-passwort-1');
  await user.type(screen.getByLabelText('Passwort wiederholen'), 'ein-langes-passwort-2');
  await user.click(screen.getByRole('button', { name: 'Passwort setzen' }));
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'Die beiden Passwörter stimmen nicht überein.',
  );
  expect(calls.filter((c) => c.method === 'POST')).toEqual([]);
});

test('set password page shows link.invalid text on 410', async () => {
  mockFetch(() => problem(410, 'link.invalid'));
  await renderApp(page(), '/passwort-setzen/alt', false);
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'Der Link ist ungültig, abgelaufen oder schon benutzt.',
  );
  expect(screen.queryByLabelText('Neues Passwort')).not.toBeInTheDocument();
});

test('set password page sendet das Passwort und zeigt danach den Weg zur Anmeldung', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  const { calls } = mockFetch((call) =>
    call.method === 'POST' ? { status: 204 } : { json: { login: 'ada', purpose: 'RESET' } },
  );
  await renderApp(page(), '/passwort-setzen/tok-2', false);
  const user = userEvent.setup();
  await user.type(await screen.findByLabelText('Neues Passwort'), 'ein-langes-passwort-1');
  await user.type(screen.getByLabelText('Passwort wiederholen'), 'ein-langes-passwort-1');
  await user.click(screen.getByRole('button', { name: 'Passwort setzen' }));
  expect(await screen.findByRole('status')).toHaveTextContent('Das Passwort ist gesetzt.');
  expect(screen.getByRole('link', { name: 'Zur Anmeldung' })).toHaveAttribute('href', '/anmelden');
  const post = calls.find((c) => c.method === 'POST');
  expect(post).toMatchObject({
    path: '/api/v1/password-links/tok-2',
    body: { password: 'ein-langes-passwort-1' },
  });
});
