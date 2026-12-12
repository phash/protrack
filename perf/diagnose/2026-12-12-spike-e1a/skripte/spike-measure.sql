-- Measurement block of the spike (G3 rebuild plan, task 52), included once per workflow index candidate (:candidate).
-- Every query: warm-up execution, then EXPLAIN (ANALYZE, BUFFERS, SETTINGS) as custom plan, as generic plan and, with
-- plan_cache_mode = auto, after ten executions of the same prepared statement (what a warmed-up pool connection runs).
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

\o /dev/null
EXECUTE sp_board(:'hot_user', :'action', :'hot');
EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
EXECUTE sp_list(:'hot_user', :'action', :'hot', 51);
\o
SET plan_cache_mode = force_custom_plan;
\echo ==== op=board candidate=:candidate plan=custom ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_board(:'hot_user', :'action', :'hot');
\echo ==== op=count candidate=:candidate plan=custom ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
\echo ==== op=list candidate=:candidate plan=custom ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_list(:'hot_user', :'action', :'hot', 51);
SET plan_cache_mode = force_generic_plan;
\echo ==== op=board candidate=:candidate plan=generic ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_board(:'hot_user', :'action', :'hot');
\echo ==== op=count candidate=:candidate plan=generic ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
\echo ==== op=list candidate=:candidate plan=generic ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_list(:'hot_user', :'action', :'hot', 51);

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
\echo ==== op=board candidate=:candidate plan=auto-after-10 ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_board(:'hot_user', :'action', :'hot');
\echo ==== op=count candidate=:candidate plan=auto-after-10 ====
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE sp_count(:'hot_user', :'action', :'hot', 'open');
SELECT name, generic_plans, custom_plans FROM pg_prepared_statements ORDER BY name;
