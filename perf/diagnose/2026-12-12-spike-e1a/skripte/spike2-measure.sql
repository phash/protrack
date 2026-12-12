-- Measurement block of spike 2 (task 52, second round), included per variant (:variant).
DEALLOCATE ALL;
PREPARE sp_board(uuid, varchar, uuid) AS
SELECT w.id, w.number, w.title, wf.status_key, a.rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
  JOIN v_agile_item_v2 a ON a.work_item_id = w.id
 WHERE w.project_id = $3 AND a.project_id = $3 AND wf.status_category <> 'done' AND :acc_w
 ORDER BY a.status_key, a.rank
 LIMIT 500;
PREPARE sp_count(uuid, varchar, uuid, varchar) AS
SELECT count(*)
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v2 wf ON wf.work_item_id = w.id
 WHERE :acc_w
   AND w.project_id = $3
   AND wf.project_id = $3
   AND wf.status_category = $4;
PREPARE sp_list(uuid, varchar, uuid, int) AS
SELECT w.id, w.project_id, w.number, w.title, wf.status_key, a.rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v2 wf ON wf.work_item_id = w.id
  LEFT JOIN v_agile_item_v1 a ON a.work_item_id = w.id
 WHERE :acc_w
   AND w.project_id = $3
   AND wf.project_id = $3
 ORDER BY w.number, w.id
 LIMIT $4;


PREPARE sp_list_keyset(uuid, varchar, uuid, bigint, uuid, int) AS
SELECT w.id, w.project_id, w.number, w.title, wf.status_key, a.rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v2 wf ON wf.work_item_id = w.id
  LEFT JOIN v_agile_item_v1 a ON a.work_item_id = w.id
 WHERE :acc_w
   AND w.project_id = $3
   AND wf.project_id = $3
   AND (w.number, w.id) > ($4, $5)
 ORDER BY w.number, w.id
 LIMIT $6;

PREPARE op_get(uuid, varchar, uuid) AS
SELECT w.*, wf.status_key, wf.revision AS workflow_revision, s.start_at, s.end_at, s.duration_min,
       s.revision AS schedule_revision, a.rank, a.revision AS agile_revision
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
  JOIN v_planning_schedule_v1 s ON s.work_item_id = w.id
  JOIN v_agile_item_v1 a ON a.work_item_id = w.id
 WHERE w.id = $3 AND :acc_w;

PREPARE op_gantt_plan(uuid, varchar, uuid) AS
SELECT s.*
  FROM v_planning_schedule_v1 s
  JOIN v_workitem_item_v1 w ON w.id = s.work_item_id
 WHERE w.project_id = $3 AND s.start_at IS NOT NULL AND :acc_w;

PREPARE op_gantt_dependencies(uuid, varchar, uuid) AS
SELECT d.*
  FROM v_planning_dependency_v1 d
  JOIN v_workitem_item_v1 w ON w.id = d.predecessor_id
  JOIN v_workitem_item_v1 w2 ON w2.id = d.successor_id
 WHERE d.project_id = $3 AND :acc_w AND :acc_w2;

\o /dev/null
EXECUTE sp_board(:'hot_user', :'action', :'hot');
EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
EXECUTE sp_list(:'hot_user', :'action', :'hot', 51);
EXECUTE sp_list_keyset(:'hot_user', :'action', :'hot', :hot_after_number, :'hot_after_id', 51);
EXECUTE op_get(:'hot_user', :'action', :'hot_item');
EXECUTE op_gantt_plan(:'hot_user', :'action', :'hot');
EXECUTE op_gantt_dependencies(:'hot_user', :'action', :'hot');
\o
SET plan_cache_mode = force_custom_plan;
\echo ==== op=board variant=:variant plan=custom ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_board(:'hot_user', :'action', :'hot');
\echo ==== op=count variant=:variant plan=custom ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
\echo ==== op=list variant=:variant plan=custom ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_list(:'hot_user', :'action', :'hot', 51);
\echo ==== op=list_keyset variant=:variant plan=custom ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_list_keyset(:'hot_user', :'action', :'hot', :hot_after_number, :'hot_after_id', 51);
\echo ==== op=get variant=:variant plan=custom ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_get(:'hot_user', :'action', :'hot_item');
\echo ==== op=gantt_plan variant=:variant plan=custom ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_gantt_plan(:'hot_user', :'action', :'hot');
\echo ==== op=gantt_dependencies variant=:variant plan=custom ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_gantt_dependencies(:'hot_user', :'action', :'hot');
SET plan_cache_mode = force_generic_plan;
\echo ==== op=board variant=:variant plan=generic ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_board(:'hot_user', :'action', :'hot');
\echo ==== op=count variant=:variant plan=generic ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
\echo ==== op=list variant=:variant plan=generic ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_list(:'hot_user', :'action', :'hot', 51);
\echo ==== op=list_keyset variant=:variant plan=generic ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_list_keyset(:'hot_user', :'action', :'hot', :hot_after_number, :'hot_after_id', 51);
\echo ==== op=get variant=:variant plan=generic ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_get(:'hot_user', :'action', :'hot_item');
\echo ==== op=gantt_plan variant=:variant plan=generic ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_gantt_plan(:'hot_user', :'action', :'hot');
\echo ==== op=gantt_dependencies variant=:variant plan=generic ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_gantt_dependencies(:'hot_user', :'action', :'hot');
SET plan_cache_mode = auto;
DEALLOCATE ALL;
PREPARE sp_board(uuid, varchar, uuid) AS
SELECT w.id, w.number, w.title, wf.status_key, a.rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
  JOIN v_agile_item_v2 a ON a.work_item_id = w.id
 WHERE w.project_id = $3 AND a.project_id = $3 AND wf.status_category <> 'done' AND :acc_w
 ORDER BY a.status_key, a.rank
 LIMIT 500;
PREPARE sp_count(uuid, varchar, uuid, varchar) AS
SELECT count(*)
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v2 wf ON wf.work_item_id = w.id
 WHERE :acc_w
   AND w.project_id = $3
   AND wf.project_id = $3
   AND wf.status_category = $4;

\o /dev/null
EXECUTE sp_board(:'hot_user', :'action', :'hot');
EXECUTE sp_board(:'hot_user', :'action', :'hot');
EXECUTE sp_board(:'hot_user', :'action', :'hot');
EXECUTE sp_board(:'hot_user', :'action', :'hot');
EXECUTE sp_board(:'hot_user', :'action', :'hot');
EXECUTE sp_board(:'hot_user', :'action', :'hot');
EXECUTE sp_board(:'hot_user', :'action', :'hot');
EXECUTE sp_board(:'hot_user', :'action', :'hot');
EXECUTE sp_board(:'hot_user', :'action', :'hot');
EXECUTE sp_board(:'hot_user', :'action', :'hot');
EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
\o
\echo ==== op=board variant=:variant plan=auto-after-10 ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_board(:'hot_user', :'action', :'hot');
\echo ==== op=count variant=:variant plan=auto-after-10 ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
SELECT name, generic_plans, custom_plans FROM pg_prepared_statements ORDER BY name;
