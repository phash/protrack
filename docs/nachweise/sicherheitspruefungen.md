# Sicherheitsprüfungen (15.1)

Menschliche Prüfung der sicherheitskritischen Teile vor dem Merge. Prüfer und Datum trägt der Mensch ein, der geprüft hat.

| Teil | Commit | Prüfer | Datum | Ergebnis |
|---|---|---|---|---|
| Ausdrucksprüfer | f905b3f | MR (Auftraggeber) | 2026-12-06 | keine offene Umgehung; Korpus 41 Zeilen (Aufgabe 27, Schritt 16) (Prüfung bestätigt im Chat, eingetragen durch Claude) |
| Vererbung der Sichtbarkeit (Trigger) | cbcd402 | MR (Auftraggeber) | 2026-12-06 | drei Ablehnungsregeln bestätigt (Aufgabe 8, Schritt 12); Folgepunkt für S1-1b: Schutz gegen direkte Änderung von security_level.rank und security_level.project_id (Prüfung bestätigt im Chat, eingetragen durch Claude) |
| Rechteprüfung in SQL | e3970b7 | MR (Auftraggeber) | 2026-12-06 | keine Leseabfrage ohne die Bedingung (Aufgabe 10, Schritt 12) (Prüfung bestätigt im Chat, eingetragen durch Claude) |
| StatusProjector | ab466cc | MR (Auftraggeber) | 2026-12-06 | status_id nur über den StatusProjector mit Revision (Aufgabe 19, Schritt 12) (Prüfung bestätigt im Chat, eingetragen durch Claude) |
| StatusProjector, Nachtrag: Sperre in WorkflowStateStore.read ohne Join | 6d36491 | MR (Auftraggeber) | 2026-12-07 | FOR UPDATE nur auf der Zeile in work_item_workflow, Status über die Id im registrierten Modell; Verlierer erhält RevisionConflictException (Aufgabe 20, Gegenprobe Aufgabe 22) (Prüfung bestätigt im Chat, eingetragen durch Claude) |
| Rechteprüfung in SQL, Nachtrag: Wortlaut A (Aufgabe 45, G3-Nacharbeit) | 5498a2a | MR (Auftraggeber) | 2026-12-12 | Wortlaut A gleichwertig zum alten Wortlaut; sechs Bedingungen vollständig, nur Inner Joins; Signatur, Aliasprüfung und Parameter unverändert, jeder Leseweg nutzt die Bedingung; kein Ticket wird sichtbar, das vorher verborgen war (Äquivalenztest 500 Seeds mit umgehängten Stufen und Zeilen ohne Stufe, vier Angriffstests, Gegenprobe ohne Rangbedingung rot). Offen ohne Befund: kein eigener Angriffstest für eine Nutzerin mit view-Rolle niedriger und edit-Rolle hoher Freigabe (nur im Äquivalenztest zufällig abgedeckt). Auf die Fremdprüfung mit mm-zweit hat der Auftraggeber am 2026-12-12 verzichtet (E-G3-4, Nachtrag); es gilt die Ersatzprüfung durch einen Claude-Agenten (Prüfung im Chat gemeinsam durchgegangen und bestätigt, eingetragen durch Claude) |
| StatusProjector, Nachtrag: project_id beim Anlegen aus v_workitem_item_v1 (Aufgabe 54, ADR 0008) |  |  |  | offen bis zur Prüfstunde |
| StatusProjector, Nachtrag: Ereignis StatusProjected und Kopie von status_key in agile (Aufgabe 55, ADR 0008) |  |  |  | offen bis zur Prüfstunde |
