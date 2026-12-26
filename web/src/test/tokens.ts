import type { AccessToken, UsedToken } from '../pages/tokens/tokenApi';

export const ADA = { id: 'u1', login: 'ada', displayName: 'Ada', isAdmin: false };

export const PROJECTS = [
  { id: 'p1', key: 'PT', name: 'Pilot' },
  { id: 'p2', key: 'UM', name: 'Umzug' },
];

const DAY = 24 * 60 * 60 * 1000;
const inDays = (days: number): string => new Date(Date.now() + days * DAY).toISOString();

export function token(values: Partial<AccessToken>): AccessToken {
  return {
    id: 'k',
    name: 'Token',
    allProjects: false,
    projectIds: ['p1'],
    actions: ['view'],
    createdAt: inDays(-10),
    expiresAt: inDays(20),
    revokedAt: null,
    ...values,
  };
}

/** Ein Projekt von zweien ist nicht mehr sichtbar. */
export const VALID = token({
  id: 'k1',
  name: 'Nachtlauf',
  projectIds: ['p1', 'weg'],
  actions: ['view', 'edit'],
});
export const EXPIRED = token({
  id: 'k2',
  name: 'Alt',
  allProjects: true,
  projectIds: null,
  expiresAt: inDays(-1),
});
export const REVOKED = token({ id: 'k3', name: 'Verloren', revokedAt: inDays(-2) });

export function usedToken(values: Partial<UsedToken>): UsedToken {
  return {
    id: 'k1',
    name: 'Nachtlauf',
    user: { id: 'u1', displayName: 'Ada Lovelace' },
    lastUsedAt: inDays(0),
    isBlocked: false,
    ...values,
  };
}
