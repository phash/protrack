import { expect, test } from 'vitest';
import { operationStats, percentile } from './stats';

const oneToHundred = Array.from({ length: 100 }, (_, i) => 100 - i);

test('Perzentil nach Nearest Rank, unabhängig von der Reihenfolge', () => {
  expect(percentile(oneToHundred, 95)).toBe(95);
  expect(percentile(oneToHundred, 99)).toBe(99);
  expect(percentile(oneToHundred, 50)).toBe(50);
  expect(percentile([10, 20, 30], 95)).toBe(30);
  expect(percentile([10, 20, 30], 50)).toBe(20);
  expect(percentile([7], 99)).toBe(7);
  expect(() => percentile([], 95)).toThrow(RangeError);
});

test('operationStats füllt alle Felder der Messdatei', () => {
  expect(operationStats('gantt.scroll_frame', oneToHundred, 2)).toEqual({
    name: 'gantt.scroll_frame',
    unit: 'ms',
    samples: 100,
    errors: 2,
    min: 1,
    p50: 50,
    p95: 95,
    p99: 99,
    max: 100,
  });
});
