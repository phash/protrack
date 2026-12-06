-- Versionierte Leseview von agile; rank behält die bytweise Ordnung (COLLATE "C" der Tabelle).
CREATE VIEW v_agile_item_v1 AS SELECT work_item_id, rank, sprint_id, release_id, revision FROM work_item_agile;
