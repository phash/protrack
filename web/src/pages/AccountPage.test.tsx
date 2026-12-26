import { screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, expect, test, vi } from 'vitest';
import { Route, Routes } from 'react-router';
import { mockFetch, problem, type MockReply } from '../test/mockFetch';
import { renderApp } from '../test/renderApp';
import { EXPIRED, REVOKED, token } from '../test/tokens';
import { AccountPage } from './AccountPage';

afterEach(() => vi.unstubAllGlobals());

const ADA = { id: 'u1', login: 'ada', displayName: 'Ada Lovelace', isAdmin: false };

function page() {
  return (
    <Routes>
      <Route path="/konto" element={<AccountPage />} />
      <Route path="/anmelden" element={<p>Anmeldeseite</p>} />
    </Routes>
  );
}

test('account page changes password', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  const { calls } = mockFetch((call) => (call.method === 'PUT' ? { status: 204 } : { json: ADA }));
  await renderApp(page(), '/konto');
  expect(await screen.findByText('Ada Lovelace')).toBeInTheDocument();
  const user = userEvent.setup();
  await user.type(screen.getByLabelText('Bisheriges Passwort'), 'altes-passwort-12');
  await user.type(screen.getByLabelText('Neues Passwort'), 'neues-passwort-123');
  await user.type(screen.getByLabelText('Neues Passwort wiederholen'), 'neues-passwort-123');
  await user.click(screen.getByRole('button', { name: 'Passwort ändern' }));
  expect(await screen.findByRole('status')).toHaveTextContent('Das Passwort wurde geändert.');
  const put = calls.find((c) => c.method === 'PUT');
  expect(put).toMatchObject({
    path: '/api/v1/session/password',
    body: { oldPassword: 'altes-passwort-12', newPassword: 'neues-passwort-123' },
  });
});

test('account page zeigt password.wrongOld übersetzt', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  mockFetch((call) => (call.method === 'PUT' ? problem(400, 'password.wrongOld') : { json: ADA }));
  await renderApp(page(), '/konto');
  const user = userEvent.setup();
  await user.type(await screen.findByLabelText('Bisheriges Passwort'), 'falsch-falsch-12');
  await user.type(screen.getByLabelText('Neues Passwort'), 'neues-passwort-123');
  await user.type(screen.getByLabelText('Neues Passwort wiederholen'), 'neues-passwort-123');
  await user.click(screen.getByRole('button', { name: 'Passwort ändern' }));
  expect(await screen.findByRole('alert')).toHaveTextContent('Das bisherige Passwort ist falsch.');
});

test('account page meldet ab und führt zur Anmeldung', async () => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  const { calls } = mockFetch((call) =>
    call.method === 'DELETE' ? { status: 204 } : { json: ADA },
  );
  await renderApp(page(), '/konto');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Abmelden' }));
  expect(await screen.findByText('Anmeldeseite')).toBeInTheDocument();
  expect(calls.some((c) => c.method === 'DELETE')).toBe(true);
});

test('account page verlinkt die Projekte für jeden Angemeldeten', async () => {
  mockFetch(() => ({ json: ADA }));
  await renderApp(page(), '/konto');
  expect(await screen.findByRole('link', { name: 'Projekte' })).toHaveAttribute(
    'href',
    '/projekte',
  );
});

test('account page verlinkt die Typen nur für Administratoren', async () => {
  mockFetch(() => ({ json: { ...ADA, isAdmin: true } }));
  const { unmount } = await renderApp(page(), '/konto');
  expect(await screen.findByRole('link', { name: 'Typen verwalten' })).toHaveAttribute(
    'href',
    '/verwaltung/typen',
  );
  unmount();
  mockFetch(() => ({ json: ADA }));
  await renderApp(page(), '/konto');
  expect(await screen.findByRole('link', { name: 'Projekte' })).toBeInTheDocument();
  expect(screen.queryByRole('link', { name: 'Typen verwalten' })).toBeNull();
});

test('account page verlinkt die Felder nur für Administratoren', async () => {
  mockFetch(() => ({ json: { ...ADA, isAdmin: true } }));
  const { unmount } = await renderApp(page(), '/konto');
  expect(await screen.findByRole('link', { name: 'Workflows verwalten' })).toHaveAttribute(
    'href',
    '/verwaltung/workflows',
  );
  expect(await screen.findByRole('link', { name: 'Felder verwalten' })).toHaveAttribute(
    'href',
    '/verwaltung/felder',
  );
  unmount();
  mockFetch(() => ({ json: ADA }));
  await renderApp(page(), '/konto');
  expect(await screen.findByRole('link', { name: 'Projekte' })).toBeInTheDocument();
  expect(screen.queryByRole('link', { name: 'Felder verwalten' })).toBeNull();
});

test('account page verlinkt die Suche für jeden Angemeldeten', async () => {
  mockFetch(() => ({ json: ADA }));
  await renderApp(page(), '/konto');
  expect(await screen.findByRole('link', { name: 'Suche' })).toHaveAttribute('href', '/suche');
});

/** Konto mit zwei gültigen, einem abgelaufenen und einem widerrufenen Token. */
function withTokens(tokens: () => MockReply) {
  document.cookie = 'XSRF-TOKEN=t; path=/';
  return mockFetch((call) => {
    if (call.method === 'PUT') return { status: 204 };
    return call.path === '/api/v1/tokens' ? tokens() : { json: ADA };
  });
}
const TWO_VALID = [token({ id: 'a' }), token({ id: 'b' }), EXPIRED, REVOKED];

async function changePassword(user: ReturnType<typeof userEvent.setup>) {
  await user.type(screen.getByLabelText('Bisheriges Passwort'), 'altes-passwort-12');
  await user.type(screen.getByLabelText('Neues Passwort'), 'neues-passwort-123');
  await user.type(screen.getByLabelText('Neues Passwort wiederholen'), 'neues-passwort-123');
  await user.click(screen.getByRole('button', { name: 'Passwort ändern' }));
}

test('account page verlinkt die Zugangstokens', async () => {
  withTokens(() => ({ json: [] }));
  await renderApp(page(), '/konto');
  expect(await screen.findByRole('link', { name: 'Zugangstokens' })).toHaveAttribute(
    'href',
    '/konto/tokens',
  );
});

test('Passwortwechsel zählt die gültigen Tokens und behält sie ohne Haken', async () => {
  const { calls } = withTokens(() => ({ json: TWO_VALID }));
  await renderApp(page(), '/konto');
  const box = await screen.findByRole('checkbox', { name: /Zugangstokens widerrufen.*gültig: 2/ });
  expect(box).not.toBeChecked();
  await changePassword(userEvent.setup());
  expect(await screen.findByRole('status')).toHaveTextContent(
    'Das Passwort wurde geändert. Ihre Zugangstokens gelten weiter.',
  );
  expect(calls.find((c) => c.method === 'PUT')?.body).toMatchObject({ revokeTokens: false });
});

test('Passwortwechsel mit Haken widerruft alle, sagt es und zählt neu', async () => {
  let isRevoked = false;
  const { calls } = withTokens(() => ({ json: isRevoked ? [REVOKED] : TWO_VALID }));
  await renderApp(page(), '/konto');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('checkbox', { name: /gültig: 2/ }));
  isRevoked = true;
  await changePassword(user);
  expect(await screen.findByRole('status')).toHaveTextContent(
    'Alle Ihre Zugangstokens sind widerrufen.',
  );
  expect(calls.find((c) => c.method === 'PUT')?.body).toMatchObject({ revokeTokens: true });
  expect(await screen.findByText('Sie haben zurzeit keine gültigen Zugangstokens.')).toBeVisible();
  expect(screen.queryByRole('checkbox')).toBeNull();
});

test('lässt sich die Zahl nicht laden, bleibt die Wahl', async () => {
  withTokens(() => problem(500, 'server.error'));
  await renderApp(page(), '/konto');
  expect(await screen.findByText(/Zahl der gültigen Tokens ließ sich nicht laden/)).toBeVisible();
  expect(
    screen.getByRole('checkbox', { name: 'Auch alle Zugangstokens widerrufen' }),
  ).toBeEnabled();
});
