-- Diagnosis of board.load, gantt.load and workitem.count on the baseline volume (decision of 2026-12-07, pool fix and re-measure).
-- SQL text as in KernelOperations.boardLoad, KernelOperations.ganttLoad and JdbcWorkItemQueries.count, with the access predicate of
-- AccessPredicateSql.workItem; named parameters :x became psql variables :'x'. Parameters: virtual user 0 (user00000, works in the
-- hot project P000), action view. Every statement runs twice (run 1, run 2) to show buffer reads against buffer hits.
-- Read only: EXPLAIN ANALYZE executes SELECT statements only.
--   docker compose -f perf/compose/docker-compose.<s|m>.yml exec -T postgres psql -U protrack -d protrack -X -f - < perf/scripts/explain-baseline.sql
\pset pager off
\timing off
SELECT version();
SELECT name, setting, unit FROM pg_settings
 WHERE name IN ('max_connections', 'shared_buffers', 'work_mem', 'effective_cache_size', 'random_page_cost', 'jit',
                'max_parallel_workers_per_gather', 'default_statistics_target')
 ORDER BY name;
SELECT relname, n_live_tup, n_dead_tup, n_mod_since_analyze, last_analyze, last_autoanalyze, last_autovacuum
  FROM pg_stat_user_tables
 WHERE relname IN ('work_item', 'work_item_workflow', 'work_item_schedule', 'work_item_agile', 'dependency', 'workflow_status',
                   'group_member', 'project_role', 'role_permission', 'role_member', 'security_level')
 ORDER BY relname;
SELECT relname, reltuples::bigint, relpages FROM pg_class
 WHERE relname IN ('work_item', 'work_item_workflow', 'work_item_schedule', 'work_item_agile', 'dependency') ORDER BY relname;

SELECT id AS "userId" FROM app_user WHERE login = 'user00000' \gset
SELECT id AS hot FROM project WHERE key = 'P000' \gset
\set action view
\set statusCategory open
\set projectId :hot
\echo userId=:userId hot=:hot action=:action
SELECT count(*) AS hot_items,
       count(*) FILTER (WHERE wf.status_category <> 'done') AS hot_open,
       count(*) FILTER (WHERE s.start_at IS NOT NULL) AS hot_scheduled
  FROM work_item w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
  JOIN work_item_schedule s ON s.work_item_id = w.id
 WHERE w.project_id = :'hot';


\echo
\echo ==== board.load (KernelOperations.boardLoad), run 1 ====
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
\echo ==== board.load (KernelOperations.boardLoad), run 2 ====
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
\echo ==== gantt.load, plan rows (KernelOperations.ganttLoad), run 1 ====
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
\echo ==== gantt.load, plan rows (KernelOperations.ganttLoad), run 2 ====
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
\echo ==== gantt.load, dependencies (KernelOperations.ganttLoad), run 1 ====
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
\echo ==== gantt.load, dependencies (KernelOperations.ganttLoad), run 2 ====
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
\echo ==== workitem.count (JdbcWorkItemQueries.count, filter projectId and statusCategory open), run 1 ====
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
\echo ==== workitem.count (JdbcWorkItemQueries.count, filter projectId and statusCategory open), run 2 ====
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
