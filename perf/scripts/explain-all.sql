-- Diagnosis of every database operation of the load (G3 plan, task 43): each one as custom plan and as generic plan.
-- Every statement is a prepared statement (PREPARE) and runs with EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE, first with
-- plan_cache_mode = force_custom_plan, then with force_generic_plan (what the JDBC driver gets after five executions). SET applies to
-- this psql session only; the server configuration stays as it is.
-- SQL text as in KernelOperations (get, board, gantt, create, update_title, rerank), JdbcWorkItemQueries (list, count),
-- TableWorkflowRuntime with WorkflowStateStore and JdbcStatusProjector (transition, start, statusBelongsToVersion, workItemExists),
-- AgileStatusKeyListener (ADR 0008: follows every projection in the same transaction, also for timer and migration) and
-- BatchWorkflowMigrationJob.openTickets; named parameters became $n, typed as the JDBC driver sends them. The driver binds every
-- occurrence of a named parameter as its own $n, so a name used twice in the code is two parameters here (decision E-G3-11). The access predicate is
-- the text of AccessPredicateSql.workItem between the markers below (DiagnoseScriptTest compares it with the code).
-- Users: :hot_login (default user00000, works in the hot project P000) and :cold_login (default user00024, the last virtual user of
-- profile S, works in his first project besides P000). board.load and gantt.load read the hot project for every user, as in the load.
-- Writing statements run inside BEGIN … ROLLBACK; nothing stays in the database. Statements without a user run once per mode.
--   docker exec -i <postgres container> psql -U protrack -d protrack -X -v ON_ERROR_STOP=1 -f - < perf/scripts/explain-all.sql
--   (inside perf/scripts/diagnose.sh: docker exec -i "$DIAGNOSE_PG_CONTAINER" …)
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
SELECT max(installed_rank) AS migrations, max(version) AS latest_version FROM flyway_schema_history WHERE success;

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
SELECT replace(replace(replace(:'acc_template', '$itemAlias', 'w2'), ':userId', '$4'), ':action', '$5') AS acc_w2 \gset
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
\echo hot: user=:hot_user project=:hot_project item=:hot_item transition_item=:hot_tr_item

-- Parameters of the cold user.
SELECT id AS cold_user FROM v_identity_user_v1 WHERE login = :'cold_login' \gset
SELECT p.id AS cold_project
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_project_v1 p ON p.id = rg.project_id
 WHERE gm.user_id = :'cold_user' AND p.id <> :'hot'
 ORDER BY p.key
 LIMIT 1 \gset
SELECT w.id AS cold_item, w.revision AS cold_item_revision, a.revision AS cold_agile_revision, a.rank AS cold_rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
  JOIN workflow_definition_version v ON v.id = wf.definition_version_id
  JOIN workflow_definition d ON d.id = v.definition_id
  JOIN v_agile_item_v1 a ON a.work_item_id = w.id
 WHERE w.project_id = :'cold_project' AND wf.status_category <> 'done' AND d.key NOT LIKE 'perf\_mig\_%'
 ORDER BY w.number
 LIMIT 1 \gset
SELECT wf.work_item_id AS cold_tr_item, wf.revision AS cold_tr_revision
  FROM work_item_workflow wf JOIN work_item w ON w.id = wf.work_item_id
 WHERE w.project_id = :'cold_project' AND wf.definition_version_id = :'simple_version' AND wf.status_id = :'simple_open'
 ORDER BY w.number
 LIMIT 1 \gset
SELECT number AS cold_after_number, id AS cold_after_id
  FROM work_item WHERE project_id = :'cold_project' ORDER BY number, id OFFSET 49 LIMIT 1 \gset
SELECT id AS cold_level FROM v_project_security_level_v1 WHERE project_id = :'cold_project' AND rank = 0 \gset
\echo cold: user=:cold_user project=:cold_project item=:cold_item transition_item=:cold_tr_item

-- Migration groups exist in every generated dataset; openTickets reads the version of group 01 with the most open tickets.
SELECT EXISTS (SELECT 1 FROM workflow_definition WHERE key = 'perf_mig_01') AS has_migration \gset
\if :has_migration
SELECT w.definition_version_id AS mig_from
  FROM work_item_workflow w
  JOIN workflow_definition_version v ON v.id = w.definition_version_id
  JOIN workflow_definition d ON d.id = v.definition_id
  JOIN workflow_status s ON s.id = w.status_id
 WHERE d.key = 'perf_mig_01' AND NOT s.is_end
 GROUP BY 1
 ORDER BY count(*) DESC
 LIMIT 1 \gset
SELECT w.work_item_id AS mig_after
  FROM work_item_workflow w JOIN workflow_status s ON s.id = w.status_id
 WHERE w.definition_version_id = :'mig_from' AND NOT s.is_end
 ORDER BY w.work_item_id OFFSET 249 LIMIT 1 \gset
\echo openTickets: from=:mig_from later batch after=:mig_after
\else
\echo no migration group perf_mig_01 in this database: openTickets is left out
\endif

-- Prepared statements, one per statement of the code.
PREPARE op_get(uuid, varchar, uuid) AS
SELECT w.*, wf.status_key, wf.revision AS workflow_revision, s.start_at, s.end_at, s.duration_min,
       s.revision AS schedule_revision, a.rank, a.revision AS agile_revision
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
  JOIN v_planning_schedule_v1 s ON s.work_item_id = w.id
  JOIN v_agile_item_v1 a ON a.work_item_id = w.id
 WHERE w.id = $3 AND :acc_w;

PREPARE op_list(uuid, varchar, uuid, int) AS
SELECT w.id, w.project_id, w.number, w.title, wf.status_key, a.rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v2 wf ON wf.work_item_id = w.id
  LEFT JOIN v_agile_item_v1 a ON a.work_item_id = w.id
 WHERE :acc_w
   AND w.project_id = $3
   AND wf.project_id = w.project_id
 ORDER BY w.number, w.id
 LIMIT $4;

PREPARE op_list_keyset(uuid, varchar, uuid, bigint, uuid, int) AS
SELECT w.id, w.project_id, w.number, w.title, wf.status_key, a.rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v2 wf ON wf.work_item_id = w.id
  LEFT JOIN v_agile_item_v1 a ON a.work_item_id = w.id
 WHERE :acc_w
   AND w.project_id = $3
   AND wf.project_id = w.project_id
   AND (w.number, w.id) > ($4, $5)
 ORDER BY w.number, w.id
 LIMIT $6;

PREPARE op_count(uuid, varchar, uuid, varchar) AS
SELECT count(*)
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v2 wf ON wf.work_item_id = w.id
 WHERE :acc_w
   AND w.project_id = $3
   AND wf.project_id = w.project_id
   AND wf.status_category = $4;

-- KernelOperations runs board.load without a server-side prepared statement (plan E-1a, task 57): its custom plan is the one that
-- counts; the generic plan is shown for comparison.
PREPARE op_board(uuid, varchar, uuid, uuid) AS
SELECT w.id, w.number, w.title, wf.status_key, a.rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
  JOIN v_agile_item_v2 a ON a.work_item_id = w.id
 WHERE w.project_id = $3 AND a.project_id = $4 AND wf.status_category <> 'done' AND :acc_w
 ORDER BY a.status_key, a.rank
 LIMIT 500;

PREPARE op_gantt_plan(uuid, varchar, uuid) AS
SELECT s.*
  FROM v_planning_schedule_v1 s
  JOIN v_workitem_item_v1 w ON w.id = s.work_item_id
 WHERE w.project_id = $3 AND s.start_at IS NOT NULL AND :acc_w;

PREPARE op_gantt_dependencies(uuid, varchar, uuid, uuid, varchar) AS
SELECT d.*
  FROM v_planning_dependency_v1 d
  JOIN v_workitem_item_v1 w ON w.id = d.predecessor_id
  JOIN v_workitem_item_v1 w2 ON w2.id = d.successor_id
 WHERE d.project_id = $3 AND :acc_w AND :acc_w2;

PREPARE op_create_number(uuid) AS
UPDATE work_item_number_seq SET next_number = next_number + 1 WHERE project_id = $1 RETURNING next_number - 1;

PREPARE op_create_item(uuid, uuid, bigint, uuid, varchar, varchar, uuid, uuid, uuid) AS
INSERT INTO work_item (id, project_id, number, type_id, title, path, owner_id, reporter_id, priority, security_level_id)
VALUES ($1, $2, $3, $4, $5, CAST($6 AS ltree), $7, $8, 3, $9);

PREPARE op_create_workflow(uuid, uuid, uuid, uuid) AS
INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id)
VALUES ($1, $2, $3, $4);

PREPARE op_create_schedule(uuid) AS
INSERT INTO work_item_schedule (work_item_id) VALUES ($1);

PREPARE op_create_agile(uuid, uuid, varchar, varchar) AS
INSERT INTO work_item_agile (work_item_id, project_id, status_key, rank) VALUES ($1, $2, $3, $4);

PREPARE op_update_title(varchar, uuid, bigint) AS
UPDATE work_item SET title = $1, revision = revision + 1 WHERE id = $2 AND revision = $3;

PREPARE op_rerank(varchar, uuid, bigint) AS
UPDATE work_item_agile SET rank = $1, revision = revision + 1 WHERE work_item_id = $2 AND revision = $3;

PREPARE op_state_for_update(uuid) AS
SELECT definition_version_id, process_instance_id, revision, status_id
FROM work_item_workflow
WHERE work_item_id = $1 FOR UPDATE;

PREPARE op_status_belongs_to_version(uuid, varchar, uuid) AS
SELECT count(*) FROM workflow_status s
JOIN workflow_definition_version v ON v.definition_id = s.definition_id
WHERE s.id = $1 AND s.key = $2 AND v.id = $3;

PREPARE op_work_item_exists(uuid) AS
SELECT count(*) FROM v_workitem_item_v1 WHERE id = $1;

PREPARE op_project_update(uuid, uuid, varchar, boolean, uuid, bigint) AS
UPDATE work_item_workflow
SET status_id = $1, definition_version_id = $2,
    process_instance_id = $3, revision = revision + 1,
    last_open_status_id =
        CASE WHEN NOT $4 THEN NULL
             WHEN (SELECT s.is_end FROM workflow_status s WHERE s.id = work_item_workflow.status_id)
             THEN last_open_status_id
             ELSE status_id END
WHERE work_item_id = $5 AND revision = $6
RETURNING revision;

PREPARE op_project_insert(uuid, uuid, uuid, varchar, uuid) AS
INSERT INTO work_item_workflow
    (work_item_id, project_id, status_id, definition_version_id, process_instance_id, revision)
SELECT $1, w.project_id, $2, $3, $4, 1
  FROM v_workitem_item_v1 w
 WHERE w.id = $5
ON CONFLICT (work_item_id) DO NOTHING;

PREPARE op_agile_status_key(varchar, uuid, varchar) AS
UPDATE work_item_agile SET status_key = $1
WHERE work_item_id = $2 AND status_key IS DISTINCT FROM $3;

PREPARE op_open_tickets(uuid, uuid, int) AS
SELECT w.work_item_id FROM work_item_workflow w
JOIN workflow_status s ON s.id = w.status_id
WHERE w.definition_version_id = $1 AND NOT s.is_end
  AND w.work_item_id > $2
ORDER BY w.work_item_id LIMIT $3;


-- ######## plan_cache_mode = force_custom_plan
SET plan_cache_mode = force_custom_plan;

\echo
\echo '==== op=workitem.get user=hot plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_get(:'hot_user', :'action', :'hot_item');

\echo
\echo '==== op=workitem.list user=hot plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_list(:'hot_user', :'action', :'hot_project', 51);

\echo
\echo '==== op=workitem.list.keyset user=hot plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_list_keyset(:'hot_user', :'action', :'hot_project', :hot_after_number, :'hot_after_id', 51);

\echo
\echo '==== op=workitem.count user=hot plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_count(:'hot_user', :'action', :'hot_project', 'open');

\echo
\echo '==== op=board.load user=hot plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_board(:'hot_user', :'action', :'hot', :'hot');

\echo
\echo '==== op=gantt.load.plan user=hot plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_gantt_plan(:'hot_user', :'action', :'hot');

\echo
\echo '==== op=gantt.load.dependencies user=hot plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_gantt_dependencies(:'hot_user', :'action', :'hot', :'hot_user', :'action');

\echo
\echo '==== op=workitem.create user=hot plan=custom ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_number(:'hot_project');
SELECT next_number - 1 AS new_number, uuidv7() AS new_id FROM work_item_number_seq WHERE project_id = :'hot_project' \gset
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_item(:'new_id', :'hot_project', :new_number, :'type_id', 'Created item by explain-all', :'new_number', :'hot_user', :'hot_user', :'hot_level');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_workflow(:'new_id', :'hot_project', :'simple_open', :'simple_version');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_schedule(:'new_id');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_agile(:'new_id', :'hot_project', 'open', lpad(:'new_number', 8, '0'));
ROLLBACK;

\echo
\echo '==== op=workitem.update_title user=hot plan=custom ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_update_title('Item updated by explain-all', :'hot_item', :hot_item_revision);
ROLLBACK;

\echo
\echo '==== op=agile.rerank user=hot plan=custom ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_rerank(:'hot_rank' || 'z', :'hot_item', :hot_agile_revision);
ROLLBACK;

\echo
\echo '==== op=workflow.transition user=hot plan=custom ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_state_for_update(:'hot_tr_item');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_status_belongs_to_version(:'simple_in_progress', 'in_progress', :'simple_version');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_project_update(:'simple_in_progress', :'simple_version', NULL, false, :'hot_tr_item', :hot_tr_revision);
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_agile_status_key('in_progress', :'hot_tr_item', 'in_progress');
ROLLBACK;

\echo
\echo '==== op=workflow.start user=hot plan=custom ===='
BEGIN;
-- Work item without workflow row as in WorkflowOperations.Start.prepare (not timed there, not explained here).
EXECUTE op_create_number(:'hot_project');
SELECT next_number - 1 AS new_number, uuidv7() AS new_id FROM work_item_number_seq WHERE project_id = :'hot_project' \gset
EXECUTE op_create_item(:'new_id', :'hot_project', :new_number, :'type_id', 'Created item by explain-all', :'new_number', :'hot_user', :'hot_user', :'hot_level');
EXECUTE op_create_schedule(:'new_id');
EXECUTE op_create_agile(:'new_id', :'hot_project', NULL, lpad(:'new_number', 8, '0'));
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_status_belongs_to_version(:'simple_open', 'open', :'simple_version');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_work_item_exists(:'new_id');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_project_insert(:'new_id', :'simple_open', :'simple_version', NULL, :'new_id');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_agile_status_key('open', :'new_id', 'open');
ROLLBACK;

\echo
\echo '==== op=workitem.get user=cold plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_get(:'cold_user', :'action', :'cold_item');

\echo
\echo '==== op=workitem.list user=cold plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_list(:'cold_user', :'action', :'cold_project', 51);

\echo
\echo '==== op=workitem.list.keyset user=cold plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_list_keyset(:'cold_user', :'action', :'cold_project', :cold_after_number, :'cold_after_id', 51);

\echo
\echo '==== op=workitem.count user=cold plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_count(:'cold_user', :'action', :'cold_project', 'open');

\echo
\echo '==== op=board.load user=cold plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_board(:'cold_user', :'action', :'hot', :'hot');

\echo
\echo '==== op=gantt.load.plan user=cold plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_gantt_plan(:'cold_user', :'action', :'hot');

\echo
\echo '==== op=gantt.load.dependencies user=cold plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_gantt_dependencies(:'cold_user', :'action', :'hot', :'cold_user', :'action');

\echo
\echo '==== op=workitem.create user=cold plan=custom ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_number(:'cold_project');
SELECT next_number - 1 AS new_number, uuidv7() AS new_id FROM work_item_number_seq WHERE project_id = :'cold_project' \gset
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_item(:'new_id', :'cold_project', :new_number, :'type_id', 'Created item by explain-all', :'new_number', :'cold_user', :'cold_user', :'cold_level');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_workflow(:'new_id', :'cold_project', :'simple_open', :'simple_version');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_schedule(:'new_id');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_agile(:'new_id', :'cold_project', 'open', lpad(:'new_number', 8, '0'));
ROLLBACK;

\echo
\echo '==== op=workitem.update_title user=cold plan=custom ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_update_title('Item updated by explain-all', :'cold_item', :cold_item_revision);
ROLLBACK;

\echo
\echo '==== op=agile.rerank user=cold plan=custom ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_rerank(:'cold_rank' || 'z', :'cold_item', :cold_agile_revision);
ROLLBACK;

\echo
\echo '==== op=workflow.transition user=cold plan=custom ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_state_for_update(:'cold_tr_item');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_status_belongs_to_version(:'simple_in_progress', 'in_progress', :'simple_version');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_project_update(:'simple_in_progress', :'simple_version', NULL, false, :'cold_tr_item', :cold_tr_revision);
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_agile_status_key('in_progress', :'cold_tr_item', 'in_progress');
ROLLBACK;

\echo
\echo '==== op=workflow.start user=cold plan=custom ===='
BEGIN;
-- Work item without workflow row as in WorkflowOperations.Start.prepare (not timed there, not explained here).
EXECUTE op_create_number(:'cold_project');
SELECT next_number - 1 AS new_number, uuidv7() AS new_id FROM work_item_number_seq WHERE project_id = :'cold_project' \gset
EXECUTE op_create_item(:'new_id', :'cold_project', :new_number, :'type_id', 'Created item by explain-all', :'new_number', :'cold_user', :'cold_user', :'cold_level');
EXECUTE op_create_schedule(:'new_id');
EXECUTE op_create_agile(:'new_id', :'cold_project', NULL, lpad(:'new_number', 8, '0'));
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_status_belongs_to_version(:'simple_open', 'open', :'simple_version');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_work_item_exists(:'new_id');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_project_insert(:'new_id', :'simple_open', :'simple_version', NULL, :'new_id');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_agile_status_key('open', :'new_id', 'open');
ROLLBACK;

\echo
\echo '==== op=workflow.status_belongs_to_version user=- plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_status_belongs_to_version(:'simple_in_progress', 'in_progress', :'simple_version');
\if :has_migration

\echo
\echo '==== op=workflow.open_tickets.first user=- plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_open_tickets(:'mig_from', '00000000-0000-0000-0000-000000000000', 500);

\echo
\echo '==== op=workflow.open_tickets.later user=- plan=custom ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_open_tickets(:'mig_from', :'mig_after', 500);
\endif

-- ######## plan_cache_mode = force_generic_plan
SET plan_cache_mode = force_generic_plan;

\echo
\echo '==== op=workitem.get user=hot plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_get(:'hot_user', :'action', :'hot_item');

\echo
\echo '==== op=workitem.list user=hot plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_list(:'hot_user', :'action', :'hot_project', 51);

\echo
\echo '==== op=workitem.list.keyset user=hot plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_list_keyset(:'hot_user', :'action', :'hot_project', :hot_after_number, :'hot_after_id', 51);

\echo
\echo '==== op=workitem.count user=hot plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_count(:'hot_user', :'action', :'hot_project', 'open');

\echo
\echo '==== op=board.load user=hot plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_board(:'hot_user', :'action', :'hot', :'hot');

\echo
\echo '==== op=gantt.load.plan user=hot plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_gantt_plan(:'hot_user', :'action', :'hot');

\echo
\echo '==== op=gantt.load.dependencies user=hot plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_gantt_dependencies(:'hot_user', :'action', :'hot', :'hot_user', :'action');

\echo
\echo '==== op=workitem.create user=hot plan=generic ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_number(:'hot_project');
SELECT next_number - 1 AS new_number, uuidv7() AS new_id FROM work_item_number_seq WHERE project_id = :'hot_project' \gset
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_item(:'new_id', :'hot_project', :new_number, :'type_id', 'Created item by explain-all', :'new_number', :'hot_user', :'hot_user', :'hot_level');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_workflow(:'new_id', :'hot_project', :'simple_open', :'simple_version');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_schedule(:'new_id');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_agile(:'new_id', :'hot_project', 'open', lpad(:'new_number', 8, '0'));
ROLLBACK;

\echo
\echo '==== op=workitem.update_title user=hot plan=generic ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_update_title('Item updated by explain-all', :'hot_item', :hot_item_revision);
ROLLBACK;

\echo
\echo '==== op=agile.rerank user=hot plan=generic ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_rerank(:'hot_rank' || 'z', :'hot_item', :hot_agile_revision);
ROLLBACK;

\echo
\echo '==== op=workflow.transition user=hot plan=generic ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_state_for_update(:'hot_tr_item');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_status_belongs_to_version(:'simple_in_progress', 'in_progress', :'simple_version');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_project_update(:'simple_in_progress', :'simple_version', NULL, false, :'hot_tr_item', :hot_tr_revision);
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_agile_status_key('in_progress', :'hot_tr_item', 'in_progress');
ROLLBACK;

\echo
\echo '==== op=workflow.start user=hot plan=generic ===='
BEGIN;
-- Work item without workflow row as in WorkflowOperations.Start.prepare (not timed there, not explained here).
EXECUTE op_create_number(:'hot_project');
SELECT next_number - 1 AS new_number, uuidv7() AS new_id FROM work_item_number_seq WHERE project_id = :'hot_project' \gset
EXECUTE op_create_item(:'new_id', :'hot_project', :new_number, :'type_id', 'Created item by explain-all', :'new_number', :'hot_user', :'hot_user', :'hot_level');
EXECUTE op_create_schedule(:'new_id');
EXECUTE op_create_agile(:'new_id', :'hot_project', NULL, lpad(:'new_number', 8, '0'));
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_status_belongs_to_version(:'simple_open', 'open', :'simple_version');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_work_item_exists(:'new_id');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_project_insert(:'new_id', :'simple_open', :'simple_version', NULL, :'new_id');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_agile_status_key('open', :'new_id', 'open');
ROLLBACK;

\echo
\echo '==== op=workitem.get user=cold plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_get(:'cold_user', :'action', :'cold_item');

\echo
\echo '==== op=workitem.list user=cold plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_list(:'cold_user', :'action', :'cold_project', 51);

\echo
\echo '==== op=workitem.list.keyset user=cold plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_list_keyset(:'cold_user', :'action', :'cold_project', :cold_after_number, :'cold_after_id', 51);

\echo
\echo '==== op=workitem.count user=cold plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_count(:'cold_user', :'action', :'cold_project', 'open');

\echo
\echo '==== op=board.load user=cold plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_board(:'cold_user', :'action', :'hot', :'hot');

\echo
\echo '==== op=gantt.load.plan user=cold plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_gantt_plan(:'cold_user', :'action', :'hot');

\echo
\echo '==== op=gantt.load.dependencies user=cold plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_gantt_dependencies(:'cold_user', :'action', :'hot', :'cold_user', :'action');

\echo
\echo '==== op=workitem.create user=cold plan=generic ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_number(:'cold_project');
SELECT next_number - 1 AS new_number, uuidv7() AS new_id FROM work_item_number_seq WHERE project_id = :'cold_project' \gset
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_item(:'new_id', :'cold_project', :new_number, :'type_id', 'Created item by explain-all', :'new_number', :'cold_user', :'cold_user', :'cold_level');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_workflow(:'new_id', :'cold_project', :'simple_open', :'simple_version');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_schedule(:'new_id');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_create_agile(:'new_id', :'cold_project', 'open', lpad(:'new_number', 8, '0'));
ROLLBACK;

\echo
\echo '==== op=workitem.update_title user=cold plan=generic ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_update_title('Item updated by explain-all', :'cold_item', :cold_item_revision);
ROLLBACK;

\echo
\echo '==== op=agile.rerank user=cold plan=generic ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_rerank(:'cold_rank' || 'z', :'cold_item', :cold_agile_revision);
ROLLBACK;

\echo
\echo '==== op=workflow.transition user=cold plan=generic ===='
BEGIN;
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_state_for_update(:'cold_tr_item');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_status_belongs_to_version(:'simple_in_progress', 'in_progress', :'simple_version');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_project_update(:'simple_in_progress', :'simple_version', NULL, false, :'cold_tr_item', :cold_tr_revision);
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_agile_status_key('in_progress', :'cold_tr_item', 'in_progress');
ROLLBACK;

\echo
\echo '==== op=workflow.start user=cold plan=generic ===='
BEGIN;
-- Work item without workflow row as in WorkflowOperations.Start.prepare (not timed there, not explained here).
EXECUTE op_create_number(:'cold_project');
SELECT next_number - 1 AS new_number, uuidv7() AS new_id FROM work_item_number_seq WHERE project_id = :'cold_project' \gset
EXECUTE op_create_item(:'new_id', :'cold_project', :new_number, :'type_id', 'Created item by explain-all', :'new_number', :'cold_user', :'cold_user', :'cold_level');
EXECUTE op_create_schedule(:'new_id');
EXECUTE op_create_agile(:'new_id', :'cold_project', NULL, lpad(:'new_number', 8, '0'));
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_status_belongs_to_version(:'simple_open', 'open', :'simple_version');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_work_item_exists(:'new_id');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_project_insert(:'new_id', :'simple_open', :'simple_version', NULL, :'new_id');
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_agile_status_key('open', :'new_id', 'open');
ROLLBACK;

\echo
\echo '==== op=workflow.status_belongs_to_version user=- plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_status_belongs_to_version(:'simple_in_progress', 'in_progress', :'simple_version');
\if :has_migration

\echo
\echo '==== op=workflow.open_tickets.first user=- plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_open_tickets(:'mig_from', '00000000-0000-0000-0000-000000000000', 500);

\echo
\echo '==== op=workflow.open_tickets.later user=- plan=generic ===='
EXPLAIN (ANALYZE, BUFFERS, SETTINGS) EXECUTE op_open_tickets(:'mig_from', :'mig_after', 500);
\endif

RESET plan_cache_mode;
DEALLOCATE ALL;
