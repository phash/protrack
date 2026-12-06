-- Versionierte Leseviews von identity. Eine veröffentlichte View wird nie geändert; eine andere Spaltenliste ist _v2.
CREATE VIEW v_identity_user_v1 AS SELECT id, login, display_name FROM app_user;

CREATE VIEW v_identity_group_member_v1 AS SELECT group_id, user_id FROM group_member;
