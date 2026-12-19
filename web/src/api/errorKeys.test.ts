import { expect, test } from 'vitest';
import errors from '../locales/de/errors.json';
import { API_ERROR_KEYS } from './errorKeys';

test('every error key used by the API exists in errors.json', () => {
  const catalog = errors as Record<string, Record<string, string>>;
  for (const key of API_ERROR_KEYS) {
    const [area, name] = key.split('.') as [string, string];
    expect(catalog[area]?.[name], key).toEqual(expect.any(String));
  }
});

test('API_ERROR_KEYS enthält jeden Schlüssel des Servers', () => {
  expect([...API_ERROR_KEYS].sort()).toEqual(
    [
      'auth.forbidden',
      'auth.invalid',
      'auth.required',
      'group.keyInvalid',
      'group.keyTaken',
      'group.notFound',
      'link.invalid',
      'password.tooLong',
      'password.tooShort',
      'password.wrongOld',
      'request.invalid',
      'user.invalidTransition',
      'user.lastAdmin',
      'user.loginTaken',
      'user.notFound',
    ].sort(),
  );
});
