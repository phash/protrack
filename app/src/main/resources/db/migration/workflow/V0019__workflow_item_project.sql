-- Projekt je Workflow-Zeile für workitem.count (Umbau E-1a, ADR 0008).
-- project_id ist über den zusammengesetzten Fremdschlüssel an das Projekt des Tickets gebunden und damit keine gepflegte Kopie;
-- der StatusProjector liest es beim Anlegen über v_workitem_item_v1.
-- ADD COLUMN ... NOT NULL ohne Default scheitert auf gefüllten Tabellen. Das ist gewollt: Stufe 0 hat keine Produktivdaten,
-- die Messvolumes werden neu erzeugt (E-G3-3, Nachtrag 2026-12-12); die Migration füllt nichts nach.
ALTER TABLE work_item_workflow ADD COLUMN project_id uuid NOT NULL;
ALTER TABLE work_item_workflow
    ADD FOREIGN KEY (project_id, work_item_id) REFERENCES work_item (project_id, id) ON DELETE RESTRICT;

-- Offene Workflow-Zeilen eines Projekts ohne Proben in work_item_workflow_pkey (Spike E-1a, Kandidat A).
CREATE INDEX work_item_workflow_project_idx ON work_item_workflow (project_id, status_id) INCLUDE (work_item_id);

-- Ein Parallel-Worker kostet auf 1 CPU mehr Startzeit als die ganze Abfrage ohne Worker (Spike E-1a, ADR 0002 Nachtrag).
ALTER TABLE work_item_workflow SET (parallel_workers = 0);

-- Versionierte Leseview von workflow mit Projekt; v_workflow_item_v1 bleibt unverändert.
CREATE VIEW v_workflow_item_v2 AS
SELECT wiw.work_item_id, wiw.project_id, wiw.status_id, ws.key AS status_key, ws.category AS status_category,
       wiw.definition_version_id, wiw.revision
  FROM work_item_workflow wiw
  JOIN workflow_status ws ON ws.id = wiw.status_id;
