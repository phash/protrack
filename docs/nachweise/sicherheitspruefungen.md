# Sicherheitsprüfungen (15.1)

Menschliche Prüfung der sicherheitskritischen Teile vor dem Merge. Prüfer und Datum trägt der Mensch ein, der geprüft hat.

| Teil | Commit | Prüfer | Datum | Ergebnis |
|---|---|---|---|---|
| Ausdrucksprüfer | f905b3f | MR (Auftraggeber) | 2026-12-06 | keine offene Umgehung; Korpus 41 Zeilen (Aufgabe 27, Schritt 16) (Prüfung bestätigt im Chat, eingetragen durch Claude) |
| Vererbung der Sichtbarkeit (Trigger) | cbcd402 | MR (Auftraggeber) | 2026-12-06 | drei Ablehnungsregeln bestätigt (Aufgabe 8, Schritt 12); Folgepunkt für S1-1b: Schutz gegen direkte Änderung von security_level.rank und security_level.project_id (Prüfung bestätigt im Chat, eingetragen durch Claude) |
| Rechteprüfung in SQL | e3970b7 | MR (Auftraggeber) | 2026-12-06 | keine Leseabfrage ohne die Bedingung (Aufgabe 10, Schritt 12) (Prüfung bestätigt im Chat, eingetragen durch Claude) |
| StatusProjector | ab466cc | MR (Auftraggeber) | 2026-12-06 | status_id nur über den StatusProjector mit Revision (Aufgabe 19, Schritt 12) (Prüfung bestätigt im Chat, eingetragen durch Claude) |
| StatusProjector, Nachtrag: Sperre in WorkflowStateStore.read ohne Join | 6d36491 | MR (Auftraggeber) | 2026-12-07 | FOR UPDATE nur auf der Zeile in work_item_workflow, Status über die Id im registrierten Modell; Verlierer erhält RevisionConflictException (Aufgabe 20, Gegenprobe Aufgabe 22) (Prüfung bestätigt im Chat, eingetragen durch Claude) |
