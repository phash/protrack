### A. Aktualität

Ein direkter Rohabruf der `maven-metadata.xml`- bzw. `/latest`-Endpunkte steht ohne Shell- und HTTP-Client nicht zur Verfügung; die Prüfung erfolgte über Websuche (29 Einträge geprüft; exakte Patchstände wie `jackson-module-kotlin` `3.1.8` und einige npm-Hilfspakete waren darüber nicht direkt abrufbar).

1. **Stelle:** Abschnitt [Versionen](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L41-L155) (`kotlin`, `postgres-image`, `flyway`, `typescript`).
   **Problem:** Vier zentrale Einträge nutzen bewusst nicht die neueste Version, teils mit widersprüchlicher Begründung zur BOM-Steuerung.
   **Beleg:** Websuche liefert `kotlin-stdlib` `2.5.0` (Plan: `2.4.21`), `PostgreSQL` `19.0` (Plan: `18.7`), `flyway-database-postgresql` `13.13.0` (Plan: BOM `12.11.0`), `typescript` `7.0.2` (Plan: `6.0.3`). Für `typescript` (`typescript-eslint` `8.74.0` verlangt `<6.1.0`), `flyway` (Boot-4.2.0-BOM) und `PostgreSQL` `18.7` (19.0 ohne Minor-Release) tragen die Begründungen. Bei `kotlin` `2.4.21` nennt der Plan „Wert des Spring-Boot-BOM“, doch Gradle-Plugins (`kotlin.jvm`, `kotlin.plugin.spring`) werden nicht über `platform(spring-boot-dependencies)` versioniert.
   **Korrektur:** Bei `kotlin` Begründung auf Plugin-Kompatibilität statt BOM korrigieren und `2.5.0` in Aufgabe 1/3 gezielt gegenproben; Ausnahmen explizit gegen die Auftraggeber-Vorgabe abzeichnen lassen.

2. **Stelle:** Abschnitt [Versionen](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L58-L83), Aufgabe 39.
   **Problem:** Registry-Abweichungen bei `postgresql`, `jackson-module-kotlin`, `@svar-ui/react-gantt` und `bpmn-js`.
   **Beleg:** Websuche nennt `org.postgresql:postgresql` `42.7.15` (Plan: BOM `42.7.14`), `jackson-module-kotlin` bis `3.2.x`/`3.3.x` (Plan: BOM `3.1.8`), `@svar-ui/react-gantt` `latest` = `2.8.3` bei gleichzeitiger Erwähnung von `2.8.4` und `bpmn-js` `latest` auf npm = `18.31.1` (Plan: `18.33.1`, auf GitHub belegt). `spring-boot-dependencies` `4.2.0`, `spring-modulith-bom` `2.2.0`, `flowable-bom` `8.0.0`, `archunit` `1.5.1`, `kotest-property` `6.2.7`, `testcontainers-postgresql` `2.0.5`, `junit-platform-launcher` `6.1.3`, `gradle` `9.9.3`, `node` `26.14.0`, `pnpm` `12.26.0`, `react` `19.3.1`, `vite` `8.4.1`, `vitest` `5.1.2`, `eslint` `10.16.0`, `i18next` `27.2.10` und `@playwright/test` `1.65.2` stimmen mit der Websuche überein.
   **Korrektur:** Bei BOM-Einträgen kenntlich machen, dass die Spalte den BOM-Stand und nicht Registry-Latest zeigt; `bpmn-js`- und `@svar-ui/react-gantt`-Versionen per `pnpm view <pkg> dist-tags` vor Aufgabe 32/39 verifizieren.

3. **Stelle:** Aufgabe 2, [PostgresContainerConfig / PostgresTestBase](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L1123-L1137).
   **Problem:** Ungeprüfte generische Signatur von `PostgreSQLContainer` in Kotlin.
   **Beleg:** `fun postgres(): org.testcontainers.postgresql.PostgreSQLContainer` steht ohne Typparameter. Testcontainers definiert `PostgreSQLContainer<SELF extends JdbcDatabaseContainer<SELF>>`; in Kotlin scheitert der Aufruf ohne `<*>` oder `<Nothing>`, sofern Testcontainers 2.0.5 die Generics nicht entfernt hat.
   **Korrektur:** Signatur auf `PostgreSQLContainer<*>` prüfen bzw. anpassen.

4. **Stelle:** Aufgabe 1, [ToolchainTest](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L1041-L1043).
   **Problem:** `KotlinVersion.CURRENT` prüft zur Laufzeit keine fremde Stdlib-Version.
   **Beleg:** `KotlinVersion.CURRENT` wird vom Kotlin-Compiler als Konstante in den Bytecode der Testklasse übersetzt; ein Versions-Mismatch durch transitive BOM-Abhängigkeiten (`kotlin-reflect`) bliebe unentdeckt.
   **Korrektur:** Gegen `KotlinVersion::class.java.package.implementationVersion` oder `./gradlew :app:dependencies` prüfen.

### B. Testgetrieben

1. **Stelle:** Aufgabe 1 Schritt 3 & 6, Aufgabe 14 (`db.sh`), Aufgabe 15 Schritt 7, Aufgabe 35 Schritt 1–2, Aufgabe 38 Schritt 8 ([Plan](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L952-L1020)).
   **Problem:** Build-/Skript-Artefakte und schwellendefinierende Dateien entstehen ohne vorher roten Test.
   **Beleg:** `settings.gradle.kts`, `build.gradle.kts`, `libs.versions.toml`, `perf/scripts/db.sh` (ungetestet), ADR 0002/0005, `gantt-thresholds.json` und `gantt.perf.ts` (inklusive `GANTT_RESULTS_ROOT`) werden ohne vorherigen Fehlschlag erstellt. In Aufgabe 20/21 Schritt 7 werden erst `TODO()`-Rümpfe als Produktivcode angelegt, um danach Fehler zu sehen.
   **Korrektur:** Skripte (`db.sh`, `check-peers.sh`) über `--dry-run`-Tests analog `MeasureScriptTest` vorab testen; `thresholdsFrozen.test.ts` vor Aufgabe 35 schreiben; `WorkflowRuntimeContract` vor dem Anlegen von `TableWorkflowRuntime`/`EngineWorkflowRuntime` gegen eine minimale Stub-/Dummy-Implementierung im Test rot laufen lassen.

2. **Stelle:** Aufgabe 1 Schritt 4 (`ToolchainTest`), Aufgabe 8 Schritt 8–9 (`SecurityInheritanceIT`), Aufgabe 22 Schritt 3, Aufgabe 32 Schritt 11, Aufgabe 33 Schritt 9, Aufgabe 37 Schritt 2 & 5 ([Plan](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L5579)).
   **Problem:** Tests sind beim ersten Lauf bereits grün, sodass der rote Schritt entfällt und manuelle Code-Sabotagen („Gegenproben“) nachgeschoben werden müssen.
   **Beleg:** `ToolchainTest` (Aufgabe 1) und `PermissionActionIT` (Aufgabe 10) testen bereits Erstelltes; Aufgabe 22 räumt selbst ein: „Beide Tests können sofort grün sein“; ebenso `tsconfigStrict.test.ts`, `catalog.test.ts`, `thresholdsFrozen.test.ts` und `svarLicense.test.ts`.
   **Korrektur:** Invarianten-Tests (`WorkItemWorkflow`-Sperre in Aufgabe 22, `tsconfig`-Strenge in 32) direkt beim Schreiben der zugehörigen Implementierung (Aufgabe 20/21 bzw. vor dem Anlegen von `tsconfig.json`) einführen.

3. **Stelle:** Aufgabe 15 ([Budgets](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L4061-L4096)), Aufgabe 16 ([workflow.migrate_batch](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L4411)), Aufgabe 12/16 (`CopyDataGenerator`).
   **Problem:** Teilweise fehlende Entscheidungsschwellen und vorab im Plan gedruckte Budgetzahlen.
   **Beleg:** Aufgabe 15 enthält die konkreten Millisekunden- und Byte-Budgets bereits im Plan vor der Basismessung (Aufgabe 14), statt sie erst in S0-5 aus den Bedienklassen abzuleiten. Für `workflow.migrate_batch` gibt es zwar ein Budget in `budgets.json`, aber in `RuntimeRule` keine Schwelle für G1; für die Generierungszeit von 1 Mio. Engine-Instanzen in Variante A fehlt eine Abbruch-/Zeitgrenze.
   **Korrektur:** Vorgeschlagene Budgets vor Aufgabe 14 neutral als Platzhalter oder schon in Aufgabe 1 vor jeder Messung einfrieren; für `workflow.migrate_batch` und Datengenerierung maximale Abbruchzeiten festlegen.

### C. Ausführbarkeit

1. **Stelle:** Aufgabe 14, [PerfMain / measure.sh / build.gradle.kts](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L3846-L3955).
   **Problem:** Fehlende Umgebungsvariable `PROTRACK_POSTGRES_IMAGE` in `PerfMain` und unbelegtes `sudo` auf `testbox`.
   **Beleg:** `db.sh` setzt `PROTRACK_POSTGRES_IMAGE` nur in seiner Subshell; `perf/build.gradle.kts` (`JavaExec`) erhält `protrack.postgres.image` aus `build.gradle.kts` (nur für `Test`-Tasks konfiguriert) nicht. Dennoch verlangt `PerfMain` `image` für `HardwareProfile.environment(...)`. Zudem setzt `measure.sh` passwortloses `sudo tee /proc/sys/vm/drop_caches` voraus, was in den Werkzeug-Vorbedingungen (Globale Vorgaben) fehlt.
   **Korrektur:** `PROTRACK_POSTGRES_IMAGE` direkt in `measure.sh` bzw. per `JavaExec`-SystemProperty aus `libs.versions.toml` setzen und `sudo`-Berechtigung auf `testbox` in Aufgabe 1 Schritt 1 prüfen.

2. **Stelle:** Aufgabe 23 Schritt 11 vs. Aufgabe 24 ([TableWorkflowRuntime](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L5722-L5762)).
   **Problem:** Konstruktorbruch in `MigrationErrorCasesTest` nach Aufgabe 24.
   **Beleg:** Aufgabe 23 instanziiert `TableWorkflowRuntime(store, registry, FailingProjector(...), conditions, evaluator, tx)` direkt. Aufgabe 24 fügt `TableWorkflowRuntime` den Pflichtparameter `engine: EngineInstances` hinzu, nennt `MigrationErrorCasesTest.kt` aber nicht unter den zu ändernden Dateien.
   **Korrektur:** `MigrationErrorCasesTest.kt` in Aufgabe 24 unter „Ändern“ aufnehmen oder `engine: EngineInstances` von Beginn an / mit Factory übergeben.

3. **Stelle:** Aufgabe 12 vs. Aufgabe 16 ([CopyDataGenerator / RuntimeOpenWorkflowWriter](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L3177-L4346)).
   **Problem:** Unausgesprochene Ausführungsreihenfolge führt bei falscher Implementierung von `CopyDataGenerator` zu leeren Abfragen.
   **Beleg:** `RuntimeOpenWorkflowWriter` ruft `PerfWorkflowModels.simple(jdbc)` auf, das Zeilen aus `workflow_definition` und `workflow_status` liest. Aufgabe 12 legt jedoch nicht fest, dass `CopyDataGenerator` zuerst alle Definitionen, Status und `work_item`-Zeilen per `COPY` schließen muss, bevor `openWorkflow.write(...)` beginnt.
   **Korrektur:** Diese Reihenfolgepflicht ausdrücklich in Aufgabe 12 „Festlegungen“ und in `CopyDataGeneratorTest` festschreiben.

4. **Stelle:** Aufgabe 4 Schritt 6–9 ([ModuleBoundaryTest](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L1522-L1570)).
   **Problem:** Unbelegte Annahmen zu Spring Modulith `2.2.0` und Exception-Typ bei Zyklen.
   **Beleg:** `ModuleBoundaries.verify` ruft zuerst `ApplicationModules.of(...).verify()` und danach ArchUnits `beFreeOfCycles()` auf. `CycleFixture` erwartet jedoch `Violations::class.java` mit `"Cycle"` (ArchUnit wirft `AssertionError`), und `InternalAccessFixture` sowie `CycleFixture` tragen weder `@SpringBootApplication` noch `@Modulithic`.
   **Korrektur:** Erwartete Exceptions und Modul-Erkennung der Fixtures in Aufgabe 4 an Spring Modulith `2.2.0` prüfen und ggf. `@Modulithic` ergänzen.

5. **Stelle:** Aufgabe 19 & 27 ([StatusWriteSiteTest](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L5213), `ProTrackExpressionManager`), Aufgabe 24 (`TimerTransitionListener`).
   **Problem:** Pfadannahme und unbelegte Flowable-8-Interna.
   **Beleg:** `StatusWriteSiteTest` nutzt `Path.of("src/main/kotlin")` statt `protrack.rootDir` (scheitert bei Start außerhalb von `app/`). `ProTrackExpressionManager` implementiert `ExpressionManager`, ohne die abstrakten Methoden in Flowable 8 (`beans`, `FunctionDelegate`, `VariableContainer`-Auflösung) zu belegen. `TimerTransitionListener` (Aufgabe 24) beschreibt nicht, wie bei `SEQUENCEFLOW_TAKEN` vom Event auf `workItemId` geschlossen wird, und der Fallback über `ACTIVITY_STARTED` auf ein `endEvent` ist mehrdeutig.
   **Korrektur:** `protrack.rootDir` einheitlich nutzen; fehlende Flowable-Signaturen als vorab zu prüfende Interface-Liste in Aufgabe 3/21 ergänzen; im Listener `work_item_workflow` über `process_instance_id` nachschlagen.

6. **Stelle:** Aufgabe 37 & 38 ([GanttChart](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L7617-L7844)).
   **Problem:** Unbelegte SVAR-MIT-Annahmen und fragiles Scroll-DOM.
   **Beleg:** Websuche zeigt, dass SVAR React Gantt im MIT-Kern zwar Basis-Links darstellt, aber erweiterte Scheduling-Typen (`SS`/`FF`/`SF`) PRO-Merkmale sind, das Prop `readonly` (nicht `readOnly`) heißt, `update-task` während des Ziehens mit `inProgress: true` feuert und `gantt.perf.ts` einen einzigen `scrollContainer` für vertikales und horizontales Scrollen voraussetzt.
   **Korrektur:** In Aufgabe 37 explizit `readonly` und `inProgress === false` im Adapter vermerken und ggf. getrennte Scroll-Selektoren für vertikal/horizontal in `ganttSelectors.ts` zulassen.

### D. Umfang

1. **Stelle:** Aufgaben 5, 11–17, 18–24, 28–30, 34, 38 ([Aufgabenübersicht](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L848-L911)).
   **Problem:** Überdimensionierung über reine Spikes und Messungen hinaus (ca. 61 000 Wörter, 39 Aufgaben).
   **Beleg:** Statt minimaler Spikes verlangt der Plan ein komplettes Produktions- und Analyse-Framework: eigenen Kotlin- und TS-AST-Scanner (`OwnershipScanner`, `hardcodedText.ts` ohne nennenswerte Stufe-0-UI), doppelte Messdatei-Infrastruktur in Kotlin und TypeScript, Git-Historien-Wächter (`BudgetFreeze`, `thresholdsFrozen.test.ts`), vollständigen `WorkflowModelValidator` inkl. End-Status-Erreichbarkeit (laut [Roadmap](file:///home/manuel/claude/protrack/docs/roadmap.md#L113) erst S1-3), Stapelmigration (S1-4) sowie Feiertags-/DST-Logik und 300×5 Property-Tests im Rechenkern vor der ersten Netzlimit-Messung (die ohne Feiertage läuft).
   **Korrektur:** S0-6a und S0-8 auf minimale Mess-Spikes kürzen; `WorkflowModelValidator`, komplette Feiertags-/DST-Kalenderlogik und `hardcodedText.ts` in Stufe 1 (S1-3/S1-6a) verschieben; ein einziges leichtgewichtiges Messformat ohne Git-Audit-Code nutzen.

2. **Stelle:** [Abschluss von Stufe 0](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L8062-L8074) vs. [Roadmap Abschnitt 5 & 9](file:///home/manuel/claude/protrack/docs/roadmap.md#L280-L406).
   **Problem:** Aufgaben für Gate G5 (Kalibrierung und Bestätigung offener Konzeptzuordnungen) und Hardware-Übertragbarkeit fehlen.
   **Beleg:** Der Plan legt `stufe-0-ist-aufwand.md` an, enthält aber keine Aufgabe für die Kalibrierung der Stufen 1–4 und für die in Roadmap Abschnitt 9 verlangte Vorlage vor G5; S und M laufen ausschließlich über Container-Limits auf einem Host (`testbox`).
   **Korrektur:** Abschließende Aufgabe „Kalibrierung und Gate-G5-Vorlage“ ergänzen und Testbox-Abweichung zur echten Zielhardware als Risiko im Nachweisbericht dokumentieren.

### E. Gate G1 vor der Messung

1. **Stelle:** [Schnittstellen Workflow](file:///home/manuel/claude/protrack/docs/superpowers/plans/2026-12-04-stufe-0-nachweise-und-fundament.md#L511), Aufgabe 16 Schritt 20, Aufgabe 23 Schritt 15 vs. [Konzept 5.5](file:///home/manuel/claude/protrack/docs/konzept-v3.md#L376-L383) & [Konzept 20](file:///home/manuel/claude/protrack/docs/konzept-v3.md#L919).
   **Problem:** Bedingung (3) wird so definiert, dass G1 per Testanzahl schon vor jeder Messung gegen Variante A feststeht.
   **Beleg:** Konzept 5.5 und 20 legen fest, dass Variante A vs. B *„durch Messung entschieden“* wird. Der Plan zählt in `MigrationErrorCasesTest` (Aufgabe 23) jedoch Testmethoden für Modelle *ohne* Timer und zählt zwei Engine-spezifische Fälle (F5: gelöschte Instanz, F6: Rollback bei Instanzfehler) gegen A (A = 6, B = 4). Damit verliert A Bedingung (3) strukturell vor dem ersten Lastlauf (Aufgabe 16 Schritt 20 schlägt konsequent vor, `runtime-a` gar nicht erst zu messen), während Timer-Workflows in B (Aufgabe 24) ausgeklammert bleiben.
   **Korrektur:** Bedingung (3) entweder auf *unbehandelte/inkonsistente* Fehlerfälle oder auf tatsächliche Migrationsfehler im Lastlauf (`workflow.migrate_batch`) beziehen statt auf die Anzahl erwarteter Testmethoden, sodass erst die Messung in S0-6b G1 entscheidet.

**Urteil:** Der Ausführungsplan ist wegen der Vorab-Entscheidung von Gate G1 durch die Fehlerfall-Zählregel, der ungetesteten Infrastruktur-/Schwellenschritte sowie mehrerer Ausführungsbrüche (`PROTRACK_POSTGRES_IMAGE`, Konstruktor-Mismatch Aufgabe 23/24, unbelegte Flowable-/SVAR-Annahmen) und des für eine Spike-Stufe überdehnten Umfangs vor Beginn der Umsetzung nachzubessern.
