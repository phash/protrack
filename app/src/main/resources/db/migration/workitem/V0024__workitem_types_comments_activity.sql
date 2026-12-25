-- Typen, Grenzen der Arbeitspakete, Kommentare und Historie (S1-2a, Spec 7.1/7.2; Besitzer: workitem).
-- Es gibt keine Instanz mit echten Daten; die Migration übernimmt keine Daten und bricht ab, statt für vorhandene Typen
-- Name, Icon und Regeln zu raten.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM work_item_type) OR EXISTS (SELECT 1 FROM work_item) THEN
        RAISE EXCEPTION 'V0024: work item data present, recreate the database (S1-2a, spec 7.1)';
    END IF;
END;
$$;

-- project_id NULL = globaler Typ, sonst Typ dieses Projekts. is_fixed: fester Typ aus den Startdaten.
-- may_be_root: darf ohne Elternteil stehen. Die Tabelle ist leer (Prüfung oben), deshalb NOT NULL ohne Vorgabewert.
ALTER TABLE work_item_type
    DROP CONSTRAINT work_item_type_key_key,
    ADD COLUMN name        text NOT NULL,
    ADD COLUMN icon        text NOT NULL,
    ADD COLUMN project_id  uuid NULL REFERENCES project (id) ON DELETE RESTRICT,
    ADD COLUMN is_fixed    boolean NOT NULL DEFAULT false,
    ADD COLUMN may_be_root boolean NOT NULL DEFAULT true,
    ADD CONSTRAINT work_item_type_subitem_root_check CHECK (NOT (capabilities @> ARRAY['subitem'] AND may_be_root)),
    ADD CONSTRAINT work_item_type_milestone_container_check CHECK (NOT capabilities @> ARRAY['milestone', 'container']),
    ADD CONSTRAINT work_item_type_fixed_global_check CHECK (NOT is_fixed OR project_id IS NULL);

-- Schlüssel eindeutig unter den globalen Typen und je Projekt. Dass ein Projekttyp keinen globalen Schlüssel nutzt, prüft der Dienst.
CREATE UNIQUE INDEX work_item_type_global_key_uq ON work_item_type (key) WHERE project_id IS NULL;
CREATE UNIQUE INDEX work_item_type_project_key_uq ON work_item_type (project_id, key) WHERE project_id IS NOT NULL;

-- Erlaubte Eltern-Typen. Ein Typ, der noch als Eltern-Typ genannt ist, lässt sich nicht löschen. Dass ein globaler Typ nur
-- globale Typen und ein Projekttyp nur globale oder solche seines Projekts nennt, prüft der Dienst.
CREATE TABLE work_item_type_parent (
    type_id        uuid NOT NULL REFERENCES work_item_type (id) ON DELETE CASCADE,
    parent_type_id uuid NOT NULL REFERENCES work_item_type (id) ON DELETE RESTRICT,
    PRIMARY KEY (type_id, parent_type_id)
);

-- title enthält mindestens ein Zeichen, das kein Leerraum ist (auch Tabulator und Zeilenumbruch zählen als Leerraum).
-- description bleibt der Markdown-Quelltext; description_html ist das bereinigte HTML, render_version die Version der Umwandlung.
-- path hat höchstens 50 Ebenen: Bei sehr langen Pfaden wächst das Backend beim Einfügen in work_item_path_gist auf mehrere GB,
-- und der ganze Server startet neu. Der Dienst prüft dieselbe Grenze vorher (JdbcWorkItems.MAX_DEPTH).
ALTER TABLE work_item
    ADD COLUMN description_html text,
    ADD COLUMN render_version   smallint NOT NULL DEFAULT 1,
    ADD CONSTRAINT work_item_title_check CHECK (title ~ '\S' AND char_length(title) <= 255),
    ADD CONSTRAINT work_item_description_check CHECK (char_length(description) <= 100000),
    ADD CONSTRAINT work_item_path_depth_check CHECK (nlevel(path) <= 50),
    ADD CONSTRAINT work_item_priority_check CHECK (priority BETWEEN 1 AND 5);

-- parent_id allein: Der Trigger work_item_security_inheritance (V0006) sucht direkte Kinder nur danach.
CREATE INDEX work_item_parent_idx ON work_item (parent_id);
-- Ob ein Typ genutzt ist, und der Fremdschlüssel beim Löschen eines Typs.
CREATE INDEX work_item_type_idx ON work_item (type_id);

-- Handelnder in Kommentar und Historie: human = Auftraggeber selbst, agent = Token im Auftrag von principal_id, system = ohne
-- beide. token_id bleibt bis S1-7 leer; der Fremdschlüssel kommt mit der Tabelle der Tokens.
-- Ein gelöschter Kommentar behält seine Zeile ohne Text und HTML.
CREATE TABLE work_item_comment (
    id                      uuid PRIMARY KEY,
    work_item_id            uuid NOT NULL REFERENCES work_item (id),
    body                    text CONSTRAINT work_item_comment_body_length_check CHECK (char_length(body) <= 50000),
    body_html               text,
    render_version          smallint NOT NULL DEFAULT 1,
    actor_kind              text NOT NULL,
    principal_id            uuid NULL REFERENCES app_user (id) ON DELETE RESTRICT,
    token_id                uuid NULL,
    created_at              timestamptz NOT NULL DEFAULT now(),
    edited_at               timestamptz NULL,
    deleted_at              timestamptz NULL,
    deleted_by_principal_id uuid NULL REFERENCES app_user (id) ON DELETE RESTRICT,
    revision                bigint NOT NULL DEFAULT 1,
    -- Ziel des Fremdschlüssels aus activity: Ein Eintrag nennt nur Kommentare seines Arbeitspakets.
    CONSTRAINT work_item_comment_item_id_uq UNIQUE (work_item_id, id),
    CONSTRAINT work_item_comment_actor_check CHECK (
        CASE actor_kind
            WHEN 'human' THEN principal_id IS NOT NULL AND token_id IS NULL
            WHEN 'agent' THEN principal_id IS NOT NULL AND token_id IS NOT NULL
            WHEN 'system' THEN principal_id IS NULL AND token_id IS NULL
            ELSE false
        END
    ),
    CONSTRAINT work_item_comment_deleted_check CHECK (
        CASE WHEN deleted_at IS NULL
            THEN body IS NOT NULL AND body_html IS NOT NULL AND deleted_by_principal_id IS NULL
            ELSE body IS NULL AND body_html IS NULL
        END
    )
);

CREATE INDEX work_item_comment_item_idx ON work_item_comment (work_item_id, created_at);

-- Historie: ein Eintrag je geändertem Feld und Arbeitspaket. cause_work_item_id nennt bei einer Folgeänderung den Container
-- (container_level) oder das umgehängte Arbeitspaket (move); eine direkte Änderung hat keinen Auslöser.
-- created_at ist die Uhrzeit des Eintrags, nicht der Beginn der Transaktion: Wer auf eine Sperre gewartet hat, steht danach.
CREATE TABLE activity (
    id                 uuid PRIMARY KEY,
    work_item_id       uuid NOT NULL REFERENCES work_item (id),
    created_at         timestamptz NOT NULL DEFAULT clock_timestamp(),
    actor_kind         text NOT NULL,
    principal_id       uuid NULL REFERENCES app_user (id) ON DELETE RESTRICT,
    token_id           uuid NULL,
    field              text NOT NULL,
    old_value          jsonb NULL,
    new_value          jsonb NULL,
    cause_kind         text NOT NULL
        CONSTRAINT activity_cause_kind_check CHECK (cause_kind IN ('direct', 'container_level', 'move')),
    cause_work_item_id uuid NULL REFERENCES work_item (id),
    comment_id         uuid NULL,
    CONSTRAINT activity_comment_fk FOREIGN KEY (work_item_id, comment_id) REFERENCES work_item_comment (work_item_id, id),
    CONSTRAINT activity_actor_check CHECK (
        CASE actor_kind
            WHEN 'human' THEN principal_id IS NOT NULL AND token_id IS NULL
            WHEN 'agent' THEN principal_id IS NOT NULL AND token_id IS NOT NULL
            WHEN 'system' THEN principal_id IS NULL AND token_id IS NULL
            ELSE false
        END
    ),
    CONSTRAINT activity_cause_check CHECK ((cause_kind = 'direct') = (cause_work_item_id IS NULL))
);

CREATE INDEX activity_item_idx ON activity (work_item_id, created_at);

-- Reines Anfüge-Protokoll: keine Zeile wird geändert oder gelöscht. TRUNCATE löst den Trigger nicht aus (Testbasis).
CREATE FUNCTION activity_append_only() RETURNS trigger
    LANGUAGE plpgsql
AS $$
BEGIN
    RAISE EXCEPTION 'activity_append_only: % on activity is not allowed', TG_OP
        USING ERRCODE = '23514', CONSTRAINT = 'activity_append_only';
END;
$$;

CREATE TRIGGER activity_append_only
    BEFORE UPDATE OR DELETE ON activity
    FOR EACH ROW EXECUTE FUNCTION activity_append_only();

-- Startdaten: acht feste globale Typen (Spec 7.2) mit festen IDs; icon gleich dem Schlüssel.
INSERT INTO work_item_type (id, key, name, icon, capabilities, is_fixed, may_be_root) VALUES
    ('00000000-0000-7000-8000-000000000301', 'epic', 'Epic', 'epic', '{container,estimable}', true, true),
    ('00000000-0000-7000-8000-000000000302', 'story', 'Story', 'story', '{estimable,sprintable}', true, true),
    ('00000000-0000-7000-8000-000000000303', 'task', 'Task', 'task', '{estimable,sprintable}', true, true),
    ('00000000-0000-7000-8000-000000000304', 'bug', 'Bug', 'bug', '{estimable,sprintable}', true, true),
    ('00000000-0000-7000-8000-000000000305', 'subtask', 'Subtask', 'subtask', '{subitem,estimable,sprintable}', true, false),
    ('00000000-0000-7000-8000-000000000306', 'phase', 'Phase', 'phase', '{container,schedulable}', true, true),
    ('00000000-0000-7000-8000-000000000307', 'work_package', 'Arbeitspaket', 'work_package',
     '{container,schedulable,estimable}', true, true),
    ('00000000-0000-7000-8000-000000000308', 'milestone', 'Meilenstein', 'milestone', '{milestone,schedulable}', true, true);

INSERT INTO work_item_type_parent (type_id, parent_type_id)
SELECT t.id, p.id
  FROM (VALUES
      ('epic', ARRAY['phase']),
      ('story', ARRAY['epic', 'phase', 'work_package']),
      ('task', ARRAY['epic', 'story', 'phase', 'work_package']),
      ('bug', ARRAY['epic', 'story', 'phase', 'work_package']),
      ('subtask', ARRAY['story', 'task', 'bug']),
      ('phase', ARRAY['phase']),
      ('work_package', ARRAY['phase', 'work_package']),
      ('milestone', ARRAY['phase', 'work_package'])
  ) AS allowed (type_key, parent_keys)
  JOIN work_item_type t ON t.key = allowed.type_key
  JOIN work_item_type p ON p.key = ANY (allowed.parent_keys);
