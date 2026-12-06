-- Versionierte Leseview von workflow: Ablaufzustand je Arbeitspaket mit Schlüssel und Kategorie des Status.
CREATE VIEW v_workflow_item_v1 AS
SELECT wiw.work_item_id, wiw.status_id, ws.key AS status_key, ws.category AS status_category,
       wiw.definition_version_id, wiw.revision
  FROM work_item_workflow wiw
  JOIN workflow_status ws ON ws.id = wiw.status_id;
