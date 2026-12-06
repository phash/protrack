-- Leseview der Sichtbarkeitsstufen; entsteht vor Aufgabe 9, weil der Trigger work_item_security_inheritance sie liest.
CREATE VIEW v_project_security_level_v1 AS SELECT id, project_id, key, rank FROM security_level;
