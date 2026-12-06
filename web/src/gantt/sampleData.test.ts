import { expect, test } from 'vitest';
import { makeSampleProject } from './sampleData';

const big = makeSampleProject(5000, 1);
const index = new Map(big.tasks.map((t, i) => [t.id, i]));

test('Anzahl: 5 000 Arbeitspakete mit fortlaufenden Kennungen', () => {
  expect(big.tasks).toHaveLength(5000);
  expect(index.size).toBe(5000);
  expect(big.tasks[0]).toMatchObject({ id: 't1', title: 'AP 1', parentId: null });
  expect(big.tasks[4999]).toMatchObject({ id: 't5000', title: 'AP 5000' });
  expect(makeSampleProject(0, 1)).toEqual({ tasks: [], links: [] });
});

test('Determinismus: gleiche Argumente ergeben dieselben Daten, anderer Startwert andere', () => {
  expect(makeSampleProject(5000, 1)).toEqual(big);
  expect(makeSampleProject(5000, 2)).not.toEqual(big);
});

test('Elternteil steht vor dem Kind und ist ein Container', () => {
  expect(big.tasks.some((t) => t.parentId !== null)).toBe(true);
  for (const [i, t] of big.tasks.entries()) {
    if (t.parentId === null) continue;
    expect(index.get(t.parentId)!).toBeLessThan(i);
    expect(big.tasks[index.get(t.parentId)!].kind).toBe('container');
  }
});

test('Zahl der Abhängigkeiten: 1,5 je Arbeitspaket, je Paar eine, Vorgänger zuerst', () => {
  expect(big.links).toHaveLength(7500);
  expect(makeSampleProject(20, 1).links).toHaveLength(30);
  expect(new Set(big.links.map((l) => `${l.predecessorId}>${l.successorId}`)).size).toBe(7500);
  for (const l of big.links)
    expect(index.get(l.predecessorId)!).toBeLessThan(index.get(l.successorId)!);
});
