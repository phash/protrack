# ADR 0001: Versionskombination aus Flowable, Spring Boot, JDK und PostgreSQL

- Status: angenommen
- Datum: 2026-12-06
- Aufgabe: S0-1
- Geprüft von: MR (Auftraggeber), angenommen am 2026-12-06 im Chat, eingetragen durch Claude in seinem Auftrag

## Kontext

Vorgabe ist „nur aktuelle Bibliotheken". Der Plan zu Stufe 0 legt die Versionen im Abschnitt „Versionen" fest und nennt vier offene Verträglichkeitsfragen, die vor jeder weiteren Arbeit durch einen ausführbaren Rauchtest zu beantworten sind:

1. **Flowable 8.0.0 mit Spring Boot 4.2.0.** Flowable 8.0.0 ist gegen Boot 4.0.2, Framework 7.0.3 und Jackson 3.0.1 gebaut. Reihenfolge der Versuche: (a) Boot 4.2.0 mit Spring Modulith 2.2.0; (b) Boot 4.1.3 mit Spring Modulith 2.1.3. Eine Linie 4.0.x wird nicht versucht.
2. **Flowable 8.0.0 auf JDK 25.** Flowable 8.0.0 hat Bytecode-Ziel 17; der Lauf auf JDK 25 war nicht belegt.
3. **Flowable 8.0.0 und Flyway 12.11.0 mit PostgreSQL 18.7** und das Zusammenspiel beim Start: Flyway zuerst, dann die Schema-Migration der Engine, beides auf leerer Datenbank und beim zweiten Start.
4. **Kotlin 2.4.21 mit Gradle 9.9.3, ktlint 1.8.0 und Kotest 6.2.7.**

Die Engine läuft eingebettet, nur die Process Engine, mit History-Level `none`; das Engine-Schema migriert die Engine selbst, Flyway migriert nur ProTrack-Tabellen (Konzept 3.4, 4.4, 5.5).

## Entscheidung

### (1) Getragene Kombination

Versuch (a) trägt. Die Tabelle nennt die tatsächlich aufgelösten Versionen (Stand Commit `c140fff`, `dependencyInsight` auf `runtimeClasspath`):

| Baustein | Version | Beleg |
|---|---|---|
| JDK | JDK 25 (Eclipse Temurin 25) | `FlowableSmokeIT`, `ToolchainTest`: `Runtime.version().feature()` ist 25 |
| Kotlin | Kotlin 2.4.21 | `ToolchainTest`: `KotlinVersion.CURRENT` gleich Katalogwert |
| Gradle | Gradle 9.9.3 | Wrapper mit `distributionSha256Sum` (Aufgabe 1) |
| Spring Boot | Spring Boot 4.2.0 | `org.springframework.boot:spring-boot:4.2.0`; Spring Framework 7.1.0 (`spring-core:7.1.0`); Jackson 3.1.8 (`tools.jackson.core:jackson-databind:3.1.8`) |
| Spring Modulith | Spring Modulith 2.2.0 | `org.springframework.modulith:spring-modulith-core:2.2.0` |
| Flowable | Flowable 8.0.0 | `org.flowable:flowable-engine:8.0.0`; `act_ge_property.schema.version` = `8.0.0.0` |
| PostgreSQL-Server | PostgreSQL 18.7 (`postgres:18.7`) | `FlowableSmokeIT`: `SHOW server_version` beginnt mit 18.7 |
| PostgreSQL-JDBC | 42.7.14 (BOM) | `org.postgresql:postgresql:42.7.14` |
| Flyway | Flyway 12.11.0 (BOM) | `org.flywaydb:flyway-core:12.11.0` |
| Kotest | Kotest 6.2.7 (`kotest-property`) | `ToolchainTest`: `checkAll` in `runBlocking` |
| ktlint | ktlint 1.8.0 mit Plugin 14.2.0, bleibt | `./gradlew ktlintCheck` grün |

Damit sind die Verträglichkeitsfragen 1 bis 4 für Versuch (a) beantwortet. Versuch (b) war nicht nötig; der Katalog bleibt unverändert.

Die Startreihenfolge stellt `org.protrack.workflow.internal.EngineAfterFlywayPostProcessor` her: Die Bean-Definition `processEngine` hängt von `flywayInitializer` ab. Ohne ihn legt die Engine ihre Tabellen vor Flyway an, und Flyway bricht mit „Found non-empty schema(s) "public" but no schema history table" ab (siehe Belege).

### (2) Abweichungen von der neuesten Version

Übernommen wörtlich aus dem Plan, Abschnitt „Bewusste Abweichungen von der neuesten Version" (Stand 2026-12-04). Jede Zeile ist eine Ausnahme von der Vorgabe „nur aktuelle Bibliotheken" und braucht die Zustimmung des Auftraggebers. Ohne seine Entscheidung bleibt die festgelegte Version.

| Bibliothek | Festgelegt | Neueste | Grund | Gegenprobe |
|---|---|---|---|---|
| Kotlin (Plugin und Bibliotheken) | 2.4.21 | 2.5.0 | Das Spring-Boot-BOM 4.2.0 legt stdlib und kotlin-reflect auf 2.4.21 fest; das Plugin muss gleichziehen. 2.5.0 ist vom 2026-12-02 und mit Boot 4.2.0, ktlint 1.8.0 und Kotest 6.2.7 nicht belegt. | Aufgabe 3, Schritt „Gegenprobe neueste Versionen", Lauf 1 |
| PostgreSQL-Image | 18.7 | 19.0 | 19.0 ist vom 2026-11-26, ohne Minor-Release und jünger als Flowable 8.0.0 und Flyway 12.11.0. | Aufgabe 3, derselbe Schritt, Lauf 2 |
| `org.postgresql:postgresql` | 42.7.14 (BOM) | 42.7.15 | Der Plan überschreibt keine Version des BOM; die geprüfte Kombination ist die des BOM. | Aufgabe 3, derselbe Schritt, Lauf 3 |
| Flyway | 12.11.0 (BOM) | 13.13.0 | Hauptversionssprung gegen das BOM; die Flyway-Anbindung von Boot 4.2.0 ist gegen 12 gebaut. | keine in Stufe 0; erneute Prüfung vor Stufe 1 |
| `jackson-module-kotlin` | 3.1.8 (BOM) | 3.3.0 | Boot 4.2.0 ist gegen Jackson 3.1 gebaut, Flowable 8.0.0 gegen 3.0. | keine in Stufe 0; erneute Prüfung vor Stufe 1 |
| TypeScript | 6.0.3 | 7.0.2 | `typescript-eslint` 8.74.0 erlaubt als Peer nur `>=4.8.4 <6.1.0`. | Aufgabe 32, Schritt 13 (`check-peers.sh` mit 7.0.2 endet mit der Peer-Meldung) |
| `eslint-plugin-jsx-a11y` | nicht eingebaut | 6.10.2 | Lässt ESLint 10 nicht zu. | keine; erneute Prüfung vor Stufe 1 |

Ergebnisse der Gegenproben (Aufgabe 3, Schritt 10, 2026-12-06): siehe „Belege". Kein Ergebnis ändert den Katalog; das entscheidet der Auftraggeber (E6). Die Planzeile zu Kotlin ist seit 2026-12-06 berichtigt: Lauf 1 war mit Boot 4.2.0, ktlint 1.8.0 und Kotest 6.2.7 grün; für 2.4.21 spricht nur noch die Treue zum BOM.

### (3) Entscheidungen des Plans

- Datenzugriff über `JdbcClient` (`spring-boot-starter-jdbc`), kein jOOQ. Grund: Stufe 0 braucht handgeschriebenes SQL über Views und keinen Codegenerator im Build.
- Übersetzungsgerüst der Oberfläche mit i18next (`i18next` 27.2.10, `react-i18next` 18.0.3); das Konzept legt keine Bibliothek fest. TypeScript 6.0.3 nach Zeile „TypeScript" oben.
- SPDX-Kennung `AGPL-3.0-only` in `web/package.json` als Annahme zur Lizenz AGPL-3.0 (Konzept 13).

## Belege

- **Versuch (a), 2026-12-06: trägt.** Spring Boot 4.2.0, Spring Modulith 2.2.0, Flowable 8.0.0 auf JDK 25 gegen PostgreSQL 18.7 (testbox).
  - Erster Lauf ohne `EngineAfterFlywayPostProcessor` (Schritt 5): kein Bindungsfehler (`NoSuchMethodError`, `NoClassDefFoundError`, `ClassNotFoundException` kommen nicht vor). Die Engine startete auf JDK 25 gegen PostgreSQL 18.7 und legte ihr Schema an (`ProcessDbSchemaManager: performing create on engine with resource org/flowable/db/create/flowable.postgres.create.engine.sql`, `ProcessEngineImpl: ProcessEngine default created`). Danach brach der Kontext ab: `BeanCreationException: Error creating bean with name 'flywayInitializer' … Found non-empty schema(s) "public" but no schema history table. Use baseline() or set baselineOnMigrate to true to initialize the schema history table.` Dadurch waren alle 7 Tests rot, nicht nur der erwartete Test `flyway runs before the engine migrates its schema`. Ursache ist genau die fehlende Startreihenfolge, die Schritt 7 herstellt.
  - Nach `EngineAfterFlywayPostProcessor` (Schritt 8): `./gradlew :app:integrationTest --tests "org.protrack.workflow.*"` mit 7 Tests grün (`FlowableSmokeIT` 6, `RestartOnExistingDatabaseIT` 1); `FlywayStartIT` bleibt grün.
- **Versuch (b):** nicht ausgeführt, weil (a) trägt.
- **Tests:** `FlowableSmokeIT` und `RestartOnExistingDatabaseIT` mit Commit `c140fff` („test(workflow): Flowable auf JDK 25 und PostgreSQL per Rauchtest belegen").
- **Ausgaben aus Schritt 8** (Stand `c140fff`, `--configuration runtimeClasspath`):
  - `dependencyInsight --dependency tools.jackson.core:jackson-databind`: `tools.jackson.core:jackson-databind:3.1.8`
  - `dependencyInsight --dependency org.springframework:spring-core`: `org.springframework:spring-core:7.1.0 (by constraint)`
  - `dependencyInsight --dependency org.postgresql:postgresql`: `org.postgresql:postgresql:42.7.14 (by constraint)`
  - Tabellen der Engine im Schema `public` (32): `act_evt_log, act_ge_bytearray, act_ge_property, act_hi_actinst, act_hi_attachment, act_hi_comment, act_hi_detail, act_hi_entitylink, act_hi_identitylink, act_hi_procinst, act_hi_taskinst, act_hi_tsk_log, act_hi_varinst, act_procdef_info, act_re_deployment, act_re_model, act_re_procdef, act_ru_actinst, act_ru_deadletter_job, act_ru_entitylink, act_ru_event_subscr, act_ru_execution, act_ru_external_job, act_ru_history_job, act_ru_identitylink, act_ru_job, act_ru_suspended_job, act_ru_task, act_ru_timer_job, act_ru_variable, flw_ru_batch, flw_ru_batch_part`. Die Tabellen `act_hi_*` legt die Engine auch bei History-Level `none` an. `FlowableSmokeIT` prüft über den `HistoryService`, dass `act_hi_procinst` und `act_hi_taskinst` leer bleiben; für die übrigen `act_hi_*`-Tabellen folgt das aus History-Level `none` und ist nicht eigens getestet.
- **Namen aus Schritt 1 und 5** (Fundstellen in der Plandatei, Aufgabe 3, Schritt 1):
  - `flowable.database-schema-update`, `flowable.history-level`, `flowable.check-process-definitions`: `org.flowable.spring.boot.FlowableProperties`, wie angenommen.
  - `flowable.idm.enabled`, `flowable.eventregistry.enabled`: `FlowableIdmProperties`, `FlowableEventRegistryProperties`, wie angenommen. Der Starter `flowable-spring-boot-starter-process` bringt IDM- und Event-Registry-Engine ohnehin nicht mit.
  - Bean `processEngine`: Name wie angenommen, definiert in `ProcessEngineServicesAutoConfiguration.StandaloneEngineConfiguration` als `ProcessEngineFactoryBean` (nicht in `ProcessEngineAutoConfiguration`).
  - Bean `flywayInitializer` vom Typ `FlywayMigrationInitializer` in `FlywayAutoConfiguration.FlywayConfiguration`, wie angenommen.
  - **Abweichung:** `processEngineConfiguration.history` liefert nicht `none`. Spring Boot setzt `historyLevel` (`ProcessEngineAutoConfiguration`, `conf.setHistoryLevel(…)`), `getHistory()` bleibt beim Standard `audit`. `FlowableSmokeIT` prüft deshalb `processEngineConfiguration.historyLevel.key` gleich `none`.
  - `act_ge_property` trägt `schema.version` mit `8.0.0.0`.
  - In Schritt 5 wich kein Bean-Name ab.
- **Aufgabe 1:** `ToolchainTest` (JDK 25, Kotlin-stdlib gleich Katalog, Kotest-Property in Jupiter) und `ktlintCheck` grün (Commit `26cfe81`); am 2026-12-06 auf dem Stand `c140fff` erneut grün (`./gradlew :app:test ktlintCheck`, testbox).
- **Gegenprobe neueste Versionen** (Schritt 10, Arbeitskopie von `c140fff`, je Lauf `./gradlew :app:test ktlintCheck` und `./gradlew :app:integrationTest` auf testbox, Kennung `protrack:probe`):

  | Lauf | Datum | Änderung | Ergebnis |
  |---|---|---|---|
  | 1 | 2026-12-06 | `kotlin = "2.5.0"`, `kotlin-bom:2.5.0` | grün; `ToolchainTest` meldet 2.5.0, das BOM hat gegriffen |
  | 2 | 2026-12-06 | `postgres-image = "19.0"` | grün; `FlywayStartIT` und `FlowableSmokeIT` gegen `postgres:19.0`; Flyway warnt: „Using PostgreSQL 19.0 which is newer than the version Flyway has been verified with. The latest verified version of PostgreSQL is 18." |
  | 3 | 2026-12-06 | `runtimeOnly("org.postgresql:postgresql:42.7.15")` | grün; `dependencyInsight` zeigt `org.postgresql:postgresql:42.7.15` |

- **TypeScript** (aus Commit `f4320bd`, Aufgabe 32, Schritt 20): 2026-12-06, Commit `4691be7`: `pnpm install --frozen-lockfile` ohne Peer-Meldung (zusätzlich `pnpm peers check`: „No peer dependency issues found"), `pnpm run ci` grün auf testbox (Peer-Prüfung, Lint, Typprüfung, 5 Vitest-Tests, Build, 1 Playwright-Test); Gegenprobe mit der neuesten TypeScript-Version 7.0.2 endet mit der Peer-Meldung von typescript-eslint („unmet peer typescript", Wanted „>=4.8.4 <6.1.0" von `typescript-eslint@8.74.0`), Exit 1.
- **Voller Integrationslauf:** 2026-12-06, Stand `d6c76fe`, `./gradlew :app:integrationTest` auf testbox: BUILD SUCCESSFUL mit `FlywayStartIT`, `FlowableSmokeIT`, `RestartOnExistingDatabaseIT` und `EngineEvaluatesNothingTest` (Fremdprüfung Welle 1, `docs/nachweise/fremdpruefung-welle-1.md`). Damit ist `FlywayStartIT` nach `EngineAfterFlywayPostProcessor` auch ohne Testfilter belegt.
- **Auftraggeber:** Annahme am 2026-12-06 durch MR (Auftraggeber), schriftlich im Chat: „ADR 0001 angenommen, bleib bei BOM-Versionen. kotlin 2.4.21 ist ok. Rest passt.“ Damit gelten alle Zeilen der Abweichungstabelle wie festgelegt (Kotlin 2.4.21, PostgreSQL-Image 18.7, `org.postgresql:postgresql` 42.7.14 aus dem BOM, Flyway 12.11.0, `jackson-module-kotlin` 3.1.8, TypeScript 6.0.3, ohne `eslint-plugin-jsx-a11y`) und die Entscheidungen des Plans unter (3) (E6, E7). Der Katalog bleibt unverändert. Eingetragen hat das Claude im Auftrag des Auftraggebers; Übertrag in `docs/vorlagen/entscheidungen-vor-beginn.md`.

## Folgen

- Vor Beginn jeder Stufe und bei jedem Abhängigkeits-Update werden alle Versionen erneut gegen die Registries geprüft, mit `./ci.sh versions` (Aufgabe 6). Ändert sich eine Version aus Abschnitt „Entscheidung", laufen `FlowableSmokeIT` und `RestartOnExistingDatabaseIT` erneut, und dieses ADR wird ersetzt.
- `EngineAfterFlywayPostProcessor` bleibt Pflicht, solange die Engine ihr Schema beim Start selbst migriert.
- **Abbruchregel:** Trägt weder (a) noch (b), oder läuft die Engine nicht auf JDK 25 oder PostgreSQL 18.7, endet die Arbeit an Stufe 0, und der Stack geht als Entscheidung an den Auftraggeber. Für den Stand dieses ADR greift die Abbruchregel nicht: (a) trägt.
- Ohne Annahme dieses ADR durch den Auftraggeber (E6, E7) bleiben die festgelegten Versionen, und Aufgabe 7 beginnt nicht.
