# Migrationsauftrag: Fehlerfälle und Zeilen je offenem Ticket

Abschnitt (c) beginnt mit Aufgabe 21, die Abschnitte (a) und (b) schreibt Aufgabe 23.

## (a) Fehlerfälle des Migrationsauftrags für einfache Workflows

Belegt durch `app/src/test/kotlin/org/protrack/workflow/MigrationErrorCasesTest.kt` (Basisklasse `MigrationErrorCases`, Unterklassen `MigrationErrorCasesVariantATest` und `MigrationErrorCasesVariantBTest`). Alle Fälle nutzen Modelle ohne Timer und rufen `job.run(model.definitionVersionId, target, mapping)`. Lauf am 2026-12-06 auf testbox: grün, A 5 Fälle, B 4 Fälle. Nachtrag 2026-12-07: F6 ergänzt (Entscheidung des Auftraggebers im Chat, siehe unten), Lauf auf testbox grün, A 6 Fälle, B 5 Fälle.

| Nr. | Testmethode | Auslöser im Test | Erwartung | Variante | Begründung, warum eigener Fall |
|---|---|---|---|---|---|
| F1 | `F1 status is missing in the target and not mapped` | Ticket in `review`, Ziel `v2`, keine Zuordnung | `BLOCKED_STATUS_MISSING`, Ticket in `blocked`, Zeile unverändert | A, B | Auslöser ist das Zielmodell |
| F2 | `F2 mapping points to a status the target lacks` | wie F1 mit Zuordnung `review → review` | wie F1 | A, B | Auslöser ist eine fehlerhafte Zuordnung des Aufrufers, nicht das Modell; der Betreiber behebt ihn anders als F1 |
| F3 | `F3 ticket is changed during the run` | `FailingProjector`, der für das zweite von fünf Tickets `RevisionConflictException` wirft | `FAILED`, Ticket in `failed`, alte Version; die übrigen vier sind `MIGRATED`; danach `assertAfterFailure(ticket)` | A, B | Auslöser liegt außerhalb des Auftrags (gleichzeitige Änderung) und trifft ein einzelnes Ticket |
| F4 | `F4 target belongs to another definition` | drei Tickets; `target = WorkflowTestModels.simple()` mit neuer `definitionId`, registriert | `byOutcome == mapOf(FAILED to 3)`, keine Zeile geändert | A, B | Auslöser ist eine falsche Zielangabe und trifft alle Tickets |
| F5 | `F5 row points to an instance the engine does not have` | `runtimeService.deleteProcessInstance(pid, "test")` am Ticket vorbei | `FAILED`, Ticket in `failed`, Zeile unverändert | nur A | Nur A liest beim Umstellen einen zweiten Speicherort. In B gibt es bei Modellen ohne Timer keine Instanz. Der Test löst den Fall durch einen Eingriff an der Laufzeit vorbei aus; ob er zählt, entscheidet der Auftraggeber (E2). |
| F6 | `F6 mapping points to an end status of the target` | Ticket in `open`, Ziel `v2`, Zuordnung `open → done` (End-Status) | `BLOCKED_END_STATUS`, Ticket in `blocked`, Zeile unverändert | A, B | Auslöser ist eine Zuordnung auf einen End-Status; sie ist zulässig, aber ein Ticket schließt man über eine Transition, nicht über eine Migration (Entscheidung des Auftraggebers, 2026-12-07) |
| | | | | **Summe** | **A = 6, B = 5** (bis 2026-12-06: A = 5, B = 4) |

Die Entscheidung hängt allein an F5; ob F5 zählt, entscheidet der Auftraggeber (E2).

**Nachtrag 2026-12-07, neue Ergebnisart `BLOCKED_END_STATUS`.** Entscheidung des Auftraggebers im Chat: Zeigt `statusMapping` auf einen End-Status der Zielversion, wird das Ticket nicht umgestellt. Begründung: Ein Ticket schließt man über eine Transition, nicht über eine Migration; sonst entstünde eine Zeile im End-Status mit `process_instance_id`, was `assertConsistent` widerspricht. Vor der Änderung stellten beide Varianten das Ticket in diesem Fall mit `MIGRATED` um (rot gesehen in F6 und in den drei neuen Vertragstests). Status, Version, Instanz und Revision bleiben unverändert; im Stapel bleiben die übrigen Tickets umgestellt (Vertragstest `job blocks tickets mapped to an end status and migrates the others`). Die Prüfung liegt in beiden Laufzeiten direkt nach `BLOCKED_STATUS_MISSING` und vor `BLOCKED_ACTIVE_JOBS` (Aufgabe 23, Festlegung 4a).

**Auswirkung auf die Zählung und die Stoppregel nach Aufgabe 23.** Eine Blockade ist kein `FAILED`. Die Zählregel (Abschnitt (b)) zählt aber jeden Auslöser, der den Auftrag scheitern *oder blockieren* lässt; F1 und F2 sind ebenfalls Blockaden und zählen. F6 ist deshalb ein eigener Fall und gilt für A und B:

- Zählung nach der Zählregel des Plans (Antwort (a)): A = 6, B = 5. Der Unterschied bleibt genau ein Fall (F5); Bedingung (3) bliebe unter (a) verletzt wie vorher.
- Zählung nach der Antwort (b) zu E2 (Ergebnisarten, die der Betreiber unterscheidet): A und B je drei Ergebnisarten (`BLOCKED_STATUS_MISSING`, `BLOCKED_END_STATUS`, `FAILED`); weiter gleich, (3) bleibt erfüllt.
- Die Zahl der `FAILED`-Fälle ist unverändert (A: F3, F4, F5; B: F3, F4).
- Die Stoppregel aus Aufgabe 23, Schritt 11 („andere Zählung als A = 5, B = 4") ist dem Wortlaut nach berührt. Der Sachverhalt in `docs/vorlagen/g1-bedingung-3.md` nennt noch vier gemeinsame Fälle und „A = 5, B = 4". Ob die Vorlage berichtigt und neu vorgelegt wird, bevor ADR 0002 angenommen wird, entscheidet der Auftraggeber; die Vorlage ist hier nicht geändert.

Beobachtete Ursache je `FAILED` im Lauf (Log von `BatchWorkflowMigrationJob`): F3 `RevisionConflictException` aus dem Double; F4 `IllegalArgumentException` („Target definition … differs from definition …") aus Festlegung 2; F5 `FlowableException` („Cannot find the process to migrate") aus `ProcessInstanceMigrationBuilder.migrate`. Die Zusatz-Zusicherung zu F3 in A (Instanz steht nach dem Fehlschlag auf der alten Prozessdefinition) ist grün: Die Engine-Migration rollt mit der Transaktion des Tickets zurück.

Hinweis zu E2: Der Auftraggeber hat E2 mit (b) beantwortet (`docs/vorlagen/g1-bedingung-3.md`). Nach (b) zählen die Ergebnisse, die der Betreiber unterscheidet. In diesen Fällen sind das in beiden Varianten dieselben drei Ergebnisarten: `BLOCKED_STATUS_MISSING` (F1, F2), `BLOCKED_END_STATUS` (F6, seit 2026-12-07) und `FAILED` am einzelnen Ticket (F3, F4, in A auch F5). Die Übertragung nach `perf/migration-error-cases.json` macht Aufgabe 16.

## (b) Zählregel

**Zählregel zu Bedingung (3) aus 5.5.** Ein Fehlerfall ist ein unterscheidbarer Auslöser, der den Migrationsauftrag für ein Ticket scheitern oder blockieren lässt, belegt durch eine Testmethode in `MigrationErrorCasesTest` (Aufgabe 23); Ausgangs- und Zielversion haben weder Timer noch asynchrone Aktion. Zwei Methoden mit demselben Auslöser sind ein Fall. Eine zusätzliche Zusicherung zu einem gemeinsamen Auslöser ist kein eigener Fall. Ein Fall zählt für jede Variante, in der seine Methode läuft. Die Zuordnung steht maschinenlesbar in `perf/migration-error-cases.json` (Aufgabe 16). Nach dieser Zählung steht es A = 5, B = 4 (seit F6 am 2026-12-07: A = 6, B = 5, siehe (a)); der einzige Fall nur in A ist „Zeile verweist auf eine Instanz, die in der Engine fehlt".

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

Befund zur Engine (Aufgabe 24, Modelle mit Timer): Wartet ein Ticket in einem Status mit Timer-Transition (im Testmodell `waiting` mit `auto_close` nach `PT48H`), führt Flowable zusätzlich zum Token des Tasks ein Kind-Token für das Boundary-Event und einen Timer-Job in `act_ru_timer_job`. Je Timer-Transition aus dem aktuellen Status kommen also ein Kind-Token und ein Job hinzu (`WorkflowRuntimeContract.assertEngineConsistent` prüft `1 + Zahl der Timer` Kind-Token und ebenso viele Timer-Jobs). Die Vorgabe „höchstens eine Execution und ein Task je offenem Ticket" (5.5) gilt damit nur für Status ohne Timer. Verlässt das Ticket den Status von Hand, sind Token und Job wieder weg (Test `leaving the status by hand cancels its timer`).

Befund zur BPMN-Erzeugung (Aufgabe 24): Flowable 8.0.0 lehnt das Deployment ab, wenn der einzige Fluss aus einem exklusiven Gateway eine Bedingung trägt (`flowable-exclusive-gateway-condition-not-allowed-on-single-seq-flow`). Das trat zuerst im Timer-Modell auf (`waiting` hat nur `answer` ohne Timer). `BpmnGenerator` schreibt die Auswahlbedingung seitdem nur, wenn ein Gateway mehr als einen Fluss hat (Test `the only flow leaving a gateway carries no condition`). Ob die Transition erlaubt ist, prüft weiter die Laufzeit vor `EngineInstances.complete`.

## (d) Wechsel zu Timern

Belegt durch `app/src/test/kotlin/org/protrack/workflow/TimerSwitchTest.kt` (`TimerSwitchVariantATest`, `TimerSwitchVariantBTest`, je 4 Fälle, grün am 2026-12-06 auf testbox). Ausgang `WorkflowTestModels.simple()`, Ziel `withTimer(v1)`.

| | Variante A | Variante B |
|---|---|---|
| Ergebnis je offenem Ticket | `MIGRATED` (Instanz besteht schon) | `MIGRATED_INSTANCE_CREATED` (Instanz entsteht) |
| Engine-Aufrufe je Ticket | eine Abfrage `hasActiveJobs` und eine Instanz-Migration (`ProcessInstanceMigrationBuilder.migrate`) | ein Start der Instanz; steht das Ticket nicht im Anfangsstatus, dazu ein Versetzen des Tokens (`ChangeActivityStateBuilder.changeState`) |
| Engine-Aufrufe je Zielversion | ein Deployment (`ensureDeployed`, danach aus der Abfrage) | ebenso |
| Ticket im End-Status | bleibt auf der alten Version, keine Instanz | ebenso |
| Ticket mit ausführbarem Job | `BLOCKED_ACTIVE_JOBS`, bleibt auf der alten Version | ebenso |
| Zuordnung auf einen End-Status (seit 2026-12-07) | `BLOCKED_END_STATUS`; Status, Version, Instanz, Revision und wartender Timer unverändert | ebenso; beim Wechsel von einem Modell ohne Timer entsteht keine Instanz |
| Fehler an einem Ticket (Projektion scheitert) | `FAILED`; Instanz-Migration rollt mit zurück; weder Instanz ohne Zeile noch Zeile ohne Instanz | `FAILED`; die neue Instanz rollt mit zurück; ebenso keine Waise |

Nach dem Wechsel läuft ein umgestelltes Ticket in seinen Timer: `ask`, Timer von Hand feuern, Status `done` (Test `after the switch a migrated ticket runs into its timer`). Der Rückwechsel von einem Modell mit Timer auf eines ohne gehört nicht zu Stufe 0; Variante B wirft dafür `UnsupportedOperationException`, was der Auftrag als `FAILED` zählt.

Die Zählung aus Abschnitt (a) ändert sich nicht, weil sie nur Modelle ohne Timer betrifft. Der Fall „Zuordnung auf einen End-Status" mit Timer-Modellen ist durch den Vertragstest `migrate with a timer workflow blocks when the mapping points to an end status` belegt (Timer-Modell auf nächste Version; einfaches Modell auf Timer-Modell); er zählt nicht zusätzlich, weil (a) nur Modelle ohne Timer zählt und der Auslöser derselbe ist wie in F6.

## Prüfervergleich (Aufgabe 16, Schritt 18)

`perf/migration-error-cases.json` (Stand `89b9d20`, `counting` = `outcomes`, A = 3, B = 3) mit dieser Datei, Abschnitt (a) und Hinweis zu E2, verglichen: stimmt überein. Geprüft von MR (Auftraggeber) am 2026-12-09, Ergebnis im Chat, eingetragen durch Claude in seinem Auftrag. Die Datei ist unverändert; `ruleSha256` der 24 Messdateien vom 2026-12-08 bleibt gültig.
