import { expect, test } from 'vitest';
import { problemCode, ruleCode } from './issues';
import workflow from '../../locales/de/workflow.json';

/** Aus dem Vertrag der Schnittstelle. */
const RULES =
  `too_few_statuses too_many_statuses too_many_transitions no_end_status status_key_duplicate status_name_invalid
  status_name_characters initial_status_unknown initial_status_is_end end_status_not_done open_status_done status_unreachable
  end_unreachable transition_key_duplicate transition_name_invalid transition_name_characters transition_status_unknown
  transition_from_end_status transition_to_same_status`.split(/\s+/);
const PROBLEMS =
  'not_allowed no_field field_unknown field_not_usable operator_invalid value_invalid role_unknown'.split(
    ' ',
  );

test('jede Regel und jede Art von Problem hat einen Text, sonst keiner', () => {
  expect(RULES.map(ruleCode).sort()).toEqual(Object.keys(workflow.rules).sort());
  expect(PROBLEMS.map(problemCode).sort()).toEqual(Object.keys(workflow.problems).sort());
  expect(ruleCode('future_rule')).toBeNull();
  expect(problemCode('future_problem')).toBeNull();
});
