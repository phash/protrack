-- Projekte, Sichtbarkeitsstufen, Rollen und Berechtigungen (Besitzer: project).
CREATE TABLE project (
    id        uuid PRIMARY KEY,
    key       text NOT NULL UNIQUE,
    name      text NOT NULL,
    time_zone text NOT NULL
);

-- Rang 0 ist die offenste Stufe; höherer Rang ist restriktiver.
CREATE TABLE security_level (
    id         uuid PRIMARY KEY,
    project_id uuid NOT NULL REFERENCES project (id) ON DELETE RESTRICT,
    key        text NOT NULL,
    rank       smallint NOT NULL CHECK (rank >= 0),
    UNIQUE (project_id, key),
    UNIQUE (project_id, rank)
);

CREATE TABLE project_role (
    id             uuid PRIMARY KEY,
    project_id     uuid NOT NULL REFERENCES project (id) ON DELETE RESTRICT,
    key            text NOT NULL,
    clearance_rank smallint NOT NULL DEFAULT 0 CHECK (clearance_rank >= 0),
    UNIQUE (project_id, key)
);

CREATE TABLE role_permission (
    role_id uuid NOT NULL REFERENCES project_role (id) ON DELETE CASCADE,
    action  text NOT NULL CONSTRAINT role_permission_action_check CHECK (action IN (
        'view', 'create', 'edit', 'transition', 'approve', 'plan', 'set_baseline', 'close_version',
        'publish_release', 'deploy_workflow', 'start_migration', 'approve_plugin', 'administer'
    )),
    PRIMARY KEY (role_id, action)
);

CREATE TABLE role_member (
    role_id  uuid NOT NULL REFERENCES project_role (id) ON DELETE CASCADE,
    group_id uuid NOT NULL REFERENCES user_group (id) ON DELETE RESTRICT,
    PRIMARY KEY (role_id, group_id)
);

CREATE INDEX role_member_group_idx ON role_member (group_id);
