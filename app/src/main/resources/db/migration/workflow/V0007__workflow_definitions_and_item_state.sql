-- Workflow-Definitionen, Versionen, Status und Ablaufzustand je Arbeitspaket (Besitzer: workflow).
CREATE TABLE workflow_definition (
    id  uuid PRIMARY KEY,
    key text NOT NULL UNIQUE
);

CREATE TABLE workflow_definition_version (
    id            uuid PRIMARY KEY,
    definition_id uuid NOT NULL REFERENCES workflow_definition (id) ON DELETE RESTRICT,
    version       int NOT NULL,
    bpmn_xml      text NOT NULL,
    needs_engine  boolean NOT NULL,
    UNIQUE (definition_id, version)
);

-- Ein Status behält seine id über alle Versionen einer Definition.
CREATE TABLE workflow_status (
    id            uuid PRIMARY KEY,
    definition_id uuid NOT NULL REFERENCES workflow_definition (id) ON DELETE RESTRICT,
    key           text NOT NULL,
    category      text NOT NULL CHECK (category IN ('open', 'in_progress', 'done')),
    is_end        boolean NOT NULL,
    UNIQUE (definition_id, key)
);

-- status_id schreibt nur der StatusProjector.
CREATE TABLE work_item_workflow (
    work_item_id          uuid PRIMARY KEY REFERENCES work_item (id) ON DELETE RESTRICT,
    status_id             uuid NOT NULL REFERENCES workflow_status (id) ON DELETE RESTRICT,
    definition_version_id uuid NOT NULL REFERENCES workflow_definition_version (id) ON DELETE RESTRICT,
    process_instance_id   text,
    revision              bigint NOT NULL DEFAULT 1
);

CREATE INDEX work_item_workflow_status_idx ON work_item_workflow (status_id);
