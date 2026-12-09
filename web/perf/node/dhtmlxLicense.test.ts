// @vitest-environment node
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { expect, test } from 'vitest';

// F4 (Aufgabe 37, Abbruchregel ADR 0006): Lizenz und Herkunft der GANTT-Bibliothek DHTMLX Gantt.
const WEB = fileURLToPath(new URL('../../', import.meta.url));
const GANTT_DIR = join(WEB, 'node_modules', 'dhtmlx-gantt');
const PACKAGE = 'dhtmlx-gantt';

// Bis 9.x steht dhtmlx-gantt unter GPL-2.0; MIT gilt erst ab 10.0.0.
const FIRST_MIT_MAJOR = 10;
// Wie die Import-Sperre in eslint.config.js: der ganze Scope @dhtmlx/, nicht nur dessen Testpakete.
const TRIAL_PACKAGE = /@dhx\/|@dhtmlx\//;
const SVAR_PACKAGE = /@svar-ui\/|@svar\/|@svar-pro\/|wx-react-gantt/;
const REACT_ENTRY = /^ {2}react@\d[^:(]*/gm;
const FORBIDDEN = [TRIAL_PACKAGE, SVAR_PACKAGE];

// Wörtlich aus web/pnpm-lock.yaml: die Zeile, mit der der Eintrag von `react` beginnt.
const REACT_LOCK_LINE = '  react@19.3.1:';

interface PackageJson {
  version: string;
  license: string;
  dependencies?: Record<string, string>;
}

const readJson = (path: string): PackageJson =>
  JSON.parse(readFileSync(path, 'utf8')) as PackageJson;
const lock = readFileSync(join(WEB, 'pnpm-lock.yaml'), 'utf8');
const pkg = readJson(join(GANTT_DIR, 'package.json'));

test('die Verbotsmuster treffen feste Beispielzeilen und lassen das erlaubte Paket durch', () => {
  expect('@dhx/trial-gantt@10.1.1').toMatch(TRIAL_PACKAGE);
  expect('@dhtmlx/trial-react-gantt@10.1.1').toMatch(TRIAL_PACKAGE);
  expect('@dhtmlx/react-gantt@10.1.1').toMatch(TRIAL_PACKAGE);
  expect('@svar-ui/react-gantt@2.8.4').toMatch(SVAR_PACKAGE);
  expect('wx-react-gantt@1.3.1').toMatch(SVAR_PACKAGE);
  for (const pattern of FORBIDDEN) expect('dhtmlx-gantt@10.1.1').not.toMatch(pattern);
  expect(REACT_LOCK_LINE.match(REACT_ENTRY)).toHaveLength(1);
});

test('dhtmlx-gantt ist in der festgelegten Version ab 10.0.0 installiert und MIT', () => {
  const web = readJson(join(WEB, 'package.json'));
  expect(pkg.version).toBe(web.dependencies?.[PACKAGE]);
  expect(Number(pkg.version.split('.')[0])).toBeGreaterThanOrEqual(FIRST_MIT_MAJOR);
  expect(pkg.license).toBe('MIT');
});

test('dhtmlx-gantt bringt keine weiteren Laufzeitpakete mit', () => {
  expect(Object.keys(pkg.dependencies ?? {})).toEqual([]);
});

test('die Sperrdatei enthält weder ein Test- oder PRO-Paket von DHTMLX noch SVAR', () => {
  for (const pattern of FORBIDDEN) expect(lock).not.toMatch(pattern);
});

test('React ist genau einmal installiert', () => {
  expect(new Set(lock.match(REACT_ENTRY)).size).toBe(1);
});
