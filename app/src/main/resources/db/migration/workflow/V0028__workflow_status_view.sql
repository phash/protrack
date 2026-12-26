-- Versionierte Leseview von workflow: Status mit Name, Workflow und Projekt (S1-5, Spec 6.1, 6.4). project_id NULL = globaler
-- Workflow. Auch Status, die nur noch in früheren Versionen des Workflows vorkommen, denn Tickets stehen noch darin.
CREATE VIEW v_workflow_status_v1 AS
SELECT s.id, s.definition_id, d.name AS definition_name, d.project_id, s.name, s.category
  FROM workflow_status s
  JOIN workflow_definition d ON d.id = s.definition_id;

-- Neue Statistik schon nach 500 geänderten Zeilen, wie für die Tabellen der Suche in V0027.
ALTER TABLE work_item_workflow SET (autovacuum_analyze_scale_factor = 0, autovacuum_analyze_threshold = 500);
