-- Volltext und Leseviews für Abfragen (S1-5, Spec 5.2 bis 5.4, 6.1, 6.2; Besitzer: workitem).
-- Läuft auf einer Datenbank mit Tickets, Kommentaren und Historie: Der Volltext vorhandener Zeilen entsteht hier.

-- Deutscher Wortstamm ohne Füllwortliste: „Fehlern“ wird wie „Fehler“ gefunden, „die“ bleibt ein suchbares Wort. Wer sucht, muss
-- dieselbe Konfiguration nennen. Die Stammregeln können sich mit der Hauptversion von PostgreSQL ändern; dann sind
-- work_item_search und work_item_comment_search neu zu füllen.
CREATE TEXT SEARCH DICTIONARY protrack_german_stem (TEMPLATE = snowball, LANGUAGE = german);
CREATE TEXT SEARCH CONFIGURATION protrack_german (COPY = pg_catalog.german);
ALTER TEXT SEARCH CONFIGURATION protrack_german ALTER MAPPING REPLACE german_stem WITH protrack_german_stem;

-- Wörter eines Texts. Vorher ändert sich, was der Zerleger von PostgreSQL falsch oder zu langsam läse:
--   * < wird Leerraum. Der Zerleger verwirft sonst HTML-Tags und nach einem offenen <script> oder <style> den ganzen Rest.
--   * Lange Ketten ohne Leerraum (a_a_a…, b1@b1@…) kosten quadratisch viel Zeit, bei 100 000 Zeichen bis zu Minuten. Eine Kette ab
--     200 Zeichen, länger als jeder Suchtext, endet deshalb am letzten Satzzeichen vor dieser Grenze; ohne ein solches wird sie nach
--     250 Zeichen geteilt.
--   * Satz- und Auszeichnungszeichen am Ende eines Worts stehen für sich, ebenso die Teile von [Text](Adresse). Sonst gehörten Punkt,
--     Klammer oder ** zur Adresse. query.internal.SearchText wendet dieselbe Regel auf den Suchtext an.
CREATE FUNCTION work_item_search_words(body text) RETURNS tsvector
    LANGUAGE sql STABLE
AS $$
    SELECT to_tsvector('protrack_german', regexp_replace(
               CASE WHEN t ~ '\S{200}'
                    THEN regexp_replace(regexp_replace(t, '(\S{150,199}[[:punct:]])(\S{50})', '\1 \2', 'g'), '(\S{250})', '\1 ', 'g')
                    ELSE t END,
               '([].,;:!?)*_''"]{1,5})(\s|$)', ' \1\2', 'g'))
      FROM replace(replace(coalesce(body, ''), '<', ' '), '](', '] (') AS t;
$$;

-- Volltext aus Titel (Gewicht A) und Text (body_weight). Er darf das Speichern nie verhindern: Ist er für einen tsvector zu groß
-- (1 MB), zählen nur der Titel und die ersten 20 000 Zeichen des Texts.
CREATE FUNCTION work_item_search_document(title text, body text, body_weight "char") RETURNS tsvector
    LANGUAGE plpgsql STABLE
AS $$
DECLARE
    title_words tsvector := setweight(work_item_search_words(title), 'A');
BEGIN
    RETURN title_words || setweight(work_item_search_words(body), body_weight);
EXCEPTION WHEN program_limit_exceeded THEN
    RETURN title_words || setweight(work_item_search_words(left(body, 20000)), body_weight);
END;
$$;

-- Eigene Tabellen statt Spalten an work_item und work_item_comment: Der Volltext vergrößert so keine Zeile der gemessenen Wege.
-- Nur die Trigger unten schreiben sie. project_id grenzt eine Suche auf ihre Projekte ein, ohne zu jedem Treffer fremder Projekte
-- das Ticket zu lesen. Es veraltet nicht: Der Fremdschlüssel von work_item_workflow hält ein Ticket in seinem Projekt. Ein eigener
-- Fremdschlüssel (project_id, work_item_id) fehlt mit Absicht: Seine Prüfung kann bei Massenimporten je Zeile das ganze Projekt lesen.
-- Wer Tickets später zwischen Projekten verschieben will, muss project_id in beiden Tabellen selbst nachführen: Die Trigger setzen es
-- nur beim Anlegen.
CREATE TABLE work_item_search (
    work_item_id uuid PRIMARY KEY REFERENCES work_item (id) ON DELETE CASCADE,
    project_id   uuid NOT NULL,
    document     tsvector NOT NULL
);

-- Ein gelöschter Kommentar hat keine Zeile. work_item_id ist über den Fremdschlüssel an den Kommentar gebunden.
CREATE TABLE work_item_comment_search (
    comment_id   uuid PRIMARY KEY,
    work_item_id uuid NOT NULL,
    project_id   uuid NOT NULL,
    document     tsvector NOT NULL,
    FOREIGN KEY (work_item_id, comment_id) REFERENCES work_item_comment (work_item_id, id) ON DELETE CASCADE
);

CREATE FUNCTION work_item_search_write() RETURNS trigger
    LANGUAGE plpgsql
AS $$
BEGIN
    INSERT INTO work_item_search (work_item_id, project_id, document)
    VALUES (NEW.id, NEW.project_id, work_item_search_document(NEW.title, NEW.description, 'B'))
    ON CONFLICT (work_item_id) DO UPDATE SET document = excluded.document;
    RETURN NULL;
END;
$$;

CREATE FUNCTION work_item_comment_search_write() RETURNS trigger
    LANGUAGE plpgsql
AS $$
BEGIN
    IF NEW.body IS NULL THEN
        DELETE FROM work_item_comment_search WHERE comment_id = NEW.id;
    ELSE
        INSERT INTO work_item_comment_search (comment_id, work_item_id, project_id, document)
        SELECT NEW.id, i.id, i.project_id, work_item_search_document(NULL, NEW.body, 'C') FROM work_item i WHERE i.id = NEW.work_item_id
        ON CONFLICT (comment_id) DO UPDATE SET document = excluded.document;
    END IF;
    RETURN NULL;
END;
$$;

-- Der Dienst nennt Titel und Beschreibung in jedem UPDATE; WHEN lässt nur echte Änderungen durch.
CREATE TRIGGER work_item_search_insert
    AFTER INSERT ON work_item
    FOR EACH ROW EXECUTE FUNCTION work_item_search_write();
CREATE TRIGGER work_item_search_update
    AFTER UPDATE OF title, description ON work_item
    FOR EACH ROW WHEN (OLD.title IS DISTINCT FROM NEW.title OR OLD.description IS DISTINCT FROM NEW.description)
    EXECUTE FUNCTION work_item_search_write();
CREATE TRIGGER work_item_comment_search_insert
    AFTER INSERT ON work_item_comment
    FOR EACH ROW EXECUTE FUNCTION work_item_comment_search_write();
CREATE TRIGGER work_item_comment_search_update
    AFTER UPDATE OF body ON work_item_comment
    FOR EACH ROW WHEN (OLD.body IS DISTINCT FROM NEW.body)
    EXECUTE FUNCTION work_item_comment_search_write();

INSERT INTO work_item_search (work_item_id, project_id, document)
SELECT id, project_id, work_item_search_document(title, description, 'B') FROM work_item;
INSERT INTO work_item_comment_search (comment_id, work_item_id, project_id, document)
SELECT c.id, i.id, i.project_id, work_item_search_document(NULL, c.body, 'C')
  FROM work_item_comment c JOIN work_item i ON i.id = c.work_item_id WHERE c.body IS NOT NULL;

-- Erst nach dem Füllen, das ist schneller.
CREATE INDEX work_item_search_document_gin ON work_item_search USING gin (document);
CREATE INDEX work_item_comment_search_document_gin ON work_item_comment_search USING gin (document);

-- Für Suchen in kleinen Projekten: Sie lesen den Volltext ihrer Tickets statt aller Treffer.
CREATE INDEX work_item_search_project_idx ON work_item_search (project_id);
CREATE INDEX work_item_comment_search_project_idx ON work_item_comment_search (project_id);

-- Neue Statistik schon nach 500 geänderten Zeilen statt nach 10 % der Tabelle: Sonst kennt PostgreSQL ein neues oder importiertes
-- Projekt lange nicht und plant Suchen darin mit einer Zeile. work_item_workflow folgt in V0028.
ALTER TABLE work_item SET (autovacuum_analyze_scale_factor = 0, autovacuum_analyze_threshold = 500);
ALTER TABLE work_item_search SET (autovacuum_analyze_scale_factor = 0, autovacuum_analyze_threshold = 500);
ALTER TABLE work_item_comment_search SET (autovacuum_analyze_scale_factor = 0, autovacuum_analyze_threshold = 500);

-- „Durch Agenten geändert“, ohne die ganze Historie zu lesen. Ein Filter nach Konto (principal_id) hat keinen Index.
CREATE INDEX activity_agent_idx ON activity (work_item_id) WHERE actor_kind = 'agent';

-- Versionierte Leseviews für query. Die Views mit Volltext und Historie sagen, welche Tickets es gibt: Wer sie liest, prüft die
-- Rechte am Ticket selbst.
CREATE VIEW v_workitem_search_v1 AS SELECT work_item_id, project_id, document FROM work_item_search;

CREATE VIEW v_workitem_comment_search_v1 AS
SELECT work_item_id, project_id, document FROM work_item_comment_search;

CREATE VIEW v_workitem_activity_v1 AS
SELECT work_item_id, created_at, actor_kind, principal_id, token_id FROM activity;

-- Ersetzt v_workitem_type_v1 nicht: key und capabilities stehen nur dort.
CREATE VIEW v_workitem_type_v2 AS SELECT id, project_id, name FROM work_item_type;

CREATE VIEW v_workitem_field_v1 AS SELECT id, project_id, name, data_type FROM field_definition;

-- project_id NULL = die Bindung gilt in allen Projekten, sonst nur in diesem.
CREATE VIEW v_workitem_field_binding_v1 AS SELECT type_id, field_id, project_id FROM field_binding;
