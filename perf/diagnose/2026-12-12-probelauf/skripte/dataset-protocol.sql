-- Dataset protocol of one suite volume (G3 plan, task 44, step 1). Read only.
\pset pager off
SELECT now() AS at, current_database(), pg_size_pretty(pg_database_size(current_database())) AS db_size;
SELECT installed_rank, version, description, installed_on, success FROM flyway_schema_history ORDER BY installed_rank;
SELECT id AS hot FROM v_project_project_v1 WHERE key = 'P000' \gset
SELECT (SELECT count(*) FROM work_item) AS work_items_total,
       (SELECT count(*) FROM v_workflow_item_v1 WHERE status_category <> 'done') AS work_items_open,
       (SELECT count(*) FROM work_item WHERE project_id = :'hot') AS hot_project_total,
       (SELECT count(*) FROM work_item w JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id
         WHERE w.project_id = :'hot' AND wf.status_category <> 'done') AS hot_project_open,
       (SELECT count(*) FROM work_item WHERE title LIKE 'Created item %') AS created_by_earlier_runs,
       (SELECT count(*) FROM work_item WHERE title LIKE 'Item updated by %') AS titles_updated_by_earlier_runs,
       (SELECT count(*) FROM work_item WHERE revision > 1) AS work_items_revision_gt_1,
       (SELECT count(*) FROM work_item_agile WHERE revision > 1) AS agile_revision_gt_1,
       (SELECT count(*) FROM work_item_workflow WHERE revision > 1) AS workflow_revision_gt_1;
-- Migration groups: version of the open tickets per group (version 2 = migrated an odd number of times by earlier runs).
SELECT d.key, v.version, count(*) AS open_tickets
  FROM work_item_workflow ww
  JOIN workflow_status s ON s.id = ww.status_id
  JOIN workflow_definition_version v ON v.id = ww.definition_version_id
  JOIN workflow_definition d ON d.id = v.definition_id
 WHERE d.key LIKE 'perf\_mig\_%' AND NOT s.is_end
 GROUP BY d.key, v.version ORDER BY d.key, v.version;
SELECT relname, n_live_tup, n_dead_tup, n_mod_since_analyze, last_analyze, last_autoanalyze, last_vacuum, last_autovacuum
  FROM pg_stat_user_tables ORDER BY relname;
