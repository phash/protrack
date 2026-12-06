# Migrationsauftrag: Fehlerfälle und Zeilen je offenem Ticket

Die Abschnitte (a) und (b) mit der Liste der Fehlerfälle schreibt Aufgabe 23. Abschnitt (c) beginnt mit Aufgabe 21.

## (c) Zeilen je offenem Ticket

Gemessen in `EngineWorkflowRuntimeTest` (Aufgabe 21, Variante A, Flowable 8.0.0, History-Level `none`), Ticket nach `start` und einer Transition (`open` → `in_progress`) im Modell `WorkflowTestModels.simple()`:

| Tabelle | Zeilen je Instanz | Erwartet laut Plan |
|---|---|---|
| `act_ru_execution` | 2 (Wurzel und ein Kind-Token) | 2 |
| `act_ru_task` | 1 | 1 |
| `act_ru_variable` | 0 | 0 |
| `act_ru_identitylink` | 0 | 0 |
| `act_ru_actinst` | 7 | 0 |
| `act_hi_procinst`, `act_hi_taskinst` | 0 | 0 |

Befund zur Engine: Flowable führt `act_ru_actinst` auch bei History-Level `none`. Je durchlaufenem Element entsteht eine Zeile. Nach `start` sind es 3 (`start`, `start_flow`, `status_open`), nach der Transition 7 (dazu `to_gw_open`, `gw_open`, `tr_start_work`, `status_in_progress`). Jede weitere Transition eines offenen Tickets fügt in diesem Modell 4 Zeilen hinzu (Fluss zum Gateway, Gateway, Fluss der Transition, Ziel). Die Zeilen bleiben, solange die Instanz läuft. Bei einem End-Status sind Instanz und Executions weg (Test `an end status ends the instance and clears the instance id`). Die Zahl geht in Bedingung (2) der Regel aus 5.5 ein. Sie ist nicht fest je Ticket, sondern wächst mit der Zahl der Transitionen. Die Schätzung `engine.tables.rows` in Aufgabe 15 (drei Zeilen je offenem Ticket) rechnet damit nicht.
