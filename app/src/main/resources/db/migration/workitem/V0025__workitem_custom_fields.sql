-- Freie Felder: Definition, Auswahlwerte, Bindung an Typen (S1-2b, Spec 5/6; Besitzer: workitem).
-- Läuft auf einer Datenbank mit Typen, Arbeitspaketen und Historie; vorhandene Zeilen bleiben unverändert.
--
-- Die Datenbank erzwingt, was sich an einer Zeile, einem Index oder einem Fremdschlüssel prüfen lässt; das steht an den
-- Tabellen. Der Dienst prüft unter den Sperren aus Spec 7.1:
--   * Ein Projektfeld nutzt keinen globalen Schlüssel und umgekehrt.
--   * key, project_id und (außerhalb der Migration nach Spec 7.5) data_type eines Felds bleiben unverändert.
--   * Der Inhalt von validation und default_value passt zu data_type; Auswahlwerte gibt es nur bei select und multi_select.
--   * field_binding.project_id passt zu Feld und Typ (siehe dort).
--   * Mengen: 50 Felder je Typ und Projekt, 200 Auswahlwerte je Feld.
--   * Die Werte in work_item.custom: Feld-ID, Form, Bindung, Auswahl. custom hat keine Fremdschlüssel. Ob ein Feld oder eine
--     Auswahl dort benutzt ist, stellt deshalb der Dienst fest, bevor er löscht.

-- project_id NULL = globales Feld, sonst Feld dieses Projekts. validation enthält die Grenzen zum Datentyp, {} = keine.
-- Die Länge des Namens zählt hier Zeichen ohne trim; gekürzt speichert der Dienst.
CREATE TABLE field_definition (
    id         uuid PRIMARY KEY,
    key        text NOT NULL CONSTRAINT field_definition_key_check CHECK (key ~ '^[a-z][a-z0-9-]{1,31}$'),
    name       text NOT NULL CONSTRAINT field_definition_name_check CHECK (name ~ '\S' AND char_length(name) <= 100),
    data_type  text NOT NULL CONSTRAINT field_definition_data_type_check
        CHECK (data_type IN ('text', 'number', 'date', 'boolean', 'select', 'multi_select', 'user')),
    project_id uuid NULL REFERENCES project (id) ON DELETE RESTRICT,
    validation jsonb NOT NULL DEFAULT '{}'
        CONSTRAINT field_definition_validation_check CHECK (jsonb_typeof(validation) = 'object'),
    revision   bigint NOT NULL DEFAULT 1
);

-- Schlüssel eindeutig unter den globalen Feldern und je Projekt.
CREATE UNIQUE INDEX field_definition_global_key_uq ON field_definition (key) WHERE project_id IS NULL;
CREATE UNIQUE INDEX field_definition_project_key_uq ON field_definition (project_id, key) WHERE project_id IS NOT NULL;

-- Auswahlwerte gehören zum Feld und verschwinden mit ihm. Position und Name sind je Feld eindeutig, archivierte Werte
-- eingeschlossen: Die Umwandlung von Text in eine Auswahl sucht nach dem Namen und braucht genau einen Treffer.
-- Beide Regeln prüft die Datenbank erst am Ende der Transaktion, damit der Dienst die Liste in einem Zug umordnen und
-- umbenennen kann. Ein Verstoß fällt also erst beim Commit auf; doppelte Namen weist der Dienst vorher ab. ON CONFLICT
-- ist mit diesen Regeln nicht möglich.
CREATE TABLE field_option (
    id       uuid PRIMARY KEY,
    field_id uuid NOT NULL REFERENCES field_definition (id) ON DELETE CASCADE,
    name     text NOT NULL CONSTRAINT field_option_name_check CHECK (name ~ '\S' AND char_length(name) <= 100),
    position integer NOT NULL CONSTRAINT field_option_position_check CHECK (position >= 0),
    archived boolean NOT NULL DEFAULT false,
    CONSTRAINT field_option_position_uq UNIQUE (field_id, position) DEFERRABLE INITIALLY DEFERRED,
    CONSTRAINT field_option_name_uq UNIQUE (field_id, name) DEFERRABLE INITIALLY DEFERRED
);

-- Bindung eines Felds an einen Typ, höchstens eine je Paar. Ein gebundenes Feld und ein gebundener Typ lassen sich nicht
-- löschen; wer sie löscht, löst zuerst die Bindungen.
-- project_id NULL = gilt in allen Projekten, sonst nur in diesem. Der Wert folgt aus Feld und Typ: das Projekt des Felds,
-- sonst das des Typs, sonst NULL; gehören beide zu einem Projekt, muss es dasselbe sein. Das prüft der Dienst: Ein
-- Fremdschlüssel über (field_id, project_id) ließe NULL bei einem Projektfeld zu und wiese ein globales Feld am Projekttyp ab.
-- position ordnet die Anzeige und darf doppelt vorkommen, denn global und im Projekt gebundene Felder zählen getrennt.
CREATE TABLE field_binding (
    type_id       uuid NOT NULL REFERENCES work_item_type (id) ON DELETE RESTRICT,
    field_id      uuid NOT NULL REFERENCES field_definition (id) ON DELETE RESTRICT,
    project_id    uuid NULL REFERENCES project (id) ON DELETE RESTRICT,
    required      boolean NOT NULL DEFAULT false,
    default_value jsonb NULL
        CONSTRAINT field_binding_default_value_check CHECK (jsonb_typeof(default_value) <> 'null'),
    position      integer NOT NULL CONSTRAINT field_binding_position_check CHECK (position >= 0),
    PRIMARY KEY (type_id, field_id)
);

-- Ob ein Feld gebunden ist, und der Fremdschlüssel beim Löschen eines Felds.
CREATE INDEX field_binding_field_idx ON field_binding (field_id);

-- Neuer Auslöser field_migration: Wechsel des Datentyps (Spec 7.5). Er nennt wie eine direkte Änderung kein Arbeitspaket.
-- Vorhandene Einträge erfüllen beide Regeln; ALTER TABLE prüft sie und löst den Trigger activity_append_only nicht aus.
ALTER TABLE activity
    DROP CONSTRAINT activity_cause_kind_check,
    DROP CONSTRAINT activity_cause_check,
    ADD CONSTRAINT activity_cause_kind_check
        CHECK (cause_kind IN ('direct', 'container_level', 'move', 'field_migration')),
    ADD CONSTRAINT activity_cause_check
        CHECK ((cause_kind IN ('direct', 'field_migration')) = (cause_work_item_id IS NULL));
