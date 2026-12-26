import { act, screen, waitFor, within } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useEffect } from 'react';
import { afterEach, beforeEach, expect, test, vi } from 'vitest';
import { Route, Routes, useNavigate, type NavigateFunction } from 'react-router';
import { RequireSession } from '../../auth/RequireSession';
import { mockFetch, problem, type MockCall, type MockReply } from '../../test/mockFetch';
import { renderApp } from '../../test/renderApp';
import { ADA, EXPIRED, PROJECTS, REVOKED, token, VALID } from '../../test/tokens';
import { AccountPage } from '../AccountPage';
import { TokensPage } from './TokensPage';

/** Erfunden und an der Form als Testwert zu erkennen. */
const SECRET = 'ptk_NUR-EIN-TESTWERT-0123456789';
const TOKENS = '/api/v1/tokens';
const CREATED = token({ id: 'k9', name: 'Bericht-Skript', projectIds: ['p1'] });

let navigate: NavigateFunction;
function Navigator() {
  const current = useNavigate();
  useEffect(() => {
    navigate = current;
  }, [current]);
  return null;
}

beforeEach(() => {
  document.cookie = 'XSRF-TOKEN=t; path=/';
});
afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

function page() {
  return (
    <>
      <Navigator />
      <Routes>
        <Route path="/anmelden" element={<p>Anmeldeseite</p>} />
        <Route element={<RequireSession />}>
          <Route path="/vorher" element={<p>Vorige Seite</p>} />
          <Route path="/konto" element={<AccountPage />} />
          <Route path="/konto/tokens" element={<TokensPage />} />
        </Route>
      </Routes>
    </>
  );
}

/** Server mit den Tokens aus `list`; `extra` geht vor. */
async function open(
  extra: (call: MockCall) => MockReply | Promise<MockReply> | undefined = () => undefined,
  list: unknown[] = [VALID, EXPIRED, REVOKED],
) {
  const { calls } = mockFetch((call) => {
    const custom = extra(call);
    if (custom !== undefined) return custom;
    if (call.path === '/api/v1/session') return { json: ADA };
    if (call.path === '/api/v1/projects') return { json: PROJECTS };
    if (call.path === TOKENS && call.method === 'GET') return { json: list };
    if (call.path === TOKENS) return { status: 201, json: { token: CREATED, secret: SECRET } };
    return { status: 204 };
  });
  const user = userEvent.setup();
  const view = await renderApp(page(), '/vorher');
  await screen.findByText('Vorige Seite');
  act(() => void navigate('/konto/tokens'));
  await screen.findByRole('heading', { name: 'Zugangstokens' });
  return { calls, user, view, posts: () => calls.filter((c) => c.method === 'POST') };
}

type User = ReturnType<typeof userEvent.setup>;
const press = (user: User, name: string | RegExp) =>
  user.click(screen.getByRole('button', { name }));

async function openForm(user: User) {
  await user.click(await screen.findByRole('button', { name: 'Token anlegen' }));
  const dialog = screen.getByRole('dialog', { name: 'Zugangstoken anlegen' });
  await within(dialog).findByRole('checkbox', { name: 'Pilot (PT)' });
  return dialog;
}

async function submit(user: User) {
  const dialog = await openForm(user);
  await user.type(within(dialog).getByLabelText('Name'), 'Bericht-Skript');
  await user.click(within(dialog).getByRole('checkbox', { name: 'Pilot (PT)' }));
  await user.click(within(dialog).getByRole('button', { name: 'Anlegen' }));
}

async function showSecret(user: User) {
  await submit(user);
  return screen.findByRole('alertdialog', { name: /Bericht-Skript/ });
}

/** Was in der Seite und im Web-Speicher steht. Adresse und Verlauf prüft `tokens.spec.ts`, denn `MemoryRouter` lässt beide unberührt. */
function traces(): string {
  return [
    document.documentElement.outerHTML,
    ...[...document.querySelectorAll('input, textarea')].map((e) => (e as HTMLInputElement).value),
    JSON.stringify({ ...localStorage }),
    JSON.stringify({ ...sessionStorage }),
    document.cookie,
  ].join('\n');
}

test('Liste zeigt Umfang und Ablauf, abgelaufene und widerrufene getrennt', async () => {
  await open();
  const valid = await screen.findByRole('list', { name: 'Gültig' });
  const item = within(valid).getByRole('listitem');
  expect(item).toHaveTextContent('Nachtlauf');
  await waitFor(() => expect(item).toHaveTextContent('Pilot (PT)'));
  expect(item).toHaveTextContent('Ansehen, Bearbeiten');
  expect(item).toHaveTextContent('nicht sichtbar: 1');
  expect(item).toHaveTextContent('Zuletzt benutzt25.12.2026');
  expect(within(item).getByRole('button', { name: 'Widerrufen: Nachtlauf' })).toBeInTheDocument();
  const ended = screen.getByRole('list', { name: 'Abgelaufen oder widerrufen' });
  expect(ended).toHaveTextContent('abgelaufen am');
  expect(ended).toHaveTextContent('widerrufen am');
  expect(ended).toHaveTextContent('noch nie in einem Projekt');
  // Auch ein abgelaufener lässt sich widerrufen, ein widerrufener nicht noch einmal.
  expect(
    within(ended)
      .getAllByRole('button')
      .map((b) => b.getAttribute('aria-label')),
  ).toEqual(['Widerrufen: Alt']);
});

test('ob ein Token gilt, sagt der Server, auch wenn die Uhr des Geräts falsch geht', async () => {
  vi.spyOn(Date, 'now').mockReturnValue(Date.parse('2031-01-01T00:00:00Z'));
  await open(undefined, [VALID]);
  const valid = await screen.findByRole('list', { name: 'Gültig' });
  expect(valid).toHaveTextContent('Nachtlauf');
  expect(valid).toHaveTextContent('gültig bis');
  expect(within(valid).getByRole('button', { name: 'Widerrufen: Nachtlauf' })).toBeEnabled();
});

test('leer, Fehler mit neuem Versuch und Hinweis an der Grenze von 100', async () => {
  let fails = true;
  const many = Array.from({ length: 100 }, (_, i) => token({ id: `m${i}`, name: `T${i}` }));
  const { user } = await open(
    (call) => (call.path === TOKENS && fails ? problem(500, 'server.error') : undefined),
    many,
  );
  expect(await screen.findByRole('alert')).toHaveTextContent('Auf dem Server ist ein Fehler');
  expect(screen.queryByText(/noch keine/)).toBeNull();
  fails = false;
  await press(user, 'Neu laden');
  expect(await screen.findByText(/höchstens 100/)).toBeInTheDocument();
  expect(screen.queryByRole('alert')).toBeNull();
});

test('ohne Tokens steht das da', async () => {
  await open(undefined, []);
  expect(await screen.findByText('Sie haben noch keine Zugangstokens.')).toBeInTheDocument();
});

test('das Formular belegt nichts Weites vor und erklärt, in wessen Namen der Token handelt', async () => {
  const { user } = await open();
  const dialog = await openForm(user);
  expect(dialog).toHaveTextContent('in Ihrem Namen');
  expect(dialog).toHaveTextContent('nie mehr als Sie selbst');
  expect(dialog).toHaveTextContent('nur ein einziges Mal');
  expect(within(dialog).getByLabelText('Gültig für (Tage)')).toHaveValue(30);
  expect(within(dialog).getByRole('radio', { name: 'Nur ausgewählte Projekte' })).toBeChecked();
  const checked = within(dialog)
    .getAllByRole('checkbox')
    .filter((box) => (box as HTMLInputElement).checked);
  expect(checked).toEqual([within(dialog).getByRole('checkbox', { name: 'Ansehen' })]);
  expect(checked[0]).toBeDisabled();
});

test('sendet genau die Auswahl, je nach Umfang mit Projekten oder für alle', async () => {
  const { user, posts } = await open();
  await showSecret(user);
  expect(posts()[0]?.body).toEqual({
    name: 'Bericht-Skript',
    projectIds: ['p1'],
    actions: ['view'],
    validDays: 30,
  });
  await press(user, 'Schließen');
  await press(user, 'Ja, schließen');
  const dialog = await openForm(user);
  await user.type(within(dialog).getByLabelText('Name'), 'Alles');
  await user.click(within(dialog).getByRole('checkbox', { name: 'Pilot (PT)' }));
  await user.click(within(dialog).getByRole('radio', { name: /^Alle Projekte/ }));
  await user.click(within(dialog).getByRole('checkbox', { name: 'Bearbeiten' }));
  await user.clear(within(dialog).getByLabelText('Gültig für (Tage)'));
  await user.type(within(dialog).getByLabelText('Gültig für (Tage)'), '7');
  await user.click(within(dialog).getByRole('button', { name: 'Anlegen' }));
  await waitFor(() => expect(posts()).toHaveLength(2));
  expect(posts()[1]?.body).toEqual({
    name: 'Alles',
    allProjects: true,
    actions: ['view', 'edit'],
    validDays: 7,
  });
});

test('ohne Projekt sagt der Dialog, was fehlt, und sendet nichts', async () => {
  const { user, posts } = await open();
  const dialog = await openForm(user);
  await user.type(within(dialog).getByLabelText('Name'), 'X');
  await user.click(within(dialog).getByRole('button', { name: 'Anlegen' }));
  expect(within(dialog).getByRole('alert')).toHaveTextContent('1 bis 100 Projekte');
  expect(posts()).toEqual([]);
});

test('Projekte im Dialog: Fehler mit neuem Versuch', async () => {
  let fails = true;
  const { user } = await open((call) =>
    call.path === '/api/v1/projects' && fails ? problem(500, 'server.error') : undefined,
  );
  await user.click(await screen.findByRole('button', { name: 'Token anlegen' }));
  const dialog = screen.getByRole('dialog', { name: 'Zugangstoken anlegen' });
  expect(await within(dialog).findByRole('alert')).toHaveTextContent('Projekte');
  fails = false;
  await user.click(within(dialog).getByRole('button', { name: 'Projekte neu laden' }));
  expect(await within(dialog).findByRole('checkbox', { name: 'Pilot (PT)' })).toBeInTheDocument();
});

test('der Klartext steht nur im Dialog und ist nach dem Schließen überall weg', async () => {
  const logs = (['log', 'info', 'warn', 'error', 'debug'] as const).map((level) =>
    vi.spyOn(console, level).mockImplementation(() => undefined),
  );
  const { user, calls } = await open();
  const dialog = await showSecret(user);
  expect(dialog).toHaveAccessibleDescription(/nur dieses eine Mal/);
  const field = within(dialog).getByLabelText('Token');
  expect(field).toHaveValue(SECRET);
  expect(field).toHaveAccessibleName('Token');
  expect(field).toHaveFocus();
  // Außer im Feld selbst nirgends.
  expect(traces().split(SECRET)).toHaveLength(3);
  await press(user, 'Kopieren');
  expect(await screen.findByText('Kopiert.')).toBeInTheDocument();
  expect(await navigator.clipboard.readText()).toBe(SECRET);
  await press(user, 'Schließen');
  expect(screen.queryByRole('alertdialog')).toBeNull();
  expect(traces()).not.toContain('ptk_');
  expect(await screen.findByRole('list', { name: 'Gültig' })).toBeInTheDocument();
  expect(JSON.stringify(calls)).not.toContain(SECRET);
  for (const log of logs) expect(JSON.stringify(log.mock.calls)).not.toContain('ptk_');
  await press(user, 'Token anlegen');
  expect(traces()).not.toContain('ptk_');
});

test('solange der Klartext da steht, fragt die Seite nichts ab', async () => {
  const { user, calls } = await open();
  await showSecret(user);
  expect(calls.at(-1)?.method).toBe('POST');
});

test('Escape, Klick daneben und Schließen fragen vor dem Kopieren nach; der Token bleibt', async () => {
  const { user } = await open();
  await showSecret(user);
  const question = { name: 'Haben Sie den Token gespeichert?' };
  for (const close of [
    () => user.keyboard('{Escape}'),
    () => user.click(screen.getByRole('heading', { name: 'Zugangstokens' })),
    () => press(user, 'Schließen'),
  ]) {
    await close();
    expect(screen.getByRole('alertdialog', question)).toHaveAccessibleDescription(/nie wieder/);
    // Ein zweites Escape beantwortet die Frage nicht mit Ja.
    await user.keyboard('{Escape}');
    expect(screen.queryByRole('alertdialog', question)).toBeNull();
    expect(screen.getByLabelText('Token')).toHaveValue(SECRET);
    await waitFor(() => expect(screen.getByLabelText('Token')).toHaveFocus());
  }
  await press(user, 'Schließen');
  await press(user, 'Ja, schließen');
  expect(traces()).not.toContain('ptk_');
});

test('Zurück verliert den Klartext nicht; nach dem Schließen führt es wieder zur vorigen Seite', async () => {
  const { user } = await open();
  await showSecret(user);
  act(() => void navigate(-1));
  expect(
    await screen.findByRole('alertdialog', { name: 'Haben Sie den Token gespeichert?' }),
  ).toBeInTheDocument();
  expect(screen.getByLabelText('Token')).toHaveValue(SECRET);
  act(() => void navigate(-1));
  expect(screen.getByLabelText('Token')).toHaveValue(SECRET);
  await press(user, 'Ja, schließen');
  expect(screen.getByRole('heading', { name: 'Zugangstokens' })).toBeInTheDocument();
  act(() => void navigate(-1));
  expect(await screen.findByText('Vorige Seite')).toBeInTheDocument();
});

test('Neuladen oder Schließen des Fensters warnt, bis kopiert ist', async () => {
  const { user } = await open();
  const isWarned = () => {
    const event = new Event('beforeunload', { cancelable: true });
    window.dispatchEvent(event);
    return event.defaultPrevented;
  };
  expect(isWarned()).toBe(false);
  await showSecret(user);
  expect(isWarned()).toBe(true);
  await press(user, 'Kopieren');
  await screen.findByText('Kopiert.');
  expect(isWarned()).toBe(false);
});

test('während des Sendens gehen Escape und Zurück ins Leere; der Klartext kommt an', async () => {
  let answer: (reply: MockReply) => void = () => undefined;
  const { user, posts } = await open((call) =>
    call.method === 'POST' ? new Promise((resolve) => (answer = resolve)) : undefined,
  );
  await submit(user);
  await user.keyboard('{Escape}');
  act(() => void navigate(-1));
  await user.keyboard('{Enter}');
  expect(posts()).toHaveLength(1);
  answer({ status: 201, json: { token: CREATED, secret: SECRET } });
  expect(await screen.findByLabelText('Token')).toHaveValue(SECRET);
});

test('scheitert das Kopieren, ist der Token markiert, und Schließen fragt weiter nach', async () => {
  const { user } = await open();
  await showSecret(user);
  vi.spyOn(navigator.clipboard, 'writeText').mockRejectedValue(new Error('verboten'));
  await press(user, 'Kopieren');
  expect(await screen.findByText(/Kopieren hat nicht geklappt/)).toBeInTheDocument();
  const field = screen.getByLabelText<HTMLTextAreaElement>('Token');
  expect(field).toHaveFocus();
  expect(field.value.slice(field.selectionStart, field.selectionEnd)).toBe(SECRET);
  await press(user, 'Schließen');
  expect(
    screen.getByRole('alertdialog', { name: 'Haben Sie den Token gespeichert?' }),
  ).toBeInTheDocument();
});

const LOST: [string, () => MockReply][] = [
  [
    'Netzfehler',
    () => {
      throw new TypeError('Failed to fetch');
    },
  ],
  ['500', () => problem(500, 'server.error')],
  ['504 ohne problem json', () => ({ status: 504 })],
  ['201 ohne lesbaren Körper', () => ({ status: 201 })],
  ['201 ohne Klartext', () => ({ status: 201, json: { token: CREATED } })],
];
test.each(LOST)(
  'geht die Antwort verloren (%s), sagt der Dialog es und führt zur Liste',
  async (_, reply) => {
    let isLost = false;
    const { user, calls } = await open((call) => {
      if (call.method === 'POST') {
        isLost = true;
        return reply();
      }
      if (call.path === TOKENS && isLost) return { json: [CREATED, VALID] };
      return undefined;
    });
    await submit(user);
    const dialog = await screen.findByRole('alertdialog', {
      name: 'Unklar, ob der Token entstanden ist',
    });
    expect(dialog).toHaveAccessibleDescription(/„Bericht-Skript“.*trotzdem entstanden/);
    expect(dialog).toHaveTextContent('widerrufen');
    expect(within(dialog).queryByRole('button', { name: 'Anlegen' })).toBeNull();
    const before = calls.length;
    await press(user, 'Zur Liste');
    expect(await screen.findByText('Bericht-Skript')).toBeInTheDocument();
    expect(calls.length).toBeGreaterThan(before);
    expect(screen.getByRole('heading', { name: 'Zugangstokens' })).toHaveFocus();
  },
);

test('ein abgelehntes Anlegen lässt die Eingaben stehen, und Zurück geht danach wieder', async () => {
  const { user } = await open((call) =>
    call.method === 'POST' ? problem(409, 'token.limitReached') : undefined,
  );
  await submit(user);
  expect(await screen.findByRole('alert')).toHaveTextContent('Mehr als 50');
  expect(screen.getByLabelText('Name')).toHaveValue('Bericht-Skript');
  expect(screen.queryByRole('button', { name: 'Abmelden' })).toBeNull();
  act(() => void navigate(-1));
  expect(await screen.findByText('Vorige Seite')).toBeInTheDocument();
});

test('ist ein gewähltes Projekt weg, lädt die Auswahl neu', async () => {
  let isGone = false;
  const { user, posts } = await open((call) => {
    if (call.method === 'POST' && !isGone) {
      isGone = true;
      return problem(404, 'project.notFound');
    }
    if (call.path === '/api/v1/projects' && isGone) return { json: PROJECTS.slice(1) };
    return undefined;
  });
  await submit(user);
  expect(await screen.findByRole('alert')).toHaveTextContent('Das Projekt wurde nicht gefunden.');
  await waitFor(() => expect(screen.queryByRole('checkbox', { name: 'Pilot (PT)' })).toBeNull());
  await user.click(screen.getByRole('checkbox', { name: 'Umzug (UM)' }));
  await press(user, 'Anlegen');
  await waitFor(() => expect(posts()).toHaveLength(2));
  expect(posts()[1]?.body).toMatchObject({ projectIds: ['p2'] });
});

test('token.loginOutdated bietet im Dialog das Abmelden an', async () => {
  let isOut = false;
  const { user } = await open((call) => {
    if (call.method === 'DELETE' && call.path === '/api/v1/session') {
      isOut = true;
      return { status: 204 };
    }
    if (call.path === '/api/v1/session' && isOut) return problem(401, 'auth.required');
    return call.method === 'POST' ? problem(409, 'token.loginOutdated') : undefined;
  });
  await submit(user);
  const dialog = screen.getByRole('dialog', { name: 'Zugangstoken anlegen' });
  expect(await within(dialog).findByRole('alert')).toHaveTextContent('melden Sie sich ab');
  await user.click(within(dialog).getByRole('button', { name: 'Abmelden' }));
  expect(await screen.findByText('Anmeldeseite')).toBeInTheDocument();
  expect(screen.getByTestId('location')).toHaveTextContent('weiter=%2Fkonto%2Ftokens');
});

test('401 bei lebender Sitzung: der Dialog bleibt und bittet um einen neuen Versuch', async () => {
  const { user, posts } = await open((call) =>
    call.method === 'POST' ? problem(401, 'auth.required') : undefined,
  );
  await submit(user);
  expect(await screen.findByRole('alert')).toHaveTextContent(
    'Nicht gespeichert. Bitte noch einmal versuchen.',
  );
  expect(screen.getByLabelText('Name')).toHaveValue('Bericht-Skript');
  expect(posts()).toHaveLength(1);
});

test('Widerruf fragt mit dem Namen nach, sendet erst dann und meldet es', async () => {
  let isRevoked = false;
  const { user, calls } = await open((call) => {
    if (call.method === 'DELETE') isRevoked = true;
    return call.path === TOKENS && isRevoked
      ? { json: [{ ...VALID, revokedAt: '2026-12-26T10:00:00Z', valid: false }] }
      : undefined;
  });
  const deletes = () => calls.filter((c) => c.method === 'DELETE').map((c) => c.path);
  await user.click(await screen.findByRole('button', { name: 'Widerrufen: Nachtlauf' }));
  const question = screen.getByRole('alertdialog', { name: 'Zugangstoken widerrufen?' });
  expect(question).toHaveAccessibleDescription(/„Nachtlauf“.*nicht rückgängig/);
  expect(within(question).getByRole('button', { name: 'Abbrechen' })).toHaveFocus();
  await user.keyboard('{Escape}');
  expect(deletes()).toEqual([]);
  await press(user, 'Widerrufen: Nachtlauf');
  await press(user, 'Endgültig widerrufen');
  expect(await screen.findByText('„Nachtlauf“ ist widerrufen.')).toBeInTheDocument();
  expect(deletes()).toEqual([`${TOKENS}/k1`]);
  await waitFor(() => expect(screen.queryByRole('list', { name: 'Gültig' })).toBeNull());
  await waitFor(() => expect(screen.getByRole('heading', { name: 'Zugangstokens' })).toHaveFocus());
});

test('ein gescheiterter Widerruf bleibt im Dialog stehen und behauptet keinen Erfolg', async () => {
  const { user } = await open((call) =>
    call.method === 'DELETE' ? problem(500, 'server.error') : undefined,
  );
  await user.click(await screen.findByRole('button', { name: 'Widerrufen: Nachtlauf' }));
  await press(user, 'Endgültig widerrufen');
  const question = screen.getByRole('alertdialog', { name: 'Zugangstoken widerrufen?' });
  expect(await within(question).findByRole('alert')).toHaveTextContent('Fehler');
  expect(screen.queryByText('„Nachtlauf“ ist widerrufen.')).toBeNull();
});

test('nach verlorener Antwort lädt der Dialog die Liste neu und sagt, ob der Token darin steht', async () => {
  let reads = 0;
  const { user } = await open((call) => {
    if (call.method === 'POST') return { status: 504 };
    if (call.path !== TOKENS) return undefined;
    reads += 1;
    // Beim ersten Neuladen fehlt er noch, dann scheitert eines, dann steht er da.
    if (reads === 3) return problem(500, 'server.error');
    return { json: reads === 4 ? [CREATED, VALID] : [VALID] };
  });
  await submit(user);
  const dialog = await screen.findByRole('alertdialog', { name: /^Unklar/ });
  expect(dialog).toHaveTextContent('Warten Sie einen Moment');
  await press(user, 'Liste neu laden');
  expect(await within(dialog).findByText(/kein Token „Bericht-Skript“ dazugekommen/)).toBeVisible();
  await press(user, 'Liste neu laden');
  expect(await within(dialog).findByRole('alert')).toHaveTextContent('Fehler');
  await press(user, 'Liste neu laden');
  expect(await within(dialog).findByText(/„Bericht-Skript“ ist neu in der Liste/)).toBeVisible();
  expect(within(dialog).queryByRole('alert')).toBeNull();
});

test('nach verlorener Antwort zählt ein älterer Token gleichen Namens nicht als der neue', async () => {
  const older = { ...VALID, id: 'k0', name: 'Bericht-Skript', createdAt: '2030-01-01T00:00:00Z' };
  let list = [older];
  const { user } = await open((call) => {
    if (call.method === 'POST') return { status: 504 };
    return call.path === TOKENS ? { json: list } : undefined;
  });
  await screen.findByText('Bericht-Skript');
  await submit(user);
  const dialog = await screen.findByRole('alertdialog', { name: /^Unklar/ });
  await press(user, 'Liste neu laden');
  expect(await within(dialog).findByText(/kein Token „Bericht-Skript“ dazugekommen/)).toBeVisible();
  // Auch wenn die Uhr des Geräts oder der ältere Token ein späteres Datum nennt.
  list = [older, CREATED];
  await press(user, 'Liste neu laden');
  const found = await within(dialog).findByText(/„Bericht-Skript“ ist neu in der Liste/);
  expect(found).not.toHaveTextContent('2030');
});

test('war die Liste beim Absenden nicht geladen, verweist der Dialog auf das Anlagedatum', async () => {
  let isLost = false;
  let list: unknown[] = [];
  const { user } = await open((call) => {
    if (call.method === 'POST') {
      isLost = true;
      return { status: 504 };
    }
    if (call.path !== TOKENS) return undefined;
    return isLost ? { json: list } : problem(500, 'server.error');
  });
  await submit(user);
  const dialog = await screen.findByRole('alertdialog', { name: /^Unklar/ });
  await press(user, 'Liste neu laden');
  expect(await within(dialog).findByText(/kein Token „Bericht-Skript“\./)).toBeVisible();
  list = [CREATED];
  await press(user, 'Liste neu laden');
  expect(
    await within(dialog).findByText(/beim Absenden nicht geladen.*angelegt am .*Anlagedatum/),
  ).toBeVisible();
});

test('die Rückfrage zu einem abgelaufenen Token droht nicht mit verlorenem Zugang', async () => {
  const { user } = await open();
  await user.click(await screen.findByRole('button', { name: /^Widerrufen: Alt/ }));
  const question = screen.getByRole('alertdialog', { name: 'Zugangstoken widerrufen?' });
  expect(question).toHaveAccessibleDescription(/„Alt“.*ist schon abgelaufen.*nicht rückgängig/);
  expect(question).not.toHaveTextContent('sofort ungültig');
});

test('ein Widerruf gilt auch, wenn das Neuladen danach scheitert, ohne ein Datum zu erfinden', async () => {
  let isRevoked = false;
  const { user } = await open((call) => {
    if (call.method === 'DELETE') isRevoked = true;
    return call.path === TOKENS && isRevoked ? problem(500, 'server.error') : undefined;
  });
  await user.click(await screen.findByRole('button', { name: 'Widerrufen: Nachtlauf' }));
  await press(user, 'Endgültig widerrufen');
  expect(await screen.findByRole('alert')).toHaveTextContent('Fehler');
  const ended = screen.getByRole('list', { name: 'Abgelaufen oder widerrufen' });
  expect(within(ended).getByText('Nachtlauf').closest('li')).toHaveTextContent(
    /Standwiderrufen(?! am)/,
  );
});

test('nach dem Widerruf steht der Token ohne neues Laden unter den beendeten, und das Konto zählt ihn nicht mehr', async () => {
  let isRevoked = false;
  let answer: (reply: MockReply) => void = () => undefined;
  const { user } = await open(
    (call) => {
      if (call.method === 'DELETE') isRevoked = true;
      // Das Neuladen nach dem Widerruf bleibt offen.
      return call.path === TOKENS && isRevoked
        ? new Promise((resolve) => (answer = resolve))
        : undefined;
    },
    [VALID],
  );
  await user.click(await screen.findByRole('button', { name: 'Widerrufen: Nachtlauf' }));
  await press(user, 'Endgültig widerrufen');
  const ended = await screen.findByRole('list', { name: 'Abgelaufen oder widerrufen' });
  expect(ended).toHaveTextContent('Nachtlauf');
  expect(screen.queryByRole('list', { name: 'Gültig' })).toBeNull();
  expect(screen.queryByRole('button', { name: 'Widerrufen: Nachtlauf' })).toBeNull();
  act(() => void navigate('/konto'));
  await screen.findByRole('heading', { name: 'Mein Konto' });
  answer({ json: [{ ...VALID, valid: false, revokedAt: '2026-12-26T10:00:00Z' }] });
  expect(await screen.findByText(/beim Laden der Seite gültig: 0/i)).toBeInTheDocument();
});
