import { expect, test } from 'vitest';
import { checkedLevels, clearanceForClick } from './clearanceMatrix';

const LEVELS = [
  { id: 'a', rank: 0 },
  { id: 'b', rank: 1 },
  { id: 'c', rank: 2 },
];

test('Freigabe auf Rang 2 setzt alle drei Stufen', () => {
  expect(checkedLevels(LEVELS, 'c')).toEqual(new Set(['a', 'b', 'c']));
});

test('ohne Freigabe ist nur Rang 0 gesetzt', () => {
  expect(checkedLevels(LEVELS, null)).toEqual(new Set(['a']));
});

test('Klick auf Stufe 1 bei Freigabe 2 setzt die Freigabe auf 1', () => {
  expect(clearanceForClick(LEVELS, 'b', 'c')).toBe('b');
});

test('Klick auf die strengste Stufe senkt auf die nächstoffenere', () => {
  expect(clearanceForClick(LEVELS, 'c', 'c')).toBe('b');
});

test('Klick auf Rang 0 bei Freigabe auf Rang 0 entfernt die Freigabe', () => {
  expect(clearanceForClick(LEVELS, 'a', 'a')).toBeNull();
});

test('Klick auf eine strengere Stufe hebt die Freigabe darauf an', () => {
  expect(clearanceForClick(LEVELS, 'c', null)).toBe('c');
  expect(clearanceForClick(LEVELS, 'b', 'a')).toBe('b');
});
