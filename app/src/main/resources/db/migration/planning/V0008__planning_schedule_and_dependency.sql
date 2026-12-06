-- Planzeile je Arbeitspaket und Abhängigkeiten (Besitzer: planning). Dauer, Versatz und Aufwand in Minuten.
CREATE TABLE work_item_schedule (
    work_item_id           uuid PRIMARY KEY REFERENCES work_item (id) ON DELETE RESTRICT,
    start_at               timestamptz,
    end_at                 timestamptz,
    duration_min           bigint CHECK (duration_min >= 0),
    schedule_mode          text NOT NULL DEFAULT 'auto' CHECK (schedule_mode IN ('auto', 'manual')),
    task_type              text NOT NULL DEFAULT 'fixed_duration' CHECK (task_type IN ('fixed_duration', 'fixed_units', 'fixed_work')),
    effort_driven          boolean NOT NULL DEFAULT false,
    constraint_type        text NOT NULL DEFAULT 'asap' CHECK (constraint_type IN ('asap', 'snet', 'mso', 'mfo')),
    constraint_at          timestamptz,
    dates_derived          boolean NOT NULL DEFAULT false,
    actual_start_at        timestamptz,
    actual_end_at          timestamptz,
    remaining_duration_min bigint CHECK (remaining_duration_min >= 0),
    percent_done           smallint CHECK (percent_done BETWEEN 0 AND 100),
    estimate_min           bigint CHECK (estimate_min >= 0),
    remaining_min          bigint CHECK (remaining_min >= 0),
    story_points           numeric(6, 1),
    revision               bigint NOT NULL DEFAULT 1
);

-- Zyklen prüft der Rechenkern, nicht die Datenbank.
CREATE TABLE dependency (
    id             uuid PRIMARY KEY,
    project_id     uuid NOT NULL REFERENCES project (id) ON DELETE RESTRICT,
    predecessor_id uuid NOT NULL REFERENCES work_item_schedule (work_item_id) ON DELETE CASCADE,
    successor_id   uuid NOT NULL REFERENCES work_item_schedule (work_item_id) ON DELETE CASCADE,
    type           text NOT NULL CHECK (type IN ('FS', 'SS', 'FF', 'SF')),
    lag_min        bigint NOT NULL DEFAULT 0,
    UNIQUE (predecessor_id, successor_id),
    CHECK (predecessor_id <> successor_id)
);

CREATE INDEX dependency_project_idx ON dependency (project_id);
