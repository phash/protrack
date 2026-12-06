import { expect, test } from 'vitest';

test('strictNullChecks ist aktiv', () => {
  // @ts-expect-error null ist kein number
  const n: number = null;
  expect(n).toBeNull();
});
