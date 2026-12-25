-- Definitionen mit Name und Geltungsbereich, Bindung an Typen, letzter offener Status (S1-3, Spec 6.1, 6.2, 7.1; Besitzer: workflow).
-- Läuft auch auf einer Datenbank mit Definitionen und Tickets: name entsteht aus key, Tickets ohne Ablauf bekommen den
-- Startstatus der Vorgabe. created_at vorhandener Versionen ist der Zeitpunkt dieser Migration, created_by bleibt leer.
--
-- Der Dienst prüft unter den Sperren aus Spec 7.3:
--   * Eine Projektdefinition nutzt keinen globalen Schlüssel und umgekehrt.
--   * Das Muster des Schlüssels; Messdaten tragen andere Schlüssel, deshalb steht hier kein CHECK.
--   * key, project_id, workflow_status.is_end und gespeicherte Versionen bleiben unverändert.
--   * Der Typ einer Bindung ist im Projekt nutzbar.

-- project_id NULL = globale Definition. is_fixed: die Vorgabe für Typen ohne Bindung, genau eine und nicht löschbar.
ALTER TABLE workflow_definition
    DROP CONSTRAINT workflow_definition_key_key,
    ADD COLUMN project_id uuid NULL REFERENCES project (id) ON DELETE RESTRICT,
    ADD COLUMN name       text,
    ADD COLUMN is_fixed   boolean NOT NULL DEFAULT false,
    ADD COLUMN revision   bigint NOT NULL DEFAULT 1;
UPDATE workflow_definition SET name = key;
ALTER TABLE workflow_definition
    ALTER COLUMN name SET NOT NULL,
    ADD CONSTRAINT workflow_definition_name_check CHECK (name ~ '\S' AND char_length(name) <= 100),
    ADD CONSTRAINT workflow_definition_fixed_global_check CHECK (NOT is_fixed OR project_id IS NULL);

CREATE UNIQUE INDEX workflow_definition_global_key_uq ON workflow_definition (key) WHERE project_id IS NULL;
CREATE UNIQUE INDEX workflow_definition_project_key_uq ON workflow_definition (project_id, key) WHERE project_id IS NOT NULL;
CREATE UNIQUE INDEX workflow_definition_fixed_uq ON workflow_definition (is_fixed) WHERE is_fixed;

ALTER TABLE workflow_definition_version
    ADD COLUMN created_at timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN created_by uuid NULL REFERENCES app_user (id) ON DELETE RESTRICT;

-- Name und Kategorie gehören zum Status und gelten für alle Versionen; das BPMN hält nur den Stand beim Speichern fest.
ALTER TABLE workflow_status ADD COLUMN name text;
UPDATE workflow_status SET name = key;
ALTER TABLE workflow_status
    ALTER COLUMN name SET NOT NULL,
    ADD CONSTRAINT workflow_status_name_check CHECK (name ~ '\S' AND char_length(name) <= 100);

-- Je Typ höchstens eine globale Bindung (project_id NULL) und eine je Projekt.
CREATE TABLE workflow_binding (
    type_id       uuid NOT NULL REFERENCES work_item_type (id) ON DELETE RESTRICT,
    project_id    uuid NULL REFERENCES project (id) ON DELETE RESTRICT,
    definition_id uuid NOT NULL REFERENCES workflow_definition (id) ON DELETE RESTRICT
);

CREATE UNIQUE INDEX workflow_binding_global_uq ON workflow_binding (type_id) WHERE project_id IS NULL;
CREATE UNIQUE INDEX workflow_binding_project_uq ON workflow_binding (type_id, project_id) WHERE project_id IS NOT NULL;
-- Ob eine Definition gebunden ist, und die Fremdschlüssel beim Löschen einer Definition und eines Projekts.
CREATE INDEX workflow_binding_definition_idx ON workflow_binding (definition_id);
CREATE INDEX workflow_binding_project_idx ON workflow_binding (project_id) WHERE project_id IS NOT NULL;

-- Eine Projektdefinition gilt nur in ihrem Projekt, nie global. Es genügt, die Bindung zu prüfen: Das Projekt einer Definition
-- ändert sich nie. Eine fehlende Definition meldet der Fremdschlüssel.
CREATE FUNCTION workflow_binding_scope() RETURNS trigger
    LANGUAGE plpgsql
AS $$
DECLARE
    definition_project uuid;
BEGIN
    SELECT d.project_id INTO definition_project FROM workflow_definition d WHERE d.id = NEW.definition_id;
    IF definition_project IS NOT NULL AND definition_project IS DISTINCT FROM NEW.project_id THEN
        RAISE EXCEPTION 'workflow_binding_scope: definition % does not allow project_id %', NEW.definition_id, NEW.project_id
            USING ERRCODE = '23514', CONSTRAINT = 'workflow_binding_scope';
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER workflow_binding_scope
    BEFORE INSERT OR UPDATE ON workflow_binding
    FOR EACH ROW EXECUTE FUNCTION workflow_binding_scope();

-- Letzter offener Status, nur gesetzt, solange das Ticket in einem End-Status steht; schreibt nur der StatusProjector.
-- Der Teilindex dient dem Fremdschlüssel beim Löschen eines Status.
ALTER TABLE work_item_workflow
    ADD COLUMN last_open_status_id uuid NULL REFERENCES workflow_status (id) ON DELETE RESTRICT;
CREATE INDEX work_item_workflow_last_open_status_idx ON work_item_workflow (last_open_status_id)
    WHERE last_open_status_id IS NOT NULL;

-- Vorgabe „Einfach“ (Spec 7.6) mit festen IDs, gleich der Vorlage `simple`. Das BPMN ist die Ausgabe des BpmnGenerator;
-- @{ steht für das Dollarzeichen mit Klammer, das Flyway sonst als Platzhalter läse.
INSERT INTO workflow_definition (id, key, name, is_fixed) VALUES
    ('00000000-0000-7000-8000-000000000401', 'simple', 'Einfach', true);

INSERT INTO workflow_status (id, definition_id, key, name, category, is_end) VALUES
    ('00000000-0000-7000-8000-000000000411', '00000000-0000-7000-8000-000000000401', 'open', 'Offen', 'open', false),
    ('00000000-0000-7000-8000-000000000412', '00000000-0000-7000-8000-000000000401', 'in_progress', 'In Arbeit', 'in_progress', false),
    ('00000000-0000-7000-8000-000000000413', '00000000-0000-7000-8000-000000000401', 'done', 'Erledigt', 'done', true);

INSERT INTO workflow_definition_version (id, definition_id, version, needs_engine, bpmn_xml) VALUES
    ('00000000-0000-7000-8000-000000000402', '00000000-0000-7000-8000-000000000401', 1, false, replace($bpmn$<?xml version="1.0" encoding="UTF-8"?><definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL" xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xmlns:protrack="https://protrack.org/bpmn" targetNamespace="https://protrack.org/bpmn" protrack:format="1"><process id="wf_00000000000070008000000000000401" isExecutable="true"><extensionElements><protrack:status protrack:key="open" protrack:name="Offen" protrack:category="open" protrack:end="false"/><protrack:status protrack:key="in_progress" protrack:name="In Arbeit" protrack:category="in_progress" protrack:end="false"/><protrack:status protrack:key="done" protrack:name="Erledigt" protrack:category="done" protrack:end="true"/><protrack:transition protrack:key="start_work" protrack:name="Arbeit beginnen" protrack:from="open" protrack:to="in_progress"/><protrack:transition protrack:key="finish" protrack:name="Erledigen" protrack:from="in_progress" protrack:to="done"/><protrack:transition protrack:key="stop_work" protrack:name="Zurück zu Offen" protrack:from="in_progress" protrack:to="open"/></extensionElements><startEvent id="start"/><sequenceFlow id="start_flow" sourceRef="start" targetRef="status_open"/><userTask id="status_open" protrack:status="open"/><sequenceFlow id="to_gw_open" sourceRef="status_open" targetRef="gw_open"/><exclusiveGateway id="gw_open"/><sequenceFlow id="tr_start_work" sourceRef="gw_open" targetRef="status_in_progress"/><userTask id="status_in_progress" protrack:status="in_progress"/><sequenceFlow id="to_gw_in_progress" sourceRef="status_in_progress" targetRef="gw_in_progress"/><exclusiveGateway id="gw_in_progress"/><sequenceFlow id="tr_finish" sourceRef="gw_in_progress" targetRef="status_done"><conditionExpression xsi:type="tFormalExpression">@{protrack_transition == 'finish'}</conditionExpression></sequenceFlow><sequenceFlow id="tr_stop_work" sourceRef="gw_in_progress" targetRef="status_open"><conditionExpression xsi:type="tFormalExpression">@{protrack_transition == 'stop_work'}</conditionExpression></sequenceFlow><endEvent id="status_done" protrack:status="done"/></process></definitions>$bpmn$, '@{', '$' || '{'));

-- Tickets ohne Ablauf (S1-2a, S1-2b). Keines davon hat eine Zeile in agile, deren status_key nachzuführen wäre: Beide entstehen
-- bisher nur in Messdaten, und dort gemeinsam.
INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id)
SELECT w.id, w.project_id, '00000000-0000-7000-8000-000000000411', '00000000-0000-7000-8000-000000000402'
  FROM v_workitem_item_v1 w
 WHERE NOT EXISTS (SELECT 1 FROM work_item_workflow x WHERE x.work_item_id = w.id);
