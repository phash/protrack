import { expect, test } from 'vitest';
import { itemKey, workflowKey } from './keys';

const ITEM = /^[a-z][a-z0-9_]{0,39}$/;
const WORKFLOW = /^[a-z][a-z0-9-]{1,31}$/;

test.each([
  ['Überprüfung läuft', 'ueberpruefung_laeuft'],
  ['Größe', 'groesse'],
  ['  In   Arbeit! ', 'in_arbeit'],
  ['Déjà vu', 'deja_vu'],
  ['2. Prüfung', 'status_2_pruefung'],
  ['日本', 'status'],
  ['ẞ', 'ss'],
])('Schlüssel aus „%s“', (name, key) => {
  expect(itemKey(name, 'status', new Set())).toBe(key);
  expect(key).toMatch(ITEM);
});

test('doppelte und überlange Namen ergeben gültige, eindeutige Schlüssel', () => {
  const taken = new Set<string>();
  for (let i = 0; i < 12; i++) {
    const key = itemKey('Ä'.repeat(60), 'status', taken);
    expect(key).toMatch(ITEM);
    expect(taken.has(key)).toBe(false);
    taken.add(key);
  }
  expect(itemKey('Prüfung', 'status', new Set(['pruefung', 'pruefung_2']))).toBe('pruefung_3');
});

test('Schlüssel eines Workflows: Bindestrich, mindestens zwei Zeichen', () => {
  expect(workflowKey('Mein Ablauf', new Set())).toBe('mein-ablauf');
  expect(workflowKey('Mein Ablauf', new Set(['mein-ablauf']))).toBe('mein-ablauf-2');
  expect(workflowKey('A', new Set())).toBe('workflow-a');
  for (const name of ['A', '1', 'ß', '!', 'x'.repeat(99)]) {
    expect(workflowKey(name, new Set())).toMatch(WORKFLOW);
  }
});
