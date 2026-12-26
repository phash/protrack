-- Historie und Kommentare verweisen auf den Token, der gehandelt hat (S1-7, Spec 4.9; Besitzer: workitem).
-- Läuft auf einer gefüllten Datenbank und ändert keine Zeile: Bis hierher hat der Server nur Einträge von Menschen und vom System
-- geschrieben, und die CHECKs auf actor_kind lassen token_id dort nur leer. Ein Eintrag mit unbekanntem Token bräche die Migration ab.
-- Beide Tabellen werden dabei einmal gelesen und sind bis zum Ende für Schreiber gesperrt, für Leser nicht.
-- Kein Index auf token_id: Er diente nur dem Löschen von Tokens, und das gibt es nicht.
-- Kommentare vor der Historie, wie der Server sie schreibt: Läuft beim Umstieg noch ein alter und hat einen Kommentar geschrieben, aber
-- nicht dessen Eintrag in der Historie, wartet die Migration auf ihn. Andersherum warteten beide aufeinander.
ALTER TABLE work_item_comment
    ADD CONSTRAINT work_item_comment_token_fk FOREIGN KEY (token_id) REFERENCES access_token (id) ON DELETE RESTRICT;

ALTER TABLE activity
    ADD CONSTRAINT activity_token_fk FOREIGN KEY (token_id) REFERENCES access_token (id) ON DELETE RESTRICT;
