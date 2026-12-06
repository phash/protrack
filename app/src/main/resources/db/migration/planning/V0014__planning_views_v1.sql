-- Versionierte Leseviews von planning; Spalten in der Reihenfolge der Tabellen.
CREATE VIEW v_planning_schedule_v1 AS
SELECT work_item_id, start_at, end_at, duration_min, schedule_mode, task_type, effort_driven, constraint_type,
       constraint_at, dates_derived, actual_start_at, actual_end_at, remaining_duration_min, percent_done,
       estimate_min, remaining_min, story_points, revision
  FROM work_item_schedule;

CREATE VIEW v_planning_dependency_v1 AS
SELECT id, project_id, predecessor_id, successor_id, type, lag_min FROM dependency;
