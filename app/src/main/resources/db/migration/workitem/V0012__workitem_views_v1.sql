-- Versionierte Leseviews von workitem; Spalten in der Reihenfolge der Tabellen.
CREATE VIEW v_workitem_type_v1 AS SELECT id, key, capabilities FROM work_item_type;

CREATE VIEW v_workitem_item_v1 AS
SELECT id, project_id, number, type_id, title, description, custom, parent_id, path, outline_number,
       owner_id, reporter_id, priority, security_level_id, revision
  FROM work_item;
