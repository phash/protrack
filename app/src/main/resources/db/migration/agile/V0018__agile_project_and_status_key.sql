-- Projekt und Statusschlüssel je Agile-Zeile für board.load (Umbau E-1a, ADR 0008).
-- project_id ist über den zusammengesetzten Fremdschlüssel an das Projekt des Tickets gebunden und damit keine gepflegte Kopie.
-- status_key ist die einzige gepflegte Kopie über eine Modulgrenze (workflow_status.key, ADR 0008); NULL, solange das Ticket
-- noch keinen Workflow hat. Kollation wie workflow_status.key (Standard der Datenbank), damit ORDER BY a.status_key dieselbe
-- Ordnung liefert wie ORDER BY wf.status_key.
-- ADD COLUMN ... NOT NULL ohne Default scheitert auf gefüllten Tabellen. Das ist gewollt: Stufe 0 hat keine Produktivdaten,
-- die Messvolumes werden neu erzeugt (E-G3-3, Nachtrag 2026-12-12); die Migration füllt nichts nach.
ALTER TABLE work_item_agile ADD COLUMN project_id uuid NOT NULL;
ALTER TABLE work_item_agile ADD COLUMN status_key text;
ALTER TABLE work_item_agile
    ADD FOREIGN KEY (project_id, work_item_id) REFERENCES work_item (project_id, id) ON DELETE RESTRICT;

-- board.load liest die Zeilen eines Projekts in Ausgabereihenfolge (status_key, rank) ohne Sort (Spike E-1a).
CREATE INDEX work_item_agile_board_idx ON work_item_agile (project_id, status_key, rank);

-- Ein Parallel-Worker kostet auf 1 CPU mehr Startzeit als die ganze Abfrage ohne Worker (Spike E-1a, ADR 0002 Nachtrag).
ALTER TABLE work_item_agile SET (parallel_workers = 0);

-- Versionierte Leseview von agile mit Projekt und Statusschlüssel; v_agile_item_v1 bleibt unverändert.
CREATE VIEW v_agile_item_v2 AS
SELECT work_item_id, project_id, status_key, rank, sprint_id, release_id, revision FROM work_item_agile;
