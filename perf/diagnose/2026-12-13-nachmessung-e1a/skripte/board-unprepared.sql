-- Tor 2 after the rebuild E-1a (task 58, step 4): board.load as KernelOperations runs it, without a server-side prepared statement
-- (pgjdbc prepareThreshold 0, unnamed statement), so PostgreSQL plans every execution with the real values (custom plan) under
-- plan_cache_mode = auto. Here the values stand as literals in the statement text; EXPLAIN shows planning and execution time.
-- SQL text of KernelOperations.boardLoad; access predicate as in perf/scripts/explain-all.sql (AccessPredicateSql.workItem).
-- Five executions per user, hot user (user00000) and cold user (user00024), both read the hot project P000 as in the load. Read only.
\set ON_ERROR_STOP on
\pset pager off
\timing off
SET plan_cache_mode = auto;
SHOW plan_cache_mode;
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
\set action view
SELECT id AS hot FROM v_project_project_v1 WHERE key = 'P000' \gset
SELECT id AS hot_user FROM v_identity_user_v1 WHERE login = 'user00000' \gset
SELECT id AS cold_user FROM v_identity_user_v1 WHERE login = 'user00024' \gset
SELECT format($q$EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT w.id, w.number, w.title, wf.status_key, a.rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
  JOIN v_agile_item_v2 a ON a.work_item_id = w.id
 WHERE w.project_id = %1$L::uuid AND a.project_id = %1$L::uuid AND wf.status_category <> 'done' AND %2$s
 ORDER BY a.status_key, a.rank
 LIMIT 500$q$, :'hot',
  replace(replace(replace(:'acc_template', '$itemAlias', 'w'), ':userId', quote_literal(u) || '::uuid'), ':action',
          quote_literal(:'action') || '::varchar')) AS stmt
  FROM (VALUES (:'hot_user')) v(u) \gset hot_
SELECT format($q$EXPLAIN (ANALYZE, BUFFERS, SETTINGS)
SELECT w.id, w.number, w.title, wf.status_key, a.rank
  FROM v_workitem_item_v1 w
  JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
  JOIN v_agile_item_v2 a ON a.work_item_id = w.id
 WHERE w.project_id = %1$L::uuid AND a.project_id = %1$L::uuid AND wf.status_category <> 'done' AND %2$s
 ORDER BY a.status_key, a.rank
 LIMIT 500$q$, :'hot',
  replace(replace(replace(:'acc_template', '$itemAlias', 'w'), ':userId', quote_literal(u) || '::uuid'), ':action',
          quote_literal(:'action') || '::varchar')) AS stmt
  FROM (VALUES (:'cold_user')) v(u) \gset cold_
\echo hot: user=:hot_user project=:hot cold: user=:cold_user
\echo :hot_stmt

\echo '==== op=board.load user=hot plan=unprepared run=1 ===='
:hot_stmt;
\echo '==== op=board.load user=hot plan=unprepared run=2 ===='
:hot_stmt;
\echo '==== op=board.load user=hot plan=unprepared run=3 ===='
:hot_stmt;
\echo '==== op=board.load user=hot plan=unprepared run=4 ===='
:hot_stmt;
\echo '==== op=board.load user=hot plan=unprepared run=5 ===='
:hot_stmt;
\echo '==== op=board.load user=cold plan=unprepared run=1 ===='
:cold_stmt;
\echo '==== op=board.load user=cold plan=unprepared run=2 ===='
:cold_stmt;
\echo '==== op=board.load user=cold plan=unprepared run=3 ===='
:cold_stmt;
\echo '==== op=board.load user=cold plan=unprepared run=4 ===='
:cold_stmt;
\echo '==== op=board.load user=cold plan=unprepared run=5 ===='
:cold_stmt;
SELECT count(*) AS prepared_statements FROM pg_prepared_statements;
