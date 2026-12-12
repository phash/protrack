\set ON_ERROR_STOP on
\pset pager off
\timing off
\if :{?hot_login}
\else
\set hot_login user00000
\endif
\if :{?cold_login}
\else
\set cold_login user00024
\endif

SELECT version();
SELECT name, setting, unit FROM pg_settings
 WHERE name IN ('max_connections', 'shared_buffers', 'work_mem', 'effective_cache_size', 'random_page_cost', 'jit', 'jit_above_cost',
                'plan_cache_mode', 'max_parallel_workers_per_gather', 'default_statistics_target', 'shared_preload_libraries')
 ORDER BY name;

-- BEGIN access predicate (AccessPredicateSql.workItem; $itemAlias, :userId and :action as in the code)
SELECT $acc$EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.rank <= rg.clearance_rank
  WHERE gm.user_id = :userId
    AND rg.action = :action
    AND rg.project_id = $itemAlias.project_id
    AND sl.id = $itemAlias.security_level_id
)$acc$ AS acc_template \gset
-- END access predicate
SELECT replace(replace(replace(:'acc_template', '$itemAlias', 'w'), ':userId', '$1'), ':action', '$2') AS acc_w \gset
SELECT replace(replace(replace(:'acc_template', '$itemAlias', 'w2'), ':userId', '$1'), ':action', '$2') AS acc_w2 \gset
\set action view

-- Fixed ids of the dataset.
SELECT id AS hot FROM v_project_project_v1 WHERE key = 'P000' \gset
SELECT id AS type_id FROM v_workitem_type_v1 WHERE key = 'task' \gset
SELECT v.id AS simple_version
  FROM workflow_definition_version v JOIN workflow_definition d ON d.id = v.definition_id
 WHERE d.key = 'perf_simple' AND v.version = 1 \gset
SELECT s.id AS simple_open
  FROM workflow_status s JOIN workflow_definition d ON d.id = s.definition_id
 WHERE d.key = 'perf_simple' AND s.key = 'open' \gset
SELECT s.id AS simple_in_progress
  FROM workflow_status s JOIN workflow_definition d ON d.id = s.definition_id
 WHERE d.key = 'perf_simple' AND s.key = 'in_progress' \gset


-- Parameters of the hot user.
SELECT id AS hot_user FROM v_identity_user_v1 WHERE login = :'hot_login' \gset
\set hot_project :hot
SELECT w.id AS hot_item, w.revision AS hot_item_revision, a.revision AS hot_agile_revision, a.rank AS hot_rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
  JOIN workflow_definition_version v ON v.id = wf.definition_version_id
  JOIN workflow_definition d ON d.id = v.definition_id
  JOIN v_agile_item_v1 a ON a.work_item_id = w.id
 WHERE w.project_id = :'hot_project' AND wf.status_category <> 'done' AND d.key NOT LIKE 'perf\_mig\_%'
 ORDER BY w.number
 LIMIT 1 \gset
SELECT wf.work_item_id AS hot_tr_item, wf.revision AS hot_tr_revision
  FROM work_item_workflow wf JOIN work_item w ON w.id = wf.work_item_id
 WHERE w.project_id = :'hot_project' AND wf.definition_version_id = :'simple_version' AND wf.status_id = :'simple_open'
 ORDER BY w.number
 LIMIT 1 \gset
SELECT number AS hot_after_number, id AS hot_after_id
  FROM work_item WHERE project_id = :'hot_project' ORDER BY number, id OFFSET 49 LIMIT 1 \gset
SELECT id AS hot_level FROM v_project_security_level_v1 WHERE project_id = :'hot_project' AND rank = 0 \gset
\echo hot: user=:hot_user project=:hot item=:hot_item

-- Schema of the rebuild E-1a on this copy of the volume (the migrations of task 54 fill nothing; here the columns are filled from
-- the existing rows so that the plans see the real distribution).
\timing on
ALTER TABLE work_item_agile ADD COLUMN project_id uuid, ADD COLUMN status_key text;
UPDATE work_item_agile a
   SET project_id = w.project_id, status_key = ws.key
  FROM work_item w
  LEFT JOIN work_item_workflow wf ON wf.work_item_id = w.id
  LEFT JOIN workflow_status ws ON ws.id = wf.status_id
 WHERE w.id = a.work_item_id;
ALTER TABLE work_item_agile ALTER COLUMN project_id SET NOT NULL,
  ADD FOREIGN KEY (project_id, work_item_id) REFERENCES work_item (project_id, id) ON DELETE RESTRICT;
ALTER TABLE work_item_workflow ADD COLUMN project_id uuid;
UPDATE work_item_workflow wf SET project_id = w.project_id FROM work_item w WHERE w.id = wf.work_item_id;
ALTER TABLE work_item_workflow ALTER COLUMN project_id SET NOT NULL,
  ADD FOREIGN KEY (project_id, work_item_id) REFERENCES work_item (project_id, id) ON DELETE RESTRICT;
VACUUM FULL work_item_agile;
VACUUM FULL work_item_workflow;
CREATE INDEX work_item_agile_board_idx ON work_item_agile (project_id, status_key, rank);
CREATE VIEW v_agile_item_v2 AS
SELECT work_item_id, project_id, status_key, rank, sprint_id, release_id, revision FROM work_item_agile;
CREATE VIEW v_workflow_item_v2 AS
SELECT wiw.work_item_id, wiw.project_id, wiw.status_id, ws.key AS status_key, ws.category AS status_category,
       wiw.definition_version_id, wiw.revision
  FROM work_item_workflow wiw
  JOIN workflow_status ws ON ws.id = wiw.status_id;
SELECT count(*) AS agile_status_key_mismatch
  FROM work_item_agile a JOIN v_workflow_item_v1 wf ON wf.work_item_id = a.work_item_id
 WHERE a.status_key IS DISTINCT FROM wf.status_key;

-- Candidate A of the workflow index (chosen in the first round).
CREATE INDEX work_item_workflow_project_idx ON work_item_workflow (project_id, status_id) INCLUDE (work_item_id);
VACUUM ANALYZE;
\timing off
\set variant a1-agile-workflow-no-parallel
ALTER TABLE work_item_agile SET (parallel_workers = 0);
ALTER TABLE work_item_workflow SET (parallel_workers = 0);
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

\set variant a2-also-work-item-no-parallel
ALTER TABLE work_item SET (parallel_workers = 0);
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
