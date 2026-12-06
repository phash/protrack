# Migrationsauftrag: Fehlerfälle und Zeilen je offenem Ticket

Abschnitt (c) beginnt mit Aufgabe 21, die Abschnitte (a) und (b) schreibt Aufgabe 23.

## (a) Fehlerfälle des Migrationsauftrags für einfache Workflows

Belegt durch `app/src/test/kotlin/org/protrack/workflow/MigrationErrorCasesTest.kt` (Basisklasse `MigrationErrorCases`, Unterklassen `MigrationErrorCasesVariantATest` und `MigrationErrorCasesVariantBTest`). Alle Fälle nutzen Modelle ohne Timer und rufen `job.run(model.definitionVersionId, target, mapping)`. Lauf am 2026-12-06 auf testbox: grün, A 5 Fälle, B 4 Fälle.

| Nr. | Testmethode | Auslöser im Test | Erwartung | Variante | Begründung, warum eigener Fall |
|---|---|---|---|---|---|
| F1 | `F1 status is missing in the target and not mapped` | Ticket in `review`, Ziel `v2`, keine Zuordnung | `BLOCKED_STATUS_MISSING`, Ticket in `blocked`, Zeile unverändert | A, B | Auslöser ist das Zielmodell |
| F2 | `F2 mapping points to a status the target lacks` | wie F1 mit Zuordnung `review → review` | wie F1 | A, B | Auslöser ist eine fehlerhafte Zuordnung des Aufrufers, nicht das Modell; der Betreiber behebt ihn anders als F1 |
| F3 | `F3 ticket is changed during the run` | `FailingProjector`, der für das zweite von fünf Tickets `RevisionConflictException` wirft | `FAILED`, Ticket in `failed`, alte Version; die übrigen vier sind `MIGRATED`; danach `assertAfterFailure(ticket)` | A, B | Auslöser liegt außerhalb des Auftrags (gleichzeitige Änderung) und trifft ein einzelnes Ticket |
| F4 | `F4 target belongs to another definition` | drei Tickets; `target = WorkflowTestModels.simple()` mit neuer `definitionId`, registriert | `byOutcome == mapOf(FAILED to 3)`, keine Zeile geändert | A, B | Auslöser ist eine falsche Zielangabe und trifft alle Tickets |
| F5 | `F5 row points to an instance the engine does not have` | `runtimeService.deleteProcessInstance(pid, "test")` am Ticket vorbei | `FAILED`, Ticket in `failed`, Zeile unverändert | nur A | Nur A liest beim Umstellen einen zweiten Speicherort. In B gibt es bei Modellen ohne Timer keine Instanz. Der Test löst den Fall durch einen Eingriff an der Laufzeit vorbei aus; ob er zählt, entscheidet der Auftraggeber (E2). |
| | | | | **Summe** | **A = 5, B = 4** |

Die Entscheidung hängt allein an F5; ob F5 zählt, entscheidet der Auftraggeber (E2).

Beobachtete Ursache je `FAILED` im Lauf (Log von `BatchWorkflowMigrationJob`): F3 `RevisionConflictException` aus dem Double; F4 `IllegalArgumentException` („Target definition … differs from definition …") aus Festlegung 2; F5 `FlowableException` („Cannot find the process to migrate") aus `ProcessInstanceMigrationBuilder.migrate`. Die Zusatz-Zusicherung zu F3 in A (Instanz steht nach dem Fehlschlag auf der alten Prozessdefinition) ist grün: Die Engine-Migration rollt mit der Transaktion des Tickets zurück.

Hinweis zu E2: Der Auftraggeber hat E2 mit (b) beantwortet (`docs/vorlagen/g1-bedingung-3.md`). Nach (b) zählen die Ergebnisse, die der Betreiber unterscheidet. In diesen Fällen sind das in beiden Varianten dieselben zwei Ergebnisarten: `BLOCKED_STATUS_MISSING` (F1, F2) und `FAILED` am einzelnen Ticket (F3, F4, in A auch F5). Die Übertragung nach `perf/migration-error-cases.json` macht Aufgabe 16.

## (b) Zählregel

**Zählregel zu Bedingung (3) aus 5.5.** Ein Fehlerfall ist ein unterscheidbarer Auslöser, der den Migrationsauftrag für ein Ticket scheitern oder blockieren lässt, belegt durch eine Testmethode in `MigrationErrorCasesTest` (Aufgabe 23); Ausgangs- und Zielversion haben weder Timer noch asynchrone Aktion. Zwei Methoden mit demselben Auslöser sind ein Fall. Eine zusätzliche Zusicherung zu einem gemeinsamen Auslöser ist kein eigener Fall. Ein Fall zählt für jede Variante, in der seine Methode läuft. Die Zuordnung steht maschinenlesbar in `perf/migration-error-cases.json` (Aufgabe 16). Nach dieser Zählung steht es A = 5, B = 4; der einzige Fall nur in A ist „Zeile verweist auf eine Instanz, die in der Engine fehlt".

Jeder weitere Fehler, der beim Bau von A oder B auftritt, erhält zuerst eine Testmethode in `MigrationErrorCases` und dann eine Zeile hier. Die Fälle werden nicht so gewählt, dass die Summen gleich werden.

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
