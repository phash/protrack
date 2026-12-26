import { screen, waitFor } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState, type ReactElement } from 'react';
import { Route, Routes } from 'react-router';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { apiFetch } from '../api/client';
import { mockFetch, problem, type MockCall, type MockReply } from '../test/mockFetch';
import { renderApp } from '../test/renderApp';
import { RequireSession } from './RequireSession';
import { useSession } from './SessionContext';

const ADA = { id: 'u1', login: 'ada', displayName: 'Ada', isAdmin: false };
const BOB = { id: 'u2', login: 'bob', displayName: 'Bob', isAdmin: false };
const REQUIRED = problem(401, 'auth.required');
/** Die Prüfung fragt nach etwa einer Sekunde ein zweites Mal. */
const CHECKED = { timeout: 3000 };

/** Seite mit einer Eingabe, einem Lesen, zwei gleichzeitigen Lesen und einem Schreiben. */
function Page(): ReactElement {
  const { account } = useSession();
  const [results, setResults] = useState<string[]>([]);
  const run = (method: 'GET' | 'POST', path: string) => () => {
    apiFetch<{ text: string }>(method, path).then(
      (r) => setResults((old) => [...old, r.text]),
      (e: unknown) => setResults((old) => [...old, String((e as Error).message)]),
    );
  };
  return (
    <>
      <p>Konto {account?.login}</p>
      <input aria-label="Entwurf" />
      <button onClick={run('GET', '/a')}>Lesen</button>
      <button
        onClick={() => {
          run('GET', '/a')();
          run('GET', '/b')();
          run('GET', '/c')();
        }}
      >
        Alles lesen
      </button>
      <button onClick={run('POST', '/a')}>Schreiben</button>
      <output>{results.join('|')}</output>
    </>
  );
}

/** Beantwortet die erste Frage nach der Sitzung mit Ada, die folgenden der Reihe nach mit `later`, die letzte immer wieder. */
function server(
  later: (MockReply | 'offline')[],
  other: (call: MockCall, nth: number) => MockReply,
) {
  let asked = 0;
  const seen = new Map<string, number>();
  const { calls } = mockFetch((call) => {
    if (call.path === '/api/v1/session') {
      asked += 1;
      if (asked === 1) return { json: ADA };
      const reply = later[Math.min(asked - 2, later.length - 1)] ?? REQUIRED;
      if (reply === 'offline') throw new TypeError('Failed to fetch');
      return reply;
    }
    const nth = (seen.get(call.path) ?? 0) + 1;
    seen.set(call.path, nth);
    return other(call, nth);
  });
  return {
    count: (path: string) => calls.filter((c) => c.path === path).length,
    /** Fragen nach der Sitzung ohne die beim Laden der Seite. */
    checks: () => calls.filter((c) => c.path === '/api/v1/session').length - 1,
  };
}

async function openPage() {
  await renderApp(
    <Routes>
      <Route path="/anmelden" element={<p>Anmeldeseite</p>} />
      <Route element={<RequireSession />}>
        <Route path="/seite" element={<Page />} />
      </Route>
    </Routes>,
    '/seite',
  );
  const user = userEvent.setup();
  await user.type(await screen.findByLabelText('Entwurf'), 'ungespeichert');
  return user;
}

const click = (user: ReturnType<typeof userEvent.setup>, name: string) =>
  user.click(screen.getByRole('button', { name }));

function expectSamePage(): void {
  expect(screen.getByLabelText('Entwurf')).toHaveValue('ungespeichert');
  expect(screen.getByText('Konto ada')).toBeInTheDocument();
}

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => {
  document.cookie = 'XSRF-TOKEN=; Max-Age=0; path=/';
  vi.unstubAllGlobals();
});

test('lebt die Sitzung weiter, bleibt die Seite und das Lesen wird einmal wiederholt', async () => {
  const s = server([{ json: ADA }], (_, nth) => (nth === 1 ? REQUIRED : { json: { text: 'da' } }));
  const user = await openPage();
  await click(user, 'Lesen');
  await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent('da'));
  expectSamePage();
  expect([s.count('/a'), s.checks()]).toEqual([2, 1]);
});

test('kommt das neue Cookie erst nach der ersten Frage an, zählt die zweite', async () => {
  const s = server([REQUIRED, { json: ADA }], (_, nth) =>
    nth === 1 ? REQUIRED : { json: { text: 'da' } },
  );
  const user = await openPage();
  await click(user, 'Lesen');
  await waitFor(() => expect(s.checks()).toBe(1));
  expectSamePage();
  await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent('da'), CHECKED);
  expectSamePage();
  expect([s.count('/a'), s.checks()]).toEqual([2, 2]);
});

test('eine beendete Sitzung führt nach zwei Fragen zur Anmeldung', async () => {
  const s = server([REQUIRED], () => REQUIRED);
  const user = await openPage();
  await click(user, 'Lesen');
  expect(await screen.findByText('Anmeldeseite', {}, CHECKED)).toBeInTheDocument();
  expect(screen.getByTestId('location')).toHaveTextContent('/anmelden?weiter=%2Fseite');
  expect([s.count('/a'), s.checks()]).toEqual([1, 2]);
});

test('gleichzeitige Ablehnungen teilen sich eine Prüfung', async () => {
  const s = server([REQUIRED, { json: ADA }], (call, nth) =>
    nth === 1 ? REQUIRED : { json: { text: call.path } },
  );
  const user = await openPage();
  await click(user, 'Alles lesen');
  await waitFor(
    () => expect(screen.getByRole('status').textContent.split('|')).toHaveLength(3),
    CHECKED,
  );
  expect(screen.getByRole('status').textContent.split('|').sort()).toEqual(['/a', '/b', '/c']);
  expect(s.checks()).toBe(2);
});

test('wird auch die Wiederholung abgelehnt, zeigt sich der Fehler ohne neue Prüfung', async () => {
  const s = server([{ json: ADA }], () => REQUIRED);
  const user = await openPage();
  await click(user, 'Lesen');
  await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent('401 auth.required'));
  expectSamePage();
  expect([s.count('/a'), s.checks()]).toEqual([2, 1]);
});

test('ein abgelehntes Schreiben zeigt seinen Fehler, wird nicht wiederholt, und das Formular bleibt', async () => {
  const s = server([{ json: ADA }], () => REQUIRED);
  const user = await openPage();
  await click(user, 'Schreiben');
  await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent('401 auth.required'));
  await waitFor(() => expect(s.checks()).toBe(1));
  expectSamePage();
  expect(s.count('/a')).toBe(1);
});

test('fällt das Netz während der Prüfung aus, bleibt die Seite; das nächste 401 prüft neu', async () => {
  const s = server(['offline', REQUIRED], () => REQUIRED);
  const user = await openPage();
  await click(user, 'Lesen');
  await waitFor(() => expect(screen.getByRole('status')).toHaveTextContent('401 auth.required'));
  expectSamePage();
  expect([s.count('/a'), s.checks()]).toEqual([1, 1]);
  await click(user, 'Lesen');
  expect(await screen.findByText('Anmeldeseite', {}, CHECKED)).toBeInTheDocument();
});

test('ist inzwischen ein anderes Konto angemeldet, beginnt die Seite neu und nichts wird wiederholt', async () => {
  const s = server([{ json: BOB }], () => REQUIRED);
  const user = await openPage();
  await click(user, 'Lesen');
  expect(await screen.findByText('Konto bob')).toBeInTheDocument();
  expect(screen.getByLabelText('Entwurf')).toHaveValue('');
  expect(screen.getByRole('status')).toHaveTextContent('');
  expect(s.count('/a')).toBe(1);
});

test('ohne Konto prüft niemand noch einmal', async () => {
  const { calls } = mockFetch(() => REQUIRED);
  await renderApp(<p>offen</p>);
  await waitFor(() => expect(calls).toHaveLength(1));
  await expect(apiFetch('GET', '/a')).rejects.toMatchObject({ status: 401 });
  expect(calls.map((c) => c.path)).toEqual(['/api/v1/session', '/a']);
});
