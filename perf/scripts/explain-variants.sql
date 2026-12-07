-- Variants for the diagnosis of 2026-12-07 (perf/results/2026-12-07/logs/explain-baseline.txt): the same statements as in
-- perf/scripts/explain-baseline.sql (each once here, twice there), here with jit = off and with a partial index on
-- work_item_schedule for rows with start_at. Everything runs in one transaction that ends with ROLLBACK; nothing stays in the database.
--   docker compose -f perf/compose/docker-compose.<s|m>.yml exec -T postgres psql -U protrack -d protrack -X -f - < perf/scripts/explain-variants.sql
\pset pager off

SELECT id AS "userId" FROM app_user WHERE login = 'user00000' \gset
SELECT id AS hot FROM project WHERE key = 'P000' \gset
\set action view
\set statusCategory open
\set projectId :hot
\echo userId=:userId hot=:hot action=:action

BEGIN;

\echo
\echo ######## variant: jit = off
SET LOCAL jit = off;

\echo
\echo ==== board.load (KernelOperations.boardLoad), jit = off ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT w.id, w.number, w.title, wf.status_key, a.rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
  JOIN v_agile_item_v1 a ON a.work_item_id = w.id
 WHERE w.project_id = :'hot' AND wf.status_category <> 'done' AND EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id
  WHERE gm.user_id = :'userId'
    AND rg.project_id = w.project_id
    AND rg.action = :'action'
    AND sl.rank <= rg.clearance_rank
)
 ORDER BY wf.status_key, a.rank
 LIMIT 500;


\echo
\echo ==== gantt.load, plan rows (KernelOperations.ganttLoad), jit = off ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT s.*
  FROM v_planning_schedule_v1 s
  JOIN v_workitem_item_v1 w ON w.id = s.work_item_id
 WHERE w.project_id = :'hot' AND s.start_at IS NOT NULL AND EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id
  WHERE gm.user_id = :'userId'
    AND rg.project_id = w.project_id
    AND rg.action = :'action'
    AND sl.rank <= rg.clearance_rank
);


\echo
\echo ==== gantt.load, dependencies (KernelOperations.ganttLoad), jit = off ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT d.*
  FROM v_planning_dependency_v1 d
  JOIN v_workitem_item_v1 w ON w.id = d.predecessor_id
  JOIN v_workitem_item_v1 w2 ON w2.id = d.successor_id
 WHERE d.project_id = :'hot' AND EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id
  WHERE gm.user_id = :'userId'
    AND rg.project_id = w.project_id
    AND rg.action = :'action'
    AND sl.rank <= rg.clearance_rank
) AND EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.id = w2.security_level_id
  WHERE gm.user_id = :'userId'
    AND rg.project_id = w2.project_id
    AND rg.action = :'action'
    AND sl.rank <= rg.clearance_rank
);


\echo
\echo ==== workitem.count (JdbcWorkItemQueries.count, filter projectId and statusCategory open), jit = off ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT count(*)
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
 WHERE EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id
  WHERE gm.user_id = :'userId'
    AND rg.project_id = w.project_id
    AND rg.action = :'action'
    AND sl.rank <= rg.clearance_rank
)
   AND w.project_id = :'projectId'
   AND wf.status_category = :'statusCategory';


\echo
\echo ######## variant: jit = off, partial index on work_item_schedule (work_item_id) WHERE start_at IS NOT NULL
CREATE INDEX work_item_schedule_scheduled_probe ON work_item_schedule (work_item_id) WHERE start_at IS NOT NULL;
ANALYZE work_item_schedule;

\echo
\echo ==== board.load (KernelOperations.boardLoad), jit = off, partial index on work_item_schedule (work_item_id) WHERE start_at IS NOT NULL ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT w.id, w.number, w.title, wf.status_key, a.rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
  JOIN v_agile_item_v1 a ON a.work_item_id = w.id
 WHERE w.project_id = :'hot' AND wf.status_category <> 'done' AND EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id
  WHERE gm.user_id = :'userId'
    AND rg.project_id = w.project_id
    AND rg.action = :'action'
    AND sl.rank <= rg.clearance_rank
)
 ORDER BY wf.status_key, a.rank
 LIMIT 500;


\echo
\echo ==== gantt.load, plan rows (KernelOperations.ganttLoad), jit = off, partial index on work_item_schedule (work_item_id) WHERE start_at IS NOT NULL ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT s.*
  FROM v_planning_schedule_v1 s
  JOIN v_workitem_item_v1 w ON w.id = s.work_item_id
 WHERE w.project_id = :'hot' AND s.start_at IS NOT NULL AND EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id
  WHERE gm.user_id = :'userId'
    AND rg.project_id = w.project_id
    AND rg.action = :'action'
    AND sl.rank <= rg.clearance_rank
);


\echo
\echo ==== gantt.load, dependencies (KernelOperations.ganttLoad), jit = off, partial index on work_item_schedule (work_item_id) WHERE start_at IS NOT NULL ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT d.*
  FROM v_planning_dependency_v1 d
  JOIN v_workitem_item_v1 w ON w.id = d.predecessor_id
  JOIN v_workitem_item_v1 w2 ON w2.id = d.successor_id
 WHERE d.project_id = :'hot' AND EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id
  WHERE gm.user_id = :'userId'
    AND rg.project_id = w.project_id
    AND rg.action = :'action'
    AND sl.rank <= rg.clearance_rank
) AND EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.id = w2.security_level_id
  WHERE gm.user_id = :'userId'
    AND rg.project_id = w2.project_id
    AND rg.action = :'action'
    AND sl.rank <= rg.clearance_rank
);


\echo
\echo ==== workitem.count (JdbcWorkItemQueries.count, filter projectId and statusCategory open), jit = off, partial index on work_item_schedule (work_item_id) WHERE start_at IS NOT NULL ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT count(*)
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
 WHERE EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id
  WHERE gm.user_id = :'userId'
    AND rg.project_id = w.project_id
    AND rg.action = :'action'
    AND sl.rank <= rg.clearance_rank
)
   AND w.project_id = :'projectId'
   AND wf.status_category = :'statusCategory';


ROLLBACK;
