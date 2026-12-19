-- Globale Rollen, Rechteschemata und Sichtbarkeitsschemata (S1-1b, Spec 7.1/7.2; Besitzer: project).
-- Ersetzt die Projektrollen aus V0003. Es gibt keine Instanz mit echten Daten; die Migration übernimmt keine Daten und
-- bricht ab, statt vorhandene Projektdaten stillschweigend zu verwerfen. Arbeitspakete erfasst die Prüfung auf
-- security_level mit: work_item.security_level_id ist NOT NULL und verweist darauf (V0005); gibt es Arbeitspakete, gibt
-- es auch security_level-Zeilen. work_item selbst liest diese Migration nicht, weil die Tabelle dem Modul workitem gehört
-- (Modulregel, TableOwnershipTest).
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM project)
       OR EXISTS (SELECT 1 FROM security_level)
       OR EXISTS (SELECT 1 FROM project_role)
       OR EXISTS (SELECT 1 FROM role_permission)
       OR EXISTS (SELECT 1 FROM role_member) THEN
        RAISE EXCEPTION 'V0023: project data present, recreate the database (S1-1b, spec 7.1)';
    END IF;
END;
$$;

-- Die beiden Views lesen Spalten, die hier entfallen; sie entstehen unten mit gleichem Namen und gleichen Spalten neu
-- (Spec 7.1; benannte Ausnahme in ViewContractTest).
DROP VIEW v_project_role_grant_v1;
DROP VIEW v_project_security_level_v1;

DROP TABLE role_member;
DROP TABLE role_permission;
DROP TABLE project_role;

CREATE TABLE role (
    id   uuid PRIMARY KEY,
    key  text NOT NULL UNIQUE,
    name text NOT NULL
);

-- agent_limit_default: Vorgabe der Agentengrenze, die beim Anlegen eines Projekts in project_agent_limit kopiert wird.
CREATE TABLE permission_scheme (
    id                  uuid PRIMARY KEY,
    key                 text NOT NULL UNIQUE,
    name                text NOT NULL,
    agent_limit_default text NOT NULL DEFAULT 'off'
        CONSTRAINT permission_scheme_agent_limit_default_check CHECK (agent_limit_default IN ('off', 'read', 'read_write'))
);

-- Dieselben 13 Aktionen wie bisher role_permission (Konzept 9, PermissionAction).
CREATE TABLE permission_scheme_grant (
    scheme_id uuid NOT NULL REFERENCES permission_scheme (id) ON DELETE CASCADE,
    role_id   uuid NOT NULL REFERENCES role (id) ON DELETE RESTRICT,
    action    text NOT NULL CONSTRAINT permission_scheme_grant_action_check CHECK (action IN (
        'view', 'create', 'edit', 'transition', 'approve', 'plan', 'set_baseline', 'close_version',
        'publish_release', 'deploy_workflow', 'start_migration', 'approve_plugin', 'administer'
    )),
    PRIMARY KEY (scheme_id, role_id, action)
);

CREATE TABLE security_scheme (
    id   uuid PRIMARY KEY,
    key  text NOT NULL UNIQUE,
    name text NOT NULL
);

-- Rang 0 ist die offenste Stufe; höherer Rang ist restriktiver. Die Eindeutigkeit des Rangs ist aufschiebbar, damit der
-- Server beim Einfügen einer Stufe die Ränge in einer Transaktion lückenlos neu nummerieren kann (Spec 7.3).
-- UNIQUE (scheme_id, id) ist Ziel der zusammengesetzten Fremdschlüssel unten: Sie binden Freigabe, Vorgabestufe und
-- Projektstufe an eine Stufe desselben Schemas.
CREATE TABLE security_scheme_level (
    id        uuid PRIMARY KEY,
    scheme_id uuid NOT NULL REFERENCES security_scheme (id) ON DELETE CASCADE,
    key       text NOT NULL,
    name      text NOT NULL,
    rank      smallint NOT NULL CHECK (rank >= 0),
    UNIQUE (scheme_id, key),
    CONSTRAINT security_scheme_level_rank_uq UNIQUE (scheme_id, rank) DEFERRABLE INITIALLY IMMEDIATE,
    CONSTRAINT security_scheme_level_scheme_id_uq UNIQUE (scheme_id, id)
);

-- Strengste Stufe, die die Rolle sieht (gespeichert die Stufe, nicht ihr Rang). Ohne Zeile sieht die Rolle genau Rang 0.
CREATE TABLE security_scheme_clearance (
    scheme_id uuid NOT NULL REFERENCES security_scheme (id) ON DELETE CASCADE,
    role_id   uuid NOT NULL REFERENCES role (id) ON DELETE RESTRICT,
    level_id  uuid NOT NULL,
    PRIMARY KEY (scheme_id, role_id),
    CONSTRAINT security_scheme_clearance_level_fk FOREIGN KEY (scheme_id, level_id)
        REFERENCES security_scheme_level (scheme_id, id) ON DELETE RESTRICT
);

-- Die Tabellen sind leer (Prüfung oben), deshalb NOT NULL ohne Vorgabewert. Die Vorgabestufe gehört zum
-- Sichtbarkeitsschema des Projekts; UNIQUE (id, security_scheme_id) ist Ziel des Fremdschlüssels aus security_level.
ALTER TABLE project
    ADD COLUMN permission_scheme_id uuid NOT NULL REFERENCES permission_scheme (id) ON DELETE RESTRICT,
    ADD COLUMN security_scheme_id   uuid NOT NULL REFERENCES security_scheme (id) ON DELETE RESTRICT,
    ADD COLUMN default_level_id     uuid NOT NULL,
    ADD COLUMN created_at           timestamptz NOT NULL DEFAULT now(),
    ADD COLUMN updated_at           timestamptz NOT NULL DEFAULT now(),
    ADD CONSTRAINT project_default_level_fk FOREIGN KEY (security_scheme_id, default_level_id)
        REFERENCES security_scheme_level (scheme_id, id) ON DELETE RESTRICT,
    ADD CONSTRAINT project_id_security_scheme_uq UNIQUE (id, security_scheme_id);

-- security_level bleibt die Stufe eines Projekts (work_item.security_level_id, Trigger und Rechteprüfung zeigen darauf);
-- Schlüssel und Rang kommen aus security_scheme_level. Je Projekt und Stufe seines Schemas genau eine Zeile. scheme_id
-- bindet die Zeile an das Sichtbarkeitsschema ihres Projekts und die Stufe an dasselbe Schema (zwei Fremdschlüssel).
-- Ein Wechsel des Sichtbarkeitsschemas (nur ohne Arbeitspakete, Spec 7.3) löscht die security_level-Zeilen des
-- Projekts, ändert Schema und Vorgabestufe in einem UPDATE von project und legt die neuen Zeilen an; dafür muss kein
-- Fremdschlüssel aufschiebbar sein.
ALTER TABLE security_level
    DROP COLUMN key,
    DROP COLUMN rank,
    ADD COLUMN scheme_id       uuid NOT NULL,
    ADD COLUMN scheme_level_id uuid NOT NULL,
    ADD CONSTRAINT security_level_project_scheme_fk FOREIGN KEY (project_id, scheme_id)
        REFERENCES project (id, security_scheme_id) ON DELETE RESTRICT,
    ADD CONSTRAINT security_level_scheme_level_fk FOREIGN KEY (scheme_id, scheme_level_id)
        REFERENCES security_scheme_level (scheme_id, id) ON DELETE RESTRICT,
    ADD CONSTRAINT security_level_project_scheme_level_key UNIQUE (project_id, scheme_level_id);

-- group_id: ON DELETE RESTRICT nach der Modulregel (user_group gehört identity); Mitgliedschaften beim Löschen einer Gruppe
-- entfernt project auf ein Ereignis von identity hin (S1-1b, Task 4).
CREATE TABLE project_member (
    project_id uuid NOT NULL REFERENCES project (id) ON DELETE CASCADE,
    role_id    uuid NOT NULL REFERENCES role (id) ON DELETE RESTRICT,
    group_id   uuid NOT NULL REFERENCES user_group (id) ON DELETE RESTRICT,
    PRIMARY KEY (project_id, role_id, group_id)
);

CREATE INDEX project_member_group_idx ON project_member (group_id);

-- Wirksame Agentengrenze je Projekt. actions NULL = alle Aktionen wie im Token; sonst nur Aktionen außerhalb der harten
-- Sperre, nicht leer und nur bei read_write.
CREATE TABLE project_agent_limit (
    project_id uuid PRIMARY KEY REFERENCES project (id) ON DELETE CASCADE,
    mode       text NOT NULL CONSTRAINT project_agent_limit_mode_check CHECK (mode IN ('off', 'read', 'read_write')),
    actions    text[] NULL,
    CONSTRAINT project_agent_limit_actions_mode_check CHECK (actions IS NULL OR mode = 'read_write'),
    -- Eine leere Liste gibt es nicht; ohne Aktionen ist die Grenze read oder off.
    CONSTRAINT project_agent_limit_actions_not_empty_check CHECK (actions IS NULL OR cardinality(actions) > 0),
    CONSTRAINT project_agent_limit_actions_check CHECK (
        actions IS NULL
        OR actions <@ ARRAY['view', 'create', 'edit', 'transition', 'plan', 'set_baseline', 'close_version']::text[]
    )
);

-- Spalten und Bedeutung unverändert, Quelle neu (S1-1b). Der Trigger work_item_security_inheritance (V0006) liest sie.
CREATE OR REPLACE VIEW v_project_security_level_v1 AS
SELECT sl.id, sl.project_id, ssl.key, ssl.rank
  FROM security_level sl
  JOIN security_scheme_level ssl ON ssl.id = sl.scheme_level_id;

-- Spalten und Bedeutung unverändert, Quelle neu (S1-1b). Eine Zeile je Mitgliedschaft (Projekt, Rolle, Gruppe) und Aktion
-- der Rolle im Rechteschema des Projekts; clearance_rank ist der Rang der Freigabestufe im Sichtbarkeitsschema des
-- Projekts, ohne Freigabe-Zeile 0.
CREATE OR REPLACE VIEW v_project_role_grant_v1 AS
SELECT pm.project_id, pm.group_id, g.action, COALESCE(lvl.rank, 0)::smallint AS clearance_rank
  FROM project_member pm
  JOIN project p ON p.id = pm.project_id
  JOIN permission_scheme_grant g ON g.scheme_id = p.permission_scheme_id AND g.role_id = pm.role_id
  LEFT JOIN security_scheme_clearance c ON c.scheme_id = p.security_scheme_id AND c.role_id = pm.role_id
  LEFT JOIN security_scheme_level lvl ON lvl.id = c.level_id;

-- Startdaten (Spec 7.2) mit festen IDs.
INSERT INTO role (id, key, name) VALUES
    ('00000000-0000-7000-8000-000000000001', 'lead', 'Projektleiter'),
    ('00000000-0000-7000-8000-000000000002', 'developer', 'Entwickler'),
    ('00000000-0000-7000-8000-000000000003', 'guest', 'Gast');

INSERT INTO permission_scheme (id, key, name, agent_limit_default) VALUES
    ('00000000-0000-7000-8000-000000000101', 'standard', 'Standard', 'off');

INSERT INTO permission_scheme_grant (scheme_id, role_id, action)
SELECT '00000000-0000-7000-8000-000000000101'::uuid, '00000000-0000-7000-8000-000000000001'::uuid, a
  FROM unnest(ARRAY[
      'view', 'create', 'edit', 'transition', 'approve', 'plan', 'set_baseline', 'close_version',
      'publish_release', 'deploy_workflow', 'start_migration', 'approve_plugin', 'administer'
  ]) AS a
UNION ALL
SELECT '00000000-0000-7000-8000-000000000101'::uuid, '00000000-0000-7000-8000-000000000002'::uuid, a
  FROM unnest(ARRAY['view', 'create', 'edit', 'transition', 'plan']) AS a
UNION ALL
SELECT '00000000-0000-7000-8000-000000000101'::uuid, '00000000-0000-7000-8000-000000000003'::uuid, 'view';

INSERT INTO security_scheme (id, key, name) VALUES
    ('00000000-0000-7000-8000-000000000201', 'standard', 'Standard');

INSERT INTO security_scheme_level (id, scheme_id, key, name, rank) VALUES
    ('00000000-0000-7000-8000-000000000202', '00000000-0000-7000-8000-000000000201', 'project', 'Projekt', 0);

INSERT INTO security_scheme_clearance (scheme_id, role_id, level_id) VALUES
    ('00000000-0000-7000-8000-000000000201', '00000000-0000-7000-8000-000000000001', '00000000-0000-7000-8000-000000000202'),
    ('00000000-0000-7000-8000-000000000201', '00000000-0000-7000-8000-000000000002', '00000000-0000-7000-8000-000000000202'),
    ('00000000-0000-7000-8000-000000000201', '00000000-0000-7000-8000-000000000003', '00000000-0000-7000-8000-000000000202');
