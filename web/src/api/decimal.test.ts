import { expect, test } from 'vitest';
import { Decimal, formatDecimal, parseDecimal } from './decimal';

test.each([
  ['0,1', '0.1'],
  ['0.1', '0.1'],
  ['123456789012345', '123456789012345'],
  ['100000000000000,01', '100000000000000.01'],
  [' -007,50 ', '-7.50'],
  ['0', '0'],
])('%s wird ohne Rundung zu %s', (input, text) => {
  expect(parseDecimal(input)).toEqual(new Decimal(text));
});

test.each(['', 'abc', '1.000,5', '1e2', '1,', ',5', '--1', '1 000'])(
  '„%s“ ist keine Zahl',
  (input) => {
    expect(parseDecimal(input)).toBeNull();
  },
);

test('Anzeige mit Komma', () => {
  expect(formatDecimal(1.5)).toBe('1,5');
  expect(formatDecimal(0.000001)).toBe('0,000001');
  expect(formatDecimal(123456789012345)).toBe('123456789012345');
});
