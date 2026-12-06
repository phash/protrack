-- Typen, Nummernzähler je Projekt und Arbeitspakete (Besitzer: workitem).
CREATE TABLE work_item_type (
    id           uuid PRIMARY KEY,
    key          text NOT NULL UNIQUE,
    capabilities text[] NOT NULL
        CHECK (capabilities <@ ARRAY['schedulable', 'milestone', 'container', 'estimable', 'sprintable', 'subitem'])
);

-- Der Zähler liegt bei workitem, damit workitem nicht in project schreibt.
CREATE TABLE work_item_number_seq (
    project_id  uuid PRIMARY KEY REFERENCES project (id) ON DELETE RESTRICT,
    next_number bigint NOT NULL DEFAULT 1
);

-- path besteht aus den number-Werten der Vorfahren und der eigenen, zum Beispiel 12.340.341.
CREATE TABLE work_item (
    id                uuid PRIMARY KEY,
    project_id        uuid NOT NULL REFERENCES project (id) ON DELETE RESTRICT,
    number            bigint NOT NULL,
    type_id           uuid NOT NULL REFERENCES work_item_type (id),
    title             text NOT NULL,
    description       text,
    custom            jsonb NOT NULL DEFAULT '{}',
    parent_id         uuid,
    path              ltree NOT NULL,
    outline_number    text,
    owner_id          uuid REFERENCES app_user (id) ON DELETE RESTRICT,
    reporter_id       uuid REFERENCES app_user (id) ON DELETE RESTRICT,
    priority          smallint,
    security_level_id uuid NOT NULL REFERENCES security_level (id) ON DELETE RESTRICT,
    revision          bigint NOT NULL DEFAULT 1,
    UNIQUE (project_id, number),
    UNIQUE (project_id, id),
    FOREIGN KEY (project_id, parent_id) REFERENCES work_item (project_id, id)
);

CREATE INDEX work_item_path_gist ON work_item USING gist (path);
CREATE INDEX work_item_custom_gin ON work_item USING gin (custom);
