# Tor 2 der Lesewege (Aufgabe 47, Schritt 5), 2026-12-11

Stand: Zweig `spur/j3` (`d2b7e66`): Aufgabe 45 (Wortlaut A von `AccessPredicate.workItem`), Aufgabe 46 (Index `work_item_workflow (definition_version_id, work_item_id)`, `openTickets` ab Nil-UUID) und Plan-Form-Tests aus Aufgabe 47. `explain-all.sql` auf `arch-1m`, Profil S, beide Volumes, ohne Last, `testbox` exklusiv (`tb-status` je Datei). V0017 war auf den Volumes noch nicht angewandt; `skripte/tor2.sh` legt den Index vor dem Lauf an und entfernt ihn danach wieder (`*-index.txt`), die Volumes bleiben unverändert. Die Volumes tragen die Spuren der Diagnose aus Aufgabe 44 (1 766 neue Tickets, migrierte Gruppen, im Volume runtime-b rund 35 000 tote Zeilen in `work_item_workflow`, kein Vacuum).

## Ergebnis gegen die Ziele (generischer Plan, ms)

| Operation | Ziel | baseline heiß / kalt | runtime-b heiß / kalt | vorher (Aufgabe 44, heiß, generisch) | erreicht |
|---|---|---|---|---|---|
| `board.load` | ≤ 50 | 78,3 / 80,7 | 95,2 / 86,2 | 369 | nein |
| `workitem.count` | ≤ 40 | 41,9 / 4,7 | 100,4 / 5,4 | 239 | nein (heiß) |
| `gantt.load` (Plan + Abhängigkeiten) | ≤ 100 | 20,0 / 64,1 | 22,5 / 75,4 | 151 | ja |
| `workitem.get` | ≤ 10 | 0,1 / 0,2 | 0,1 / 0,1 | 0,1 | ja |
| `workitem.list` (erste Seite / Keyset) | ≤ 30 | 0,9 / 1,3; Keyset 31,1 / 1,0 | 0,9 / 1,4; Keyset 0,4 / 1,1 | 1,9 | ja, bis auf einen Einzelwert (Keyset heiß baseline 31,1) |
| `openTickets` (erster / späterer Stapel) | ≤ 20 | 0,7 / 0,3 | 0,4 / 0,2 | 214 / 142 | ja |

- In keinem Plan steht mehr ein JIT-Abschnitt (beide Dateien, alle Abfragen, beide Modi).
- Kein `temp read`/`temp written` mehr.
- `board.load` läuft jetzt wie vorgesehen als Nested Loop über die Primärschlüssel der Teiltabellen (je rund 20 800 Proben in `work_item_agile_pkey` und `work_item_workflow_pkey`) mit Top-N-Sort; der Rechte-Teilbaum ist ein Hash Semi Join über 1 000 Stufen, einmal je Abfrage. Die Zeit liegt in den 2 × 20 800 Indexproben (rund 20 und 42 ms) und im Sort. Das ist der Fall der Vorlage E-1 („Zugriffspfad in Ausgabereihenfolge fehlt").
- `workitem.count` heiß: 20 300 Indexproben in `work_item_workflow` mit rund 84 000 Buffer-Hits. Der Unterschied zwischen den Volumes (42 gegen 100 ms) passt zu den toten Zeilen im Volume runtime-b; ein Vacuum ist nicht gelaufen, das ist nicht weiter untersucht.
- Der Einzelwert 31,1 ms bei `list.keyset` liegt in einem Knoten mit 52 Zeilen (30,8 ms in einem Nested Loop); die anderen drei Messungen liegen bei 0,4–1,1 ms. Wahrscheinlich ein einzelner Ausreißer, nicht wiederholt.
- Custom-Pläne (die ersten fünf Ausführungen je Verbindung) sind bei `board.load` mit 336–554 ms weiterhin deutlich langsamer als der generische Plan; das betrifft die Vorlage zum Aufwärmen der Verbindungen (Befund 44, Tor 1).

## Bewertung

Tor 2 ist für `board.load` und `workitem.count` (heiß) nicht erreicht. Die im Plan vorgesehenen Nachbesserungen sind ausgeschöpft: Für `board.load` schließt der Plan einen weiteren Index auf `work_item_agile` aus; für `count` ist der Index `work_item_workflow (work_item_id) INCLUDE (status_id)` nur vorgesehen, wenn der Plan-Form-Test ihn verlangt, und das tut er nicht. Nach dem Plan folgt Stopp und Vorlage E-1 an den Auftraggeber (Entscheidung E-G3-3). Die Ziele von Tor 2 sind Schwellen dieses Plans, keine Budgets: Das Budget von `board.load` ist p95 300 ms, von `count` 200 ms.
