-- Name und Mensch jedes Tokens, auch der widerrufenen, für die Auswahl „durch Agent X“ der Suche (S1-7, Spec 4.4; Besitzer: project).
-- Diese View nennt alle Tokens aller Konten. Wer sie liest, zeigt nur die, die in einem Eintrag der Historie stehen, den der Aufrufer
-- sieht.
CREATE VIEW v_project_token_v1 AS SELECT id, user_id, name FROM access_token;
