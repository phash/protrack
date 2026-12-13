-- Statistics state of one suite volume before and after the diagnosis runs (rebuild plan E-1a, task 59). Read only.
-- Question from task 58: the counters of pg_stat_user_tables are empty in the volume baseline. Autovacuum decides on these counters
-- (n_dead_tup, n_mod_since_analyze, n_ins_since_vacuum against reltuples from pg_class), the planner on pg_class and pg_statistic.
\pset pager off
SELECT now() AS at, stats_reset, xact_commit, tup_inserted, tup_updated FROM pg_stat_database WHERE datname = current_database();
SELECT name, setting FROM pg_settings
 WHERE name IN ('autovacuum', 'autovacuum_naptime', 'autovacuum_vacuum_scale_factor', 'autovacuum_vacuum_threshold',
                'autovacuum_analyze_scale_factor', 'autovacuum_analyze_threshold', 'autovacuum_vacuum_insert_scale_factor',
                'autovacuum_vacuum_insert_threshold', 'track_counts')
 ORDER BY name;
SELECT c.relname, c.reltuples::bigint, c.relpages, c.relallvisible,
       round(100.0 * c.relallvisible / nullif(c.relpages, 0), 1) AS pct_all_visible,
       (SELECT count(*) FROM pg_stats s WHERE s.schemaname = n.nspname AND s.tablename = c.relname) AS pg_stats_columns,
       st.n_live_tup, st.n_dead_tup, st.n_mod_since_analyze, st.n_ins_since_vacuum,
       st.last_vacuum, st.last_autovacuum, st.last_analyze, st.last_autoanalyze
  FROM pg_class c
  JOIN pg_namespace n ON n.oid = c.relnamespace
  LEFT JOIN pg_stat_user_tables st ON st.relid = c.oid
 WHERE n.nspname = 'public' AND c.relkind = 'r'
   AND c.relname IN ('work_item', 'work_item_agile', 'work_item_workflow', 'work_item_number_seq', 'dependency', 'work_item_schedule',
                     'workflow_status', 'project')
 ORDER BY c.relname;
-- All tables with planner statistics but without counters (the case of the baseline volume).
SELECT count(*) FILTER (WHERE st.n_live_tup = 0 AND c.reltuples > 1000) AS tables_with_rows_but_zero_counters,
       count(*) FILTER (WHERE c.reltuples > 1000) AS tables_with_rows
  FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace LEFT JOIN pg_stat_user_tables st ON st.relid = c.oid
 WHERE n.nspname = 'public' AND c.relkind = 'r';
SELECT extname, extversion FROM pg_extension ORDER BY extname;
