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
      'agentLimit.actionBlocked',
      'agentLimit.actionsEmpty',
      'agentLimit.actionsOnlyReadWrite',
      'auth.forbidden',
      'auth.invalid',
      'auth.required',
      'comment.empty',
      'comment.notFound',
      'comment.revisionConflict',
      'comment.tooLong',
      'field.validationInvalid',
      'field.valueInvalid',
      'group.keyInvalid',
      'group.keyTaken',
      'group.notFound',
      'level.firstFixed',
      'level.inUse',
      'level.keyInvalid',
      'level.keyTaken',
      'level.notFound',
      'link.invalid',
      'member.roleNotInScheme',
      'password.tooLong',
      'password.tooShort',
      'password.wrongOld',
      'project.hasWorkItems',
      'project.keyInvalid',
      'project.keyTaken',
      'project.leadRoleNotAdmin',
      'project.levelNotInScheme',
      'project.notFound',
      'project.timeZoneInvalid',
      'request.ifMatchMissing',
      'request.invalid',
      'role.inUse',
      'role.keyInvalid',
      'role.keyTaken',
      'role.notFound',
      'scheme.inUse',
      'scheme.keyInvalid',
      'scheme.keyTaken',
      'scheme.notFound',
      'type.capabilitiesConflict',
      'type.fixed',
      'type.iconUnknown',
      'type.inUse',
      'type.keyInvalid',
      'type.keyTaken',
      'type.nameInvalid',
      'type.notFound',
      'type.parentInvalid',
      'type.usedAsParent',
      'user.invalidTransition',
      'user.lastAdmin',
      'user.loginTaken',
      'user.notFound',
      'workItem.descriptionTooLong',
      'workItem.levelNotRootContainer',
      'workItem.levelNotVisible',
      'workItem.levelUnknown',
      'workItem.moveIntoSubtree',
      'workItem.notFound',
      'workItem.ownerCannotSee',
      'workItem.priorityInvalid',
      'workItem.revisionConflict',
      'workItem.titleInvalid',
      'workItem.tooDeep',
      'workItem.typeNotAllowedHere',
      'workItem.typeNotRoot',
    ].sort(),
  );
});
