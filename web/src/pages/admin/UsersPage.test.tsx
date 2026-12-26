import { screen, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { Route, Routes } from 'react-router';
import { mockFetch, problem, type MockCall, type MockReply } from '../../test/mockFetch';
import { renderApp } from '../../test/renderApp';
import { UsersPage } from './UsersPage';

const ROOT = { id: 'r', login: 'root', displayName: 'Root', isAdmin: true };
const ADA = {
  id: 'u1',
  login: 'ada',
  displayName: 'Ada Lovelace',
  status: 'ACTIVE',
  isAdmin: false,
};
const BOB = {
  id: 'u2',
  login: 'bob',
  displayName: 'Bob Baumeister',
  status: 'LOCKED',
  isAdmin: false,
};

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => vi.unstubAllGlobals());

function page() {
  return (
    <Routes>
      <Route path="/verwaltung/konten" element={<UsersPage />} />
    </Routes>
  );
}

function api(extra: (call: MockCall) => MockReply | undefined, users = [ADA, BOB]) {
  return mockFetch((call) => {
    const custom = extra(call);
    if (custom !== undefined) return custom;
    if (call.path === '/api/v1/session') return { json: ROOT };
    if (call.path === '/api/v1/admin/users' && call.method === 'GET') return { json: users };
    return { status: 204 };
  });
}

test('users page lists accounts', async () => {
  api(() => undefined);
  await renderApp(page(), '/verwaltung/konten');
  const row = (await screen.findByText('Ada Lovelace')).closest('tr');
  expect(row).not.toBeNull();
  expect(within(row as HTMLElement).getByText('ada')).toBeInTheDocument();
  expect(within(row as HTMLElement).getByText('aktiv')).toBeInTheDocument();
  const bob = screen.getByText('Bob Baumeister').closest('tr') as HTMLElement;
  expect(within(bob).getByText('gesperrt')).toBeInTheDocument();
});

test('creating a user then issuing a link shows the url once and hides it after closing', async () => {
  const created = {
    id: 'u3',
    login: 'cleo',
    displayName: 'Cleo',
    status: 'INVITED',
    isAdmin: false,
  };
  let users = [ADA];
  const URL_TEXT = 'https://protrack.example/passwort-setzen/GEHEIMES-TOKEN';
  const { calls } = api((call) => {
    if (call.method === 'POST' && call.path === '/api/v1/admin/users') {
      users = [ADA, created];
      return { status: 201, json: created };
    }
    if (call.method === 'POST' && call.path === '/api/v1/admin/users/u3/password-links') {
      return { status: 201, json: { url: URL_TEXT, expiresAt: '2026-12-25T10:00:00Z' } };
    }
    if (call.method === 'GET' && call.path === '/api/v1/admin/users') return { json: users };
    return undefined;
  });
  await renderApp(page(), '/verwaltung/konten');
  const user = userEvent.setup();
  const writeText = vi.spyOn(navigator.clipboard, 'writeText').mockResolvedValue();
  await user.type(await screen.findByLabelText('Anmeldename'), 'cleo');
  await user.type(screen.getByLabelText('Anzeigename'), 'Cleo');
  await user.click(screen.getByRole('button', { name: 'Anlegen' }));
  expect(calls.find((c) => c.method === 'POST')?.body).toEqual({
    login: 'cleo',
    displayName: 'Cleo',
    isAdmin: false,
  });
  await user.click(await screen.findByRole('button', { name: 'Link erzeugen: cleo' }));
  const dialog = await screen.findByRole('dialog', { name: 'Link für cleo' });
  expect(dialog).toHaveAttribute('aria-modal', 'true');
  expect(within(dialog).getByDisplayValue(URL_TEXT)).toBeInTheDocument();
  expect(within(dialog).getByText(/nur jetzt angezeigt/)).toBeInTheDocument();
  await user.click(within(dialog).getByRole('button', { name: 'Kopieren' }));
  expect(writeText).toHaveBeenCalledWith(URL_TEXT);
  await user.click(within(dialog).getByRole('button', { name: 'Schließen' }));
  expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
  expect(document.body.innerHTML).not.toContain('GEHEIMES-TOKEN');
  expect(screen.queryByDisplayValue(URL_TEXT)).not.toBeInTheDocument();
});

test('lock button sends PATCH status LOCKED', async () => {
  const { calls } = api(() => undefined);
  await renderApp(page(), '/verwaltung/konten');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Sperren: ada' }));
  const patch = calls.find((c) => c.method === 'PATCH');
  expect(patch).toMatchObject({ path: '/api/v1/admin/users/u1', body: { status: 'LOCKED' } });
});

test('unlock sends ACTIVE and falls back to INVITED for accounts without password', async () => {
  let patches = 0;
  const { calls } = api((call) => {
    if (call.method === 'PATCH') {
      patches += 1;
      return patches === 1
        ? problem(409, 'user.invalidTransition')
        : { json: { ...BOB, status: 'INVITED' } };
    }
    return undefined;
  });
  await renderApp(page(), '/verwaltung/konten');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Entsperren: bob' }));
  await vi.waitFor(() => expect(calls.filter((c) => c.method === 'PATCH')).toHaveLength(2));
  expect(calls.filter((c) => c.method === 'PATCH').map((c) => c.body)).toEqual([
    { status: 'ACTIVE' },
    { status: 'INVITED' },
  ]);
});

test('admin toggle sends PATCH isAdmin', async () => {
  const { calls } = api(() => undefined);
  await renderApp(page(), '/verwaltung/konten');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Zum Administrator machen: ada' }));
  expect(calls.find((c) => c.method === 'PATCH')).toMatchObject({
    path: '/api/v1/admin/users/u1',
    body: { isAdmin: true },
  });
});

test('lastAdmin error is shown translated', async () => {
  api((call) => (call.method === 'PATCH' ? problem(409, 'user.lastAdmin') : undefined));
  await renderApp(page(), '/verwaltung/konten');
  const user = userEvent.setup();
  await user.click(await screen.findByRole('button', { name: 'Sperren: ada' }));
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'Es muss mindestens ein aktiver Administrator bleiben.',
  );
});

test('Link erzeugen sendet bei zweitem Klick während der Anfrage keinen zweiten POST', async () => {
  const { fetch, calls } = api(() => undefined, [ADA]);
  const answer = fetch.getMockImplementation();
  let release: (() => void) | undefined;
  fetch.mockImplementation((input: RequestInfo | URL, init?: RequestInit) => {
    const reply = answer?.(input, init) as Promise<Response>;
    if (init?.method !== 'POST') return reply;
    return new Promise<Response>((resolve) => {
      release = () =>
        resolve(
          new Response(
            JSON.stringify({
              url: 'https://x/passwort-setzen/T',
              expiresAt: '2026-12-25T10:00:00Z',
            }),
            { status: 201, headers: { 'Content-Type': 'application/json' } },
          ),
        );
    });
  });
  await renderApp(page(), '/verwaltung/konten');
  const user = userEvent.setup();
  const button = await screen.findByRole('button', { name: 'Link erzeugen: ada' });
  await user.click(button);
  await user.click(button);
  expect(calls.filter((c) => c.method === 'POST')).toHaveLength(1);
  release?.();
  expect(await screen.findByRole('dialog', { name: 'Link für ada' })).toBeInTheDocument();
  expect(calls.filter((c) => c.method === 'POST')).toHaveLength(1);
});

test('jedes Konto führt zu seinen Zugangstokens', async () => {
  api(() => undefined);
  await renderApp(page(), '/verwaltung/konten');
  expect(await screen.findByRole('link', { name: 'Zugangstokens: bob' })).toHaveAttribute(
    'href',
    '/verwaltung/konten/u2/tokens',
  );
});
