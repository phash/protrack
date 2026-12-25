import { expect, test } from 'vitest';
import { SIMPLE_MODEL } from '../../test/workflows';
import { subjectsOf } from './conditions';
import {
  addStatus,
  addTransition,
  changeStatus,
  changeTransition,
  check,
  hasChanges,
  hasNewStructure,
  move,
  removeStatus,
  renamedStatuses,
  toDraft,
  toModel,
  type Draft,
} from './draft';

const subjects = subjectsOf([]);
const start = (): Draft => toDraft('Ablauf', SIMPLE_MODEL, true);
const rules = (draft: Draft) => check(draft, subjects).map((i) => [i.code, i.id]);

test('unverändert kommt dasselbe Modell heraus', () => {
  expect(toModel(start(), subjects, new Set()).model).toEqual(SIMPLE_MODEL);
  expect(check(start(), subjects)).toEqual([]);
  expect(hasNewStructure(start(), start(), subjects)).toBe(false);
});

test('ein neuer Status bekommt beim Speichern einen Schlüssel, vorhandene behalten ihren', () => {
  let draft = changeStatus(start(), 's-open', { name: 'Umbenannt' });
  const added = addStatus(draft);
  draft = changeStatus(added.draft, added.id, { name: 'Prüfung' });
  const { model, created } = toModel(draft, subjects, new Set(['pruefung']));
  expect(model.statuses.map((s) => s.key)).toEqual(['open', 'in_progress', 'done', 'pruefung_2']);
  expect(model.statuses[0]?.name).toBe('Umbenannt');
  expect(created).toEqual(['pruefung_2']);
});

test('ein entfernter gespeicherter Status gibt seinen Schlüssel nicht frei', () => {
  let draft = removeStatus(start(), 's-in_progress');
  const added = addStatus(draft);
  draft = changeStatus(added.draft, added.id, { name: 'in progress' });
  const { model } = toModel(draft, subjects, new Set());
  expect(model.statuses.map((s) => s.key)).toEqual(['open', 'done', 'in_progress_2']);
  // Mit dem Status entfallen alle Übergänge von ihm und zu ihm.
  expect(model.transitions).toEqual([]);
});

test('Zurücknehmen bringt den Status samt Übergängen zurück', () => {
  const removed = removeStatus(start(), 's-in_progress');
  const restored = changeStatus(removed, 's-in_progress', { removed: false });
  expect(toModel(restored, subjects, new Set()).model).toEqual(SIMPLE_MODEL);
});

test('Erreichbarkeit, Start und Ende', () => {
  const added = addStatus(start());
  const draft = changeStatus(added.draft, added.id, { name: 'Insel' });
  expect(rules(draft)).toEqual([
    ['statusUnreachable', added.id],
    ['endUnreachable', added.id],
  ]);
  expect(rules({ ...start(), initial: 's-done' })).toContainEqual(['initialStatusIsEnd', 's-done']);
  expect(rules(removeStatus(start(), 's-open'))).toContainEqual(['initialStatusUnknown', null]);
  expect(rules(removeStatus(start(), 's-done'))).toContainEqual(['noEndStatus', null]);
  const one = removeStatus(removeStatus(start(), 's-done'), 's-in_progress');
  expect(rules(one)).toContainEqual(['tooFewStatuses', null]);
});

test('Übergänge: Ziel, derselbe Status, aus einem End-Status', () => {
  const added = addTransition(start(), 's-open');
  expect(rules(added.draft)).toEqual([
    ['transitionNameInvalid', added.id],
    ['transitionStatusUnknown', added.id],
  ]);
  const same = changeTransition(added.draft, added.id, { name: 'x', to: 's-open' });
  expect(rules(same)).toEqual([['transitionToSameStatus', added.id]]);
  const ending = addTransition(start(), 's-done');
  expect(rules(changeTransition(ending.draft, ending.id, { name: 'x', to: 's-open' }))).toEqual([
    ['transitionFromEndStatus', ending.id],
  ]);
});

test('Namen: leer erst nach einem Versuch, zu lang und Steuerzeichen sofort', () => {
  const named = (name: string) => check(changeStatus(start(), 's-open', { name }), subjects);
  expect(named(' ')).toMatchObject([{ code: 'statusNameInvalid', pending: true }]);
  expect(named('😀'.repeat(100))).toEqual([]);
  expect(named('x'.repeat(101))).toMatchObject([{ code: 'statusNameInvalid', pending: false }]);
  expect(named('a\u0001b')).toMatchObject([{ code: 'statusNameCharacters', pending: false }]);
});

test('Grenzen für Status und Übergänge', () => {
  let many = start();
  for (let i = 0; i < 48; i++) many = addStatus(many).draft;
  expect(rules(many)).toContainEqual(['tooManyStatuses', null]);
  let crowded = start();
  for (let i = 0; i < 198; i++) crowded = addTransition(crowded, 's-open').draft;
  expect(rules(crowded)).toContainEqual(['tooManyTransitions', null]);
});

test('ein End-Status ist immer „erledigt“, zurückgenommen gilt wieder die alte Kategorie', () => {
  const added = addStatus(start());
  const ended = changeStatus(added.draft, added.id, { name: 'Weg', isEnd: true });
  expect(toModel(ended, subjects, new Set()).model.statuses.at(-1)).toMatchObject({
    category: 'done',
    isEnd: true,
  });
  const open = changeStatus(ended, added.id, { isEnd: false });
  expect(toModel(open, subjects, new Set()).model.statuses.at(-1)?.category).toBe('in_progress');
});

test('Name und Kategorie sind keine Änderung des Aufbaus, Reihenfolge und Bedingung schon', () => {
  const renamed = changeStatus(start(), 's-open', { name: 'Neu', category: 'in_progress' });
  expect(hasNewStructure(start(), renamed, subjects)).toBe(false);
  expect(renamedStatuses(renamed)).toEqual(['Neu']);
  const moved = move(start(), 's-done', -1);
  expect(moved?.position).toBe(2);
  expect(hasNewStructure(start(), moved!.draft, subjects)).toBe(true);
  expect(renamedStatuses(moved!.draft)).toEqual([]);
  const guarded = changeTransition(start(), 't-finish', {
    condition: { subject: 'role', comparison: '==', value: 'lead' },
  });
  expect(hasNewStructure(start(), guarded, subjects)).toBe(true);
});

test('Übergänge ordnen sich nur unter denen desselben Status', () => {
  const moved = move(start(), 't-stop_work', -1)!;
  expect(toModel(moved.draft, subjects, new Set()).model.transitions.map((t) => t.key)).toEqual([
    'start_work',
    'stop_work',
    'finish',
  ]);
  expect(move(start(), 't-start_work', 1)).toBeNull();
});

test('hin und zurück verschoben ist unverändert, auch mit Übergängen anderer Status dazwischen', () => {
  const [first, second, third] = SIMPLE_MODEL.transitions;
  const model = {
    ...SIMPLE_MODEL,
    transitions: [
      first!,
      second!,
      third!,
      { key: 'drop', name: 'Verwerfen', from: 'open', to: 'done', condition: null },
    ],
  };
  const before = toDraft('Ablauf', model, true);
  const up = move(before, 't-drop', -1)!.draft;
  expect(hasNewStructure(before, up, subjects)).toBe(true);
  // Die Übergänge des anderen Status behalten ihren Platz.
  expect(toModel(up, subjects, new Set()).model.transitions.map((t) => t.key)).toEqual([
    'drop',
    second!.key,
    third!.key,
    first!.key,
  ]);
  const back = move(up, 't-drop', 1)!.draft;
  expect(hasChanges(before, back, subjects)).toBe(false);
  expect(hasNewStructure(before, back, subjects)).toBe(false);
  expect(toModel(back, subjects, new Set()).model).toEqual(model);
});
