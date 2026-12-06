CREATE TABLE work_item (id uuid PRIMARY KEY, security_level_id uuid REFERENCES security_level (id) ON DELETE RESTRICT);
CREATE VIEW v_workitem_item_v1 AS SELECT id FROM work_item;
CREATE FUNCTION work_item_security_rank(level_id uuid) RETURNS smallint LANGUAGE sql AS $$
    SELECT rank FROM v_project_security_level_v1 WHERE id = level_id
$$;
