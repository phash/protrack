// @vitest-environment node
import { readdirSync, readFileSync, realpathSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { expect, test } from 'vitest';

// F4 (Aufgabe 37): Lizenz und Herkunft der GANTT-Bibliothek.
const WEB = fileURLToPath(new URL('../../', import.meta.url));
const GANTT_DIR = join(WEB, 'node_modules', '@svar-ui', 'react-gantt');

const GPL_PACKAGE = /wx-react-gantt/;
const PRO_PACKAGE = /@svar-ui\/[a-z-]*pro\b/i;
const FOREIGN_SCOPE = /@svar\/|@svar-pro\//;
const REACT_ENTRY = /^ {2}react@\d[^:(]*/gm;
const FORBIDDEN = [GPL_PACKAGE, PRO_PACKAGE, FOREIGN_SCOPE];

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
  expect('wx-react-gantt@1.3.1').toMatch(GPL_PACKAGE);
  expect('@svar-ui/react-gantt-pro@2.8.4').toMatch(PRO_PACKAGE);
  expect('@svar/gantt@1.0.0').toMatch(FOREIGN_SCOPE);
  for (const pattern of FORBIDDEN) expect('@svar-ui/react-gantt@2.8.4').not.toMatch(pattern);
  expect(REACT_LOCK_LINE.match(REACT_ENTRY)).toHaveLength(1);
});

test('@svar-ui/react-gantt ist in der festgelegten Version installiert und MIT', () => {
  const web = readJson(join(WEB, 'package.json'));
  expect(pkg.version).toBe(web.dependencies?.['@svar-ui/react-gantt']);
  expect(pkg.license).toBe('MIT');
});

test('alle @svar-ui-Pakete neben react-gantt sind MIT', () => {
  const scope = dirname(realpathSync(GANTT_DIR));
  const names = readdirSync(scope);
  expect(names.length).toBeGreaterThan(1);
  for (const name of names) {
    expect(readJson(join(scope, name, 'package.json')).license, name).toBe('MIT');
  }
});

test('die Sperrdatei enthält weder das GPL-Paket noch ein PRO-Paket', () => {
  for (const pattern of FORBIDDEN) expect(lock).not.toMatch(pattern);
});

test('React ist genau einmal installiert', () => {
  expect(new Set(lock.match(REACT_ENTRY)).size).toBe(1);
});
