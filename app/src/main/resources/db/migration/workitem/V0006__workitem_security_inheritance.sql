-- Vererbung der Sichtbarkeit (Konzept 4.1, 9): Ein Kind ist nie restriktiver als sein Elternteil.
-- Rang 0 ist die offenste Stufe; höherer Rang ist restriktiver. Ränge liest der Trigger nur über die Leseview
-- v_project_security_level_v1 (benannte Ausnahme workitem -> v_project_security_level_v1 in TableOwnershipTest).
-- Fehlende Stufe oder fehlendes Elternteil meldet der jeweilige Fremdschlüssel, nicht dieser Trigger.
CREATE FUNCTION work_item_security_inheritance() RETURNS trigger
    LANGUAGE plpgsql
AS $$
DECLARE
    level_project uuid;
    own_rank      smallint;
    parent_level  uuid;
    parent_rank   smallint;
    max_child     smallint;
BEGIN
    SELECT l.project_id, l.rank INTO level_project, own_rank
      FROM v_project_security_level_v1 l
     WHERE l.id = NEW.security_level_id;
    IF NOT FOUND THEN
        RETURN NEW;
    END IF;

    -- 1. Die Stufe gehört zum Projekt der Zeile.
    IF level_project IS DISTINCT FROM NEW.project_id THEN
        RAISE EXCEPTION 'work_item_security_inheritance: security level % and work item % differ in project_id',
            NEW.security_level_id, NEW.id
            USING ERRCODE = '23514', CONSTRAINT = 'work_item_security_inheritance';
    END IF;

    -- 2. Nicht restriktiver als das Elternteil. FOR SHARE: Ein gleichzeitiges Ändern der Elternstufe wartet.
    IF NEW.parent_id IS NOT NULL THEN
        SELECT w.security_level_id INTO parent_level
          FROM work_item w
         WHERE w.id = NEW.parent_id AND w.project_id = NEW.project_id
           FOR SHARE;
        IF FOUND THEN
            SELECT l.rank INTO parent_rank FROM v_project_security_level_v1 l WHERE l.id = parent_level;
            IF own_rank > parent_rank THEN
                RAISE EXCEPTION 'work_item_security_inheritance: work item % (rank %) is more restrictive than its parent % (rank %)',
                    NEW.id, own_rank, NEW.parent_id, parent_rank
                    USING ERRCODE = '23514', CONSTRAINT = 'work_item_security_inheritance';
            END IF;
        END IF;
    END IF;

    -- 3. Nicht offener als ein direktes Kind.
    IF TG_OP = 'UPDATE' THEN
        SELECT max(l.rank) INTO max_child
          FROM work_item c
          JOIN v_project_security_level_v1 l ON l.id = c.security_level_id
         WHERE c.parent_id = NEW.id;
        IF max_child IS NOT NULL AND own_rank < max_child THEN
            RAISE EXCEPTION 'work_item_security_inheritance: work item % (rank %) is more open than a direct child (rank %)',
                NEW.id, own_rank, max_child
                USING ERRCODE = '23514', CONSTRAINT = 'work_item_security_inheritance';
        END IF;
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER work_item_security_inheritance
    BEFORE INSERT OR UPDATE OF security_level_id, parent_id, project_id ON work_item
    FOR EACH ROW EXECUTE FUNCTION work_item_security_inheritance();
