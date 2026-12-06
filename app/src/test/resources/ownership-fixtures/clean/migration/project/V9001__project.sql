CREATE TABLE security_level (id uuid PRIMARY KEY, rank smallint);
CREATE VIEW v_project_security_level_v1 AS SELECT id, rank FROM security_level;
