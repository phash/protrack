-- Versionierte Leseviews von project. v_project_security_level_v1 besteht seit V0004 (Trigger aus Aufgabe 8).
CREATE VIEW v_project_project_v1 AS SELECT id, key, name, time_zone FROM project;

-- Eine Zeile je Rolle, Aktion und Mitgliedsgruppe.
CREATE VIEW v_project_role_grant_v1 AS
SELECT pr.project_id, rm.group_id, rp.action, pr.clearance_rank
  FROM project_role pr
  JOIN role_permission rp ON rp.role_id = pr.id
  JOIN role_member rm ON rm.role_id = pr.id;
