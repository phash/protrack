-- Offene Tickets einer Version stapelweise nach work_item_id (Besitzer: workflow; BatchWorkflowMigrationJob.openTickets).
-- Ohne Index las der generische Plan den Primärschlüssel in work_item_id-Reihenfolge und filterte die Version
-- (perf/diagnose/2026-12-11/befund.md, Abschnitt f).
CREATE INDEX work_item_workflow_definition_version_idx ON work_item_workflow (definition_version_id, work_item_id);
