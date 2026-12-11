# Stufe 0 – Nachweise und Fundament: Ausführungsplan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Ziel:** Die offenen Architekturfragen von ProTrack (Versionskombination, Workflow-Laufzeit A oder B, Netzlimit, Lastbudgets, GANTT-Darstellung) sind durch Messung entschieden und als ADR festgehalten, und das Repository trägt ein Gerüst, dessen Build Modulgrenzen und Tabellenbesitz erzwingt.
**Architektur:** Ein modularer Monolith in Kotlin auf Spring Boot mit eingebetteter Flowable-Engine und PostgreSQL als einziger Datenbank. Jedes Fachmodul ist ein Paket nach Spring Modulith, besitzt eigene Tabellen und veröffentlicht versionierte SQL-Leseviews; nur `query` verbindet sie und wendet Rechte in SQL an. Nachtrag 2026-12-11 (Gruppe E): Für die Nacharbeit an den Lesewegen darf ein Besitzer-Modul **neue** Leseviews `_v2` anlegen (additiv); jede `_v1`-View bleibt unverändert und wird weiter vom `ViewContractTest` geprüft. Spikes (Laufzeit A und B hinter `WorkflowRuntime`, Ausdrucksprüfer, Rechenkern, GANTT hinter Adapter) beantworten je eine Frage und liefern Messdateien in einem gemeinsamen Format.
**Technik:** JDK 25, Kotlin 2.4.21, Gradle 9.9.3, Spring Boot 4.2.0, Spring Modulith 2.2.0, Flowable 8.0.0, PostgreSQL 18.7, Flyway, JdbcClient, JUnit 6, Testcontainers 2, ArchUnit 1.5.1, Kotest Property 6.2.7; Node 26.14.0, pnpm 12.26.0, TypeScript 6.0.3, React 19.3.1, Vite 8.4.1, Vitest 5.1.2, Playwright 1.65.2, i18next 27.2.10, SVAR React Gantt 2.8.4.
**Grundlage:** docs/konzept-v3.md, docs/roadmap.md
**Ergänzung (Nachtrag 2026-12-11):** Gruppe E (Aufgaben 41 bis 51, Nacharbeit an den Lesewegen für G3) steht in `docs/superpowers/plans/2026-12-10-g3-nacharbeit-lesewege.md`. Dieser Plan übernimmt daraus Aufgabenübersicht, Ablöseregel und den vorgeschlagenen Wortlaut der Rechteprüfung; die Schritte der Aufgaben 41 bis 51 stehen nur dort.

## Globale Vorgaben

Abschnittsnummern in Klammern verweisen auf `docs/konzept-v3.md`, „Roadmap" auf `docs/roadmap.md`.

- **Datenbank:** PostgreSQL ist die einzige unterstützte Datenbank (3.4). Kein H2, keine eingebettete Ersatzdatenbank, auch nicht in Tests. SQL darf PostgreSQL-Eigenheiten nutzen: JSONB, `ltree`, `SKIP LOCKED`, Advisory Locks.
- **Modulgrenzen:** Fachmodule sind `identity`, `project`, `workitem`, `workflow`, `planning`, `agile`, `query`, `notification`, `plugin-host`, `attachment` (3.1). Stufe 0 legt nur `identity`, `project`, `workitem`, `workflow`, `planning`, `agile` und `query` an. Ein Modul greift auf ein anderes nur über dessen Wurzelpaket zu, nie auf `internal`. Der Build bricht bei einer Verletzung (Roadmap, Abnahmekriterium 1).
- **Tabellenbesitz:** Jedes Modul besitzt eigene Tabellen. Kein Modul schreibt in Tabellen eines anderen (3.2). Das Arbeitspaket ist auf `work_item` (`workitem`), `work_item_workflow` (`workflow`), `work_item_schedule` (`planning`) und `work_item_agile` (`agile`) geteilt. Jede Teiltabelle trägt eine eigene Spalte `revision`. Der Build bricht bei einer Verletzung.
- **Lesen über Modulgrenzen:** nur über versionierte Leseviews `v_<modul>_<name>_v<n>`. Nur `query` verbindet Views mehrerer Module (3.2). Fremdschlüssel über Modulgrenzen sind erlaubt, aber nur mit `ON DELETE RESTRICT`.
- **Rechteprüfung:** Berechtigungen und Sichtbarkeit werden in SQL angewendet, vor Sortierung, Paginierung und Aggregation (3.2, 9, 12). Keine Nachfilterung in Kotlin. Die Spalte heißt `security_level_id`. Ein Kind ist nie restriktiver als sein Elternteil (4.1, 9).
- **Geschützte Felder:** `status_id`, `process_instance_id`, `definition_version_id`, `security_level_id`, `project_id`, `type_id` (5.2). `status_id` schreibt nur der `StatusProjector`.
- **Transition und Planung:** Eine Status-Transition nimmt nie eine Planungssperre und schreibt nie in `work_item_schedule` (3.3).
- **Engine:** Flowable läuft eingebettet, nur die Process Engine, mit History-Level `none` (4.4). Kein Flowable-REST, kein IDM, kein Modeler (3.4). Höchstens eine Execution und ein Task je offenem Ticket, keine Identity-Links, keine Prozessvariablen für Ticket-Daten (5.5). Das Engine-Schema migriert die Engine selbst beim Start; Flyway migriert nur ProTrack-Tabellen (3.4).
- **Zeit:** Dauer, Versatz und Aufwand stehen intern in Minuten als ganze Zahl, Termine als Zeitstempel (`timestamptz`, `Instant`). In Stufe 0 rechnet nur der Projektkalender; jedes Projekt hat eine Zeitzone (6.1).
- **Keine festen Texte im Code:** Die Oberfläche zeigt nur Texte aus dem Übersetzungskatalog; erste Sprache ist Deutsch (14). Der Server liefert Schlüssel und Parameter, keine Sätze. Fehlermeldungen in Ausnahmen und Logs sind englisch und für Entwickler, sie erreichen keinen Benutzer.
- **Lizenz:** Kern unter AGPL-3.0 (13). Im Wurzelverzeichnis liegt `LICENSE` mit dem unveränderten Text. Als SPDX-Kennung in `package.json` steht `AGPL-3.0-only`; das ist eine Annahme dieses Plans und steht in ADR 0001 zur Bestätigung. Neue Abhängigkeiten nur mit Lizenz Apache-2.0, MIT oder BSD. **Befund Welle 1 (Fremdprüfung, Kleinfrage 4):** Diese Regel ist mit dem festgelegten Stack schon verletzt. Der Laufzeit-Klassenpfad von Spring Boot enthält Logback (EPL-2.0 oder LGPL-2.1, LGPL-2.1 gewählt), EDL-1.0 und EPL-2.0 mit Classpath-Ausnahme; JUnit 6 (EPL-2.0) ist eine direkte Testabhängigkeit (`THIRD-PARTY-NOTICES.md`). **Vorschlag, Entscheidung des Auftraggebers:** Die Regel gilt nur für direkte Laufzeitabhängigkeiten. Transitive Abhängigkeiten und Testabhängigkeiten sind zulässig, wenn ihre Lizenz mit AGPL-3.0 verträglich ist und sie in `THIRD-PARTY-NOTICES.md` stehen. Bis zur Entscheidung gilt der Satz oben. bpmn-js wird in Stufe 0 nicht eingebaut.
- **Testregeln (14):** Unit-Tests ohne Spring-Kontext und ohne Datenbank. Modul-Integrationstests gegen echte PostgreSQL über Testcontainers, markiert mit `@Tag("integration")`. Ende-zu-Ende und Messungen der Oberfläche mit Playwright. Property-Tests für den Rechenkern (keine Zyklen, Vorgänger vor Nachfolger, Idempotenz). Testfälle je abgelehnter Ausdrucksform. Tests der Status-Invariante unter Nebenläufigkeit. Der Vergleich mit Referenzplänen aus MS Project und Pfadtests je Vorlage gehören nicht zu Stufe 0.
- **Testdoubles:** Stufe 0 nutzt keine Mock-Bibliothek. Wo ein Double nötig ist, wird es als kleine Klasse im Test geschrieben.
- **TDD:** Kein Produktivcode ohne vorher roten Test. Jede Aufgabe läuft in dieser Folge: fehlschlagenden Test schreiben, ausführen und die erwartete Fehlermeldung sehen, kleinste Umsetzung, Test grün, Commit. Für Messungen und Spikes gilt: zuerst die Schwelle als ausführbare Prüfung oder als datiertes ADR, dann die Messung. Ein Test, der beim ersten Lauf zwangsläufig grün wäre, entsteht vor dem Artefakt, das er prüft. Wo das nicht geht (Prüftests eines Gerüsts oder einer fremden Bibliothek), heißt der Schritt „Prüftest, erwartet grün" und erhält eine Gegenprobe mit Rücknahme, die ihn einmal rot zeigt.
- **Arbeitsregeln (15.1):** Jede Änderung prüft ein Mensch. Entscheidungen stehen als ADR in `docs/adr/`. Sicherheitskritische Teile in Stufe 0 sind der Ausdrucksprüfer, der `StatusProjector` und die Rechteprüfung in SQL; sie erhalten eigene Angriffstests und eine ausdrücklich vermerkte menschliche Prüfung vor dem Merge. Der Vermerk ist eine Zeile in `docs/nachweise/sicherheitspruefungen.md` mit den Spalten `| Teil | Commit | Prüfer | Datum | Ergebnis |`; die Datei besteht seit Aufgabe 27 (Commit `8bc0f3f`, Zeile „Ausdrucksprüfer"), weil Aufgabe 27 vor Aufgabe 8 lief; spätere Aufgaben ergänzen nur ihre Zeile. Die Aufgaben 8, 10 und 19 setzen zusätzlich den Commit-Trailer `Reviewed-by:`. Eine Aufgabe mit Vermerk wird erst in `main` übernommen, wenn Prüfer und Datum eingetragen sind.
- **Testläufe:** Einzelne schnelle Tests laufen lokal, zum Beispiel `./gradlew :app:test --tests "org.protrack.planning.core.WorkCalendarTest"` oder `pnpm --dir web exec vitest run src/i18n/i18n.test.ts`. Ganze Suiten, alles mit Testcontainers, Playwright und jede Messung laufen auf dem Rechner `testbox` über das Schlangenwerkzeug `tb-run`, nie direkt. Ablauf: `rsync -a --delete --exclude node_modules --exclude build --exclude .gradle --exclude dist --exclude .mcp.json --exclude .pindex --exclude .claude/settings.local.json ./ testbox:work/protrack/`, dann `ssh testbox "tb-run 'protrack:<was>' -- bash -lc 'cd ~/work/protrack && <befehl>'"`. Aufgaben nennen nur `<befehl>`. Ist `hostname` gleich `testbox`, läuft der Befehl dort mit `tb-run` ohne `ssh`.
- **ci.sh:** `./ci.sh` ist der einzige Einstieg für vollständige Läufe und wird von der lokalen CI `tb-ci` aufgerufen. Unterbefehle: `./ci.sh` (alles außer Messungen), `./ci.sh fast` (nur Unit-Tests und Lint), `./ci.sh versions` (Versionsbericht), `./ci.sh perf-smoke` (Messkette mit Datensatz `ci-small`). Nur Aufgabe 6 ändert `ci.sh`; die anderen Gruppen hängen sich über `./gradlew check` und über das Skript `ci` in `web/package.json` ein.
- **Werkzeuge auf den Rechnern:** Temurin 25 und Node 26.14.0 mit pnpm 12.26.0 müssen auf dem Entwicklerrechner und auf `testbox` installiert sein. Auf `testbox` ist außerdem `sudo` ohne Passwort nötig, weil das Messskript den Seitencache leert. Aufgabe 1 prüft das als ersten Schritt (`java -version`, `node --version`, `pnpm --version`, `docker version`; auf `testbox` zusätzlich `sudo -n true` mit Exit-Code 0). Gradle lädt kein JDK nach.
- **Commit-Form:** Conventional Commits, `<typ>(<bereich>): <Zusammenfassung im Imperativ, deutsch>`. Typen: `feat`, `fix`, `test`, `build`, `docs`, `perf`, `refactor`, `chore`. Bereiche: Modulname, `build`, `perf`, `web`, `adr`. Ein Commit je grünem Testzyklus, mit den konkret genannten Dateien (`git add <pfad>…`, nie `git add -A`). Ein Commit-Schritt darf dafür auf die Liste „Dateien" seiner Aufgabe verweisen oder Dateinamen nennen, die dort mit vollem Pfad stehen; Klammer-Schreibweise der Shell (`{a,b}`) ist erlaubt, Platzhalter wie `*` sind es nicht. Zweig `main`; Aufgabe 1 legt das Repository mit `git init -b main` an.
- **Messregel 1 (Roadmap):** Erst die Basismessung (S0-4), dann Schwellen und Budgets als ADR (S0-5), danach die Vergleichsmessung (S0-6b). Der Spike S0-6a darf vorher beginnen. Kein Schwellenwert wird nach der Vergleichsmessung geändert.
- **Messregel 2:** Gemessen wird auf Hardware der Größenstufen S und M, jeweils mehrfach, kalt und warm. Festlegung dieses Plans: je Kombination 3 Läufe. Profil S: PostgreSQL-Container mit `--cpus=1 --memory=2g`, Mess-JVM mit `-XX:ActiveProcessorCount=1 -Xmx1536m` (zusammen 2 vCPU, 4 GB nach 11.1). Profil M: PostgreSQL mit `--cpus=2 --memory=5g`, Mess-JVM mit `-XX:ActiveProcessorCount=2 -Xmx3g` (zusammen 4 vCPU, 8 GB). Kalt heißt: PostgreSQL-Container neu gestartet, Seitencache des Betriebssystems geleert, neue JVM. Warm heißt: nach 120 Sekunden Vorlauf derselben Last.
- **Messregel 3:** Datengenerator, Skripte und Rohergebnisse liegen versioniert im Repository unter `perf/`. Rohergebnisse werden nie überschrieben und nie von Hand bearbeitet.
- **Grenzen der Messung:** Alle Messungen stammen von einem Rechner. Die Profile S und M sind Container- und JVM-Grenzen auf diesem Rechner, keine getrennte Hardware. ADR 0002, 0003, 0004 und 0006, der Nachweisbericht und die Kalibrierung tragen dazu denselben Absatz (Wortlaut im Abschnitt „ADR").
- **Betriebsgrenze für Datenerzeugung:** Jeder Lauf, der einen Datensatz `arch-1m` erzeugt, läuft unter `timeout 12h` (Entscheidung dieses Plans). Vorher wird die Dauer aus der Rate eines `ci-small`-Laufs auf dem Probe-Datenträger `protrack-perf-probe` hochgerechnet und ins Protokoll geschrieben. Liegt die Hochrechnung über 12 Stunden oder greift die Grenze: Datenträger behalten, nicht nachhelfen, Befund an den Auftraggeber. Die Erzeugungsdauer ist kein Kriterium für ein Gate.
- **Messregel 4:** Die Budgets in S0-5 richten sich nach dem, was für die Bedienung annehmbar ist, nicht nach den Messwerten. G3 prüft die Messwerte aus S0-4, S0-6b und S0-8 gegen diese Budgets.
- **Abbruchregeln (Roadmap):** S0-1 scheitert: Stopp, der Stack ist eine Entscheidung des Auftraggebers. S0-7 findet eine Umgehung, die sich nicht schließen lässt: Stopp und Vorlage beim Auftraggeber. S0-9 scheitert: andere Bibliothek hinter demselben Adapter, Zeitbox eine Woche.
- **Umfang:** Stufe 0 liefert keine REST-API, keine Anmeldung, keine Outbox, keinen `TransitionCatalog` aus BPMN-Analyse, keine Container-Hochrechnung und keinen bpmn-js-Einbau. Ebenfalls nicht in Stufe 0: die Erreichbarkeitsprüfung des Workflow-Modells (5.6, S1-3), der Probelauf der Migration (S1-4), der Rückwechsel von einem Workflow mit Timer auf einen einfachen, Kalenderausnahmen und Fenster in der Umstellungsstunde (S2-1), manueller Planungsmodus und negativer Versatz (S2-1, S3-1), die Prüfung fester Texte in Objektliteralen (S1-6a). Was hier nicht als Aufgabe steht, wird nicht gebaut. Entfällt ein Stück aus einer Aufgabe, steht an ihrem Ende eine Zeile „Nicht in Stufe 0: … (Stufe, Paket)".
- **Ist-Aufwand (Roadmap, Abschnitt 2):** Die erste Kalibrierung vergleicht nach Stufe 0 den Ist-Aufwand mit der Schätzung und ist Grundlage für G5. Aufgabe 1 legt dafür `docs/nachweise/stufe-0-ist-aufwand.md` mit der Kopfzeile `| Aufgabe | Paket | Personentage | Abgeschlossen am |` an. Jede Aufgabe trägt mit ihrem letzten Commit ihre Zeile ein. Wartezeiten auf Prüfer und Messläufe zählen nicht als Aufwand. Aufgabe 40 rechnet daraus die Kalibrierung und die Vorlage zu G5. **Stand Welle 1:** Die Zeilen enthalten als Personentage die Laufzeit des KI-Agenten in Stunden geteilt durch 8 (je 0,01 bis 0,03). Der Prüfaufwand des Menschen fehlt noch; laut Fußnote der Datei wird er getrennt nachgetragen, wo und wie, regelt der Plan bisher nicht. So ist die Zahl nicht mit der Schätzung der Roadmap vergleichbar, die die menschliche Prüfung jeder Änderung ohne Beschleunigung mitrechnet (Roadmap, Abschnitt 2, Annahme zur KI-Unterstützung). Mit der Rechenregel aus Aufgabe 40 ergäbe sich ein `r` nahe null, und die unteren Grenzen der Stufen 1 bis 4 fielen fast auf null. **Vorschlag, Entscheidung des Auftraggebers:** Der Prüfer trägt seinen Aufwand je Aufgabe in Personentagen ein, entweder (a) in einer zweiten Wertspalte `Prüfung Mensch (Personentage)` dieser Datei (dann ändern sich die Kopfzeile, der Test `effort log has the fixed header` aus Aufgabe 1 und die Zeilenform in den Aufgaben) oder (b) in einer eigenen Datei `docs/nachweise/stufe-0-pruefaufwand.md` mit `| Aufgabe | Personentage | Datum |` (die Kopfzeile hier bleibt). Aufgabe 40 weist Agentenlaufzeit und Prüfaufwand je Paket getrennt aus und rechnet `r` mit ihrer Summe, sofern der Auftraggeber vor Aufgabe 40 nichts anderes festlegt.

## Entscheidungen des Auftraggebers vor Beginn

Der Plan kann diese Punkte nicht selbst entscheiden. Aufgabe 1 legt `docs/vorlagen/entscheidungen-vor-beginn.md` mit dieser Tabelle und den leeren Spalten „Antwort", „Datum", „Name" an. Die Felder füllt der Auftraggeber; ein KI-Agent füllt sie nicht. Eine Aufgabe, die an einer offenen Zeile hängt, beginnt nicht. E1 liegt vor Aufgabe 1 schriftlich vor und wird danach in die Datei übertragen.

| Nr. | Entscheidung | Vorschlag des Plans | Sperrt |
|---|---|---|---|
| E1 | Besetzung von Stufe 0 und wer prüft (Roadmap, Abschnitt 9) | höchstens drei Personen | Aufgabe 1 |
| E2 | Zählweise von Bedingung (3) aus 5.5 und damit der voraussichtliche Ausgang von G1 (Vorlage unten) | Antwort (b) oder (c) | Annahme von ADR 0002 (Aufgabe 15) |
| E3 | Reihenfolge von Budget und Messung: Basismessung, dann ADR, Budgets nach Bedienung und nicht nach Messwert (Roadmap, Abschnitt 9; Messregel 4) | wie Roadmap | Aufgabe 15 |
| E4 | Budgetzahlen und Schwellen zu (1) und (2) in ADR 0002 | Zahlen aus Aufgabe 15 | Annahme von ADR 0002; Aufgaben 16 und 31 |
| E5 | Schwellen für „bedienbar" in ADR 0005 | Zahlen aus Aufgabe 35 | Aufgabe 37 |
| E6 | Abweichungen von der neuesten Version, darunter TypeScript 6.0.3 statt 7.0.2 und Kotlin 2.4.21 statt 2.5.0 | Tabelle „Bewusste Abweichungen" | Annahme von ADR 0001 (Aufgabe 3); Aufgabe 7 |
| E7 | SPDX-Kennung `AGPL-3.0-only`; `JdbcClient` statt jOOQ; i18next | wie Plan | Annahme von ADR 0001 |
| E8 | Auftraggeber und prüfende Stelle der Lizenzprüfung bpmn-js | – | Aufgabe 39, Schritt „Beauftragen" |
| E9 | Dürfen Aufgaben beginnen, bevor das Vorgängerpaket der Roadmap abgeschlossen ist? Betroffen: 28 bis 30 vor ADR 0002 (S0-8 nach S0-5); 11 vor Aufgabe 10 (S0-4 nach S0-2); 18, 25 und 32 vor Aufgabe 6 (S0-6a, S0-7, S0-3 nach S0-1) | ja; jede dieser Aufgaben hängt technisch nur an den Aufgaben ihrer Zeile in der Aufgabenübersicht | nichts; ohne Zusage beginnen 28 bis 30 erst nach Aufgabe 15, 11 erst nach Aufgabe 10 und 18, 25, 32 erst nach Aufgabe 6 |
| E10 | Braucht 1.0 Verknüpfungen (`and`, `or`, `not`) in Bedingungen? Die Positivliste in 5.2 nennt sie nicht. | Stufe 0 lehnt sie ab | nichts in Stufe 0; S1-3 |

ADR 0001, 0002, 0003 und 0005 nimmt der Auftraggeber an oder eine Person, die er in E1 dafür benennt; ihr Name steht in „Geprüft von".

**Stand am 2026-12-06 (nach Welle 1), Abweichung vom Plan:** In `docs/vorlagen/entscheidungen-vor-beginn.md` sind alle Antwortfelder leer. Mündlich zugesagt hat der Auftraggeber E1 (ein KI-Agent baut, ein Mensch prüft), E2 mit Antwort (b), E6 und E7 wie Plan und E9 mit „ja". Offen sind E3, E4, E5, E8 und E10. Eine mündliche Zusage ersetzt den Eintrag nicht; als Beleg gilt sie erst, wenn der Auftraggeber sie selbst einträgt. Ein KI-Agent trägt sie nicht ein. Auf die mündlichen Zusagen hin ist Aufgabe 1 gelaufen, obwohl E1 vorher schriftlich vorliegen sollte, und nach E9 liefen die Aufgaben 28 bis 30 vor Aufgabe 15, Aufgabe 11 vor Aufgabe 10 und die Aufgaben 18, 25 und 32 vor Aufgabe 6. Das weicht von der Regel oben ab („Eine Aufgabe, die an einer offenen Zeile hängt, beginnt nicht"). E8 sperrt weiter Aufgabe 39, Schritt 6. ADR 0001 und ADR 0005 stehen auf „vorgeschlagen"; bis zu ihrer Annahme beginnen Aufgabe 7 (E6) und Aufgabe 37 (E5) nicht.

### Vorlage zu E2: Bedingung (3) der Regel aus Konzept 5.5

Aufgabe 1 legt diesen Text unverändert als `docs/vorlagen/g1-bedingung-3.md` an. Die Antwort steht dort und in ADR 0002.

> **Sachverhalt.** Variante A gilt nach 5.5 nur, wenn auch Bedingung (3) erfüllt ist: „der Migrationsauftrag für einfache Workflows [kennt] in A nicht mehr Fehlerfälle als in B". Anders als (1) und (2) ist (3) keine Messgröße. Der Plan zählt als Fehlerfall jeden unterscheidbaren Auslöser, der den Auftrag für ein Ticket scheitern oder blockieren lässt, belegt durch einen Test; einfache Workflows sind nach 5.5 solche ohne Timer und ohne asynchrone Aktion. Gemeinsam sind vier Fälle: Status fehlt im Ziel; Zuordnung zeigt auf fehlenden Status; Ticket wird während des Laufs geändert; Ziel gehört zu einer anderen Definition. Nur A hat einen fünften: Die Zeile verweist auf eine Instanz, die in der Engine fehlt. B hat bei einfachen Workflows keine Instanz und damit keinen eigenen Fall. Stand: A = 5, B = 4.
>
> **Folge.** Nach dieser Zählung ist (3) verletzt, und G1 lautet Variante B, gleich wie die Messung ausfällt. Das Ergebnis hängt an einem einzigen Fall. Die Regel selbst ändert der Plan nicht.
>
> **In jedem Fall.** Beide Varianten werden gebaut und bei 1 Mio. offenen Tickets vollständig gemessen (Roadmap S0-6a, S0-6b). ADR 0003 nennt alle drei Bedingungen mit Wert.
>
> **Zu entscheiden, vor der Annahme von ADR 0002:**
> (a) Die Zählung des Plans gilt. G1 lautet voraussichtlich B; die Messung belegt (1) und (2) und liefert die Werte für G3.
> (b) Gezählt werden die Ergebnisse, die der Betreiber unterscheidet (Blockerarten nach 5.8 und Fehler am einzelnen Ticket). Dann steht es bei einfachen Workflows gleich, (3) ist erfüllt, und die Messung von (1) und (2) entscheidet G1.
> (c) Der Auftraggeber fasst (3) im Konzept neu oder streicht sie. Das ist eine Änderung des abgeschlossenen Konzepts und braucht eine neue Konzeptfassung vor ADR 0002.
>
> **Empfehlung des Auftragnehmers:** (b) oder (c). Bei (a) entscheidet eine Zählung am Schreibtisch, was das Konzept durch Messung entscheiden will, und der Aufwand für Variante A dient nur noch dem Beleg. Wer A grundsätzlich ausschließen will, sollte das mit (a) ausdrücklich tun.
>
> **Antwort:** ( ) a  ( ) b  ( ) c – Datum, Name.

Ergibt Aufgabe 23 eine andere Zählung als A = 5, B = 4, wird die Vorlage berichtigt und neu vorgelegt, bevor ADR 0002 angenommen wird. Bei Antwort (c) ruht Aufgabe 15, bis die neue Konzeptfassung vorliegt.

## Versionen

Die Spalte „Festgelegt" ist verbindlich. Die Spalte „Neueste" nennt den Stand der Registry am 2026-12-04; `=` heißt: festgelegt ist die neueste Version. Steht dort eine andere Zahl, ist die Zeile eine Abweichung und steht mit Grund im Abschnitt „Bewusste Abweichungen von der neuesten Version". „BOM (x)" heißt: Die Bibliothek trägt im Katalog keine Versionsnummer, das Spring-Boot-BOM 4.2.0 legt x fest. Für BOM-Einträge mit „nicht einzeln geprüft" wurde die neueste Version nicht abgerufen; der Versionsbericht aus Aufgabe 6 weist sie aus. Ausnahme Kotlin: Die Bibliotheken kommen aus dem BOM, die Plugin-Version steht im Katalog.

**Regel:** Vor Beginn jeder Stufe und bei jedem Abhängigkeits-Update werden alle Versionen erneut gegen die Registries geprüft. Aufgabe 6 richtet dafür `./ci.sh versions` ein: `tools/version-report.sh` liest `gradle/libs.versions.toml`, löst für Einträge ohne Katalogversion die tatsächliche Version aus `./gradlew :app:dependencies --configuration runtimeClasspath` beziehungsweise `testRuntimeClasspath` auf (ebenso aus `:perf:dependencies`, sobald `perf/build.gradle.kts` existiert, weil `jackson-module-kotlin` nur dort hängt), stellt jede Version der neuesten aus `maven-metadata.xml` (Maven Central, Gradle Plugin Portal) gegenüber und schreibt `build/reports/versions/gradle.md`; `pnpm --dir web outdated --format json` schreibt `build/reports/versions/web.json`. Der Lauf ist ein Bericht und bricht den Build nicht. Ein Gradle-Plugin für die Versionsprüfung wird nicht eingeführt.

### Server und Build

| Bibliothek | Koordinate | Festgelegt | Neueste | Hinweis |
|---|---|---|---|---|
| JDK | Eclipse Temurin 25 | 25 | = | Aktuelles LTS. Flowable 8.0.0 hat Bytecode-Ziel 17; der Lauf auf JDK 25 ist nicht belegt, Gegenstand von Aufgabe 3. |
| Kotlin | `org.jetbrains.kotlin.jvm`, `org.jetbrains.kotlin.plugin.spring` | 2.4.21 | 2.5.0 | Eigener Katalogeintrag, weil `platform()` keine Gradle-Plugins versioniert. Der Wert muss gleich `kotlin.version` des Spring-Boot-BOM sein (4.2.0: 2.4.21, importiert `kotlin-bom`), damit Compiler, stdlib und kotlin-reflect dieselbe Version haben. Compiler-Flag `-Xannotation-default-target=param-property`. Vorschlag, Entscheidung des Auftraggebers: das Flag entfernen. Laut Fremdprüfung Welle 1 (Kleinfrage 1) ist es ab Kotlin 2.4 ohnehin Standard; am Compiler ist das noch nicht nachgeprüft. Bis zur Entscheidung bleibt es in `build.gradle.kts`. |
| Gradle | Wrapper, `gradle-9.9.3-bin.zip` | 9.9.3 | = | `distributionSha256Sum=4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b`. |
| Spring Boot | `org.springframework.boot` (Plugin), `org.springframework.boot:spring-boot-dependencies` (BOM über `platform()`) | 4.2.0 | = | Kein `io.spring.dependency-management`. Bringt Framework 7.1.0, Jackson 3.1.8, JUnit 6.1.3, Flyway 12.11.0. |
| Spring Modulith | `org.springframework.modulith:spring-modulith-bom` | 2.2.0 | = | Gegen Boot 4.2.0 gebaut. Bei Rückfall auf Boot 4.1.3 gilt 2.1.3. |
| Flowable | `org.flowable:flowable-bom`, `org.flowable:flowable-spring-boot-starter-process` | 8.0.0 | = | Gegen Boot 4.0.2, Framework 7.0.3, Jackson 3.0.1 gebaut. Mit Boot 4.2.0 nicht belegt, Gegenstand von Aufgabe 3. |
| PostgreSQL-Server | Docker-Image `postgres:18.7` | 18.7 | 19.0 | Siehe Abweichungen. |
| PostgreSQL-JDBC | `org.postgresql:postgresql` | BOM (42.7.14) | 42.7.15 | Ohne eigene Version. Siehe Abweichungen. |
| Flyway | `org.springframework.boot:spring-boot-starter-flyway`, `org.flywaydb:flyway-database-postgresql` | BOM (12.11.0) | 13.13.0 | `flyway-core` allein genügt in Boot 4 nicht. Siehe Abweichungen. |
| Datenzugriff | `org.springframework.boot:spring-boot-starter-jdbc` (`JdbcClient`) | BOM (Framework 7.1.0) | nicht einzeln geprüft | Entscheidung dieses Plans: `JdbcClient`, kein jOOQ. Grund: Stufe 0 braucht handgeschriebenes SQL über Views und keinen Codegenerator im Build. ADR 0001 hält das fest. |
| JUnit | `org.springframework.boot:spring-boot-starter-test`, `org.junit.platform:junit-platform-launcher` | BOM (6.1.3) | nicht einzeln geprüft | Nur Jupiter-API von JUnit 6. Kein Vintage. Für JDBC- und Flyway-Tests kommen `spring-boot-starter-jdbc-test` und `spring-boot-starter-flyway-test` dazu, beide ohne Versionsnummer. |
| AssertJ | `org.assertj:assertj-core` | BOM (3.27.7) | nicht einzeln geprüft | Kommt über `spring-boot-starter-test`. |
| Testcontainers | `org.testcontainers:testcontainers-postgresql`, `org.testcontainers:testcontainers-junit-jupiter`, `org.springframework.boot:spring-boot-testcontainers` | BOM (2.0.5) | nicht einzeln geprüft | Koordinaten der Version 2. Die alten Koordinaten `org.testcontainers:postgresql` und `:junit-jupiter` enden bei 1.21.4 und sind verboten. Klasse `org.testcontainers.postgresql.PostgreSQLContainer` (ohne Typparameter); die veraltete generische Klasse in `org.testcontainers.containers` ist verboten. Anbindung über `@ServiceConnection`. |
| ArchUnit | `com.tngtech.archunit:archunit` | 1.5.1 | = | Dieselbe Version, die Spring Modulith 2.2.0 mitbringt. Regeln laufen als gewöhnliche Jupiter-Tests mit `ClassFileImporter`. `archunit-junit5` und `@AnalyzeClasses` werden nicht benutzt. |
| Kotest Property | `io.kotest:kotest-property` | 6.2.7 | = | Reine Bibliothek ohne eigene Engine, in Jupiter-Tests über `checkAll` in `runBlocking`. jqwik wird nicht benutzt. Verträglichkeit mit Kotlin 2.4.21 prüft Aufgabe 1 durch einen Kompiliertest. |
| Kotlin Coroutines | `org.jetbrains.kotlinx:kotlinx-coroutines-core` | BOM (1.11.0) | nicht einzeln geprüft | Nur im Test, für `runBlocking` um Kotest-Property. |
| Jackson | `tools.jackson.module:jackson-module-kotlin` | BOM (3.1.8) | 3.3.0 | Jackson 3 mit Gruppe `tools.jackson`. Nur im Modul `perf` für Messdateien. Die Jackson-2-Pakete `com.fasterxml.jackson.databind` sind verboten. Siehe Abweichungen. |
| ktlint | Plugin `org.jlleitschuh.gradle.ktlint`, Werkzeug `com.pinterest.ktlint:ktlint-cli` | Plugin 14.2.0, ktlint 1.8.0 | = | Syntax von Kotlin 2.4 ist nicht belegt. Scheitert `ktlintCheck` in Aufgabe 1 an gültigem Code, wird das Plugin entfernt und ADR 0001 vermerkt es. detekt wird nicht benutzt. |

Nicht verwendet in Stufe 0, obwohl im Stack des Konzepts: OpenTelemetry und Micrometer, jOOQ, MockK, JMH (die Messläufe schreiben das eigene Ergebnisformat), k6 und Gatling (Stufe 0 hat keine HTTP-Schnittstelle; der Lasttreiber ist Kotlin im Modul `perf`).

### Oberfläche

| Bibliothek | Koordinate | Festgelegt | Neueste | Hinweis |
|---|---|---|---|---|
| Node.js | `node` | 26.14.0 | = | Active LTS. Steht in `web/.nvmrc` und in `engines`. |
| pnpm | `pnpm` | 12.26.0 | = | Steht im Feld `packageManager`. npm wird nicht benutzt. |
| TypeScript | `typescript` | 6.0.3 | 7.0.2 | Siehe Abweichungen. |
| React | `react`, `react-dom` | 19.3.1 | = | Typen: `@types/react` 19.3.3, `@types/react-dom` 19.3.0. |
| Vite | `vite` | 8.4.1 | = | Zwei Tage alt, laut Registry stabil. |
| Vite-React-Plugin | `@vitejs/plugin-react` | 6.3.1 | = | Ohne Babel und ohne React Compiler. |
| i18next | `i18next`, `react-i18next` | 27.2.10, 18.0.3 | = | Entscheidung dieses Plans für das Übersetzungsgerüst; das Konzept legt keine Bibliothek fest. |
| SVAR React Gantt | `@svar-ui/react-gantt` | 2.8.4 | = | MIT-Kern, `peerDependencies` `react >=18`, `react-dom >=18`. Das alte Paket `wx-react-gantt` (GPLv3, abgekündigt) ist verboten. Ob der MIT-Kern reicht, klärt der Spike S0-9. |
| Vitest | `vitest` | 5.1.2 | = | |
| Testing Library | `@testing-library/react`, `@testing-library/dom`, `@testing-library/user-event`, `@testing-library/jest-dom` | 16.3.3, 10.4.2, 14.6.14, 8.0.0 | = | `jest-dom` 8 verlangt Vitest 5. |
| jsdom | `jsdom` | 31.0.1 | = | happy-dom wird nicht benutzt. |
| Playwright | `@playwright/test` | 1.65.2 | = | Nur Chromium in Stufe 0. |
| ESLint | `eslint`, `@eslint/js`, `typescript-eslint`, `eslint-plugin-react-hooks`, `globals` | 10.16.0, 10.0.1, 8.74.0, 7.1.1, 17.15.0 | = | Nur Flat Config (`eslint.config.js`). |
| Prettier | `prettier` | 3.10.2 | = | |

Nicht verwendet in Stufe 0: TanStack Query, React Router und MSW (Stufe 0 ruft keinen Server auf und hat eine einzige Seite), bpmn-js (Stufe 4; neueste Version 18.33.1, Stufe 0 erstellt nur den Prüfauftrag).

### Bewusste Abweichungen von der neuesten Version

Stand 2026-12-04. Jede Zeile ist eine Ausnahme von der Vorgabe „nur aktuelle Bibliotheken" und braucht die Zustimmung des Auftraggebers. ADR 0001 übernimmt die Tabelle wörtlich und ergänzt die Ergebnisse der Gegenproben; der Auftraggeber nimmt ADR 0001 an. Ohne seine Entscheidung bleibt die festgelegte Version.

| Bibliothek | Festgelegt | Neueste | Grund | Gegenprobe |
|---|---|---|---|---|
| Kotlin (Plugin und Bibliotheken) | 2.4.21 | 2.5.0 | Das Spring-Boot-BOM 4.2.0 legt stdlib und kotlin-reflect auf 2.4.21 fest; das Plugin muss gleichziehen. 2.5.0 ist vom 2026-12-02. Die Gegenprobe Lauf 1 vom 2026-12-06 war mit Boot 4.2.0, ktlint 1.8.0 und Kotest 6.2.7 grün (ADR 0001, Belege). Für 2.4.21 spricht damit nur noch die Treue zum BOM. Ob 2.5.0 übernommen wird, entscheidet der Auftraggeber (E6). | Aufgabe 3, Schritt „Gegenprobe neueste Versionen", Lauf 1 |
| PostgreSQL-Image | 18.7 | 19.0 | 19.0 ist vom 2026-11-26, ohne Minor-Release und jünger als Flowable 8.0.0 und Flyway 12.11.0. | Aufgabe 3, derselbe Schritt, Lauf 2 |
| `org.postgresql:postgresql` | 42.7.14 (BOM) | 42.7.15 | Der Plan überschreibt keine Version des BOM; die geprüfte Kombination ist die des BOM. | Aufgabe 3, derselbe Schritt, Lauf 3 |
| Flyway | 12.11.0 (BOM) | 13.13.0 | Hauptversionssprung gegen das BOM; die Flyway-Anbindung von Boot 4.2.0 ist gegen 12 gebaut. | keine in Stufe 0; erneute Prüfung vor Stufe 1 |
| `jackson-module-kotlin` | 3.1.8 (BOM) | 3.3.0 | Boot 4.2.0 ist gegen Jackson 3.1 gebaut, Flowable 8.0.0 gegen 3.0. | keine in Stufe 0; erneute Prüfung vor Stufe 1 |
| TypeScript | 6.0.3 | 7.0.2 | `typescript-eslint` 8.74.0 erlaubt als Peer nur `>=4.8.4 <6.1.0`. | Aufgabe 32, Schritt 13 (`check-peers.sh` mit 7.0.2 endet mit der Peer-Meldung) |
| `eslint-plugin-jsx-a11y` | nicht eingebaut | 6.10.2 | Lässt ESLint 10 nicht zu. | keine; erneute Prüfung vor Stufe 1 |

### Offene Verträglichkeitsfragen

Keine dieser Fragen ist durch eine Installation oder einen Build belegt. Aufgabe 3 (S0-1) beantwortet die ersten vier durch einen ausführbaren Rauchtest und hält das Ergebnis in ADR 0001 fest.

1. **Flowable 8.0.0 mit Spring Boot 4.2.0.** Flowable 8.0.0 ist gegen Boot 4.0.2 gebaut. Reihenfolge der Versuche: (a) Boot 4.2.0 mit Modulith 2.2.0; (b) Boot 4.1.3 mit Modulith 2.1.3. Trägt keine der beiden, gilt die Abbruchregel: Stopp, Vorlage beim Auftraggeber. Eine Linie 4.0.x wird nicht versucht, weil ihre Pflege nicht belegt ist.
2. **Flowable 8.0.0 auf JDK 25.** Trägt es nicht, gilt dieselbe Abbruchregel. Ein Rückfall auf JDK 21 ist eine Entscheidung des Auftraggebers.
3. **Flowable 8.0.0 und Flyway 12.11.0 mit PostgreSQL 18.7,** und das Zusammenspiel beim Start: Flyway zuerst, dann die Schema-Migration der Engine, beides auf leerer Datenbank und beim zweiten Start.
4. **Kotlin 2.4.21 mit Gradle 9.9.3, ktlint 1.8.0 und Kotest 6.2.7.**
5. **TypeScript 6.0.3 mit allen Paketen der `package.json`.** Aufgabe 32 belegt das durch `pnpm install --frozen-lockfile` ohne Peer-Warnung und einen grünen Build.
6. **SVAR React Gantt 2.8.4 mit React 19.3.1 und Umfang des MIT-Kerns.** Gegenstand des Spikes S0-9 (Aufgaben 36 bis 38).

Angaben zu Programmierschnittstellen fremder Bibliotheken (Flowable, Spring Modulith, SVAR, Testcontainers) gelten in diesem Plan nur dann als Tatsache, wenn die Fundstelle im Quelltext oder in den Typdateien der festgelegten Version genannt ist. Jede andere Annahme prüft die Aufgabe als ersten Schritt an dieser Version und trägt die Signatur ein: in die Tabelle dieses Schritts in der Plandatei unter `docs/superpowers/plans/` (Spalte „Fundstelle" beziehungsweise „Belegt"). Die Plandatei gehört dann in den Commit der Aufgabe; andere Stellen des Plans ändert dabei niemand.

### gradle/libs.versions.toml

```toml
[versions]
jdk = "25"
kotlin = "2.4.21"
spring-boot = "4.2.0"
spring-modulith = "2.2.0"
flowable = "8.0.0"
archunit = "1.5.1"
kotest = "6.2.7"
ktlint-plugin = "14.2.0"
ktlint = "1.8.0"
postgres-image = "18.7"

[libraries]
spring-boot-bom = { module = "org.springframework.boot:spring-boot-dependencies", version.ref = "spring-boot" }
spring-modulith-bom = { module = "org.springframework.modulith:spring-modulith-bom", version.ref = "spring-modulith" }
flowable-bom = { module = "org.flowable:flowable-bom", version.ref = "flowable" }

spring-boot-starter-jdbc = { module = "org.springframework.boot:spring-boot-starter-jdbc" }
spring-boot-starter-flyway = { module = "org.springframework.boot:spring-boot-starter-flyway" }
flyway-postgresql = { module = "org.flywaydb:flyway-database-postgresql" }
postgresql = { module = "org.postgresql:postgresql" }
spring-modulith-starter-core = { module = "org.springframework.modulith:spring-modulith-starter-core" }
spring-modulith-api = { module = "org.springframework.modulith:spring-modulith-api" }
flowable-starter-process = { module = "org.flowable:flowable-spring-boot-starter-process" }
kotlin-reflect = { module = "org.jetbrains.kotlin:kotlin-reflect" }
jackson-kotlin = { module = "tools.jackson.module:jackson-module-kotlin" }

spring-boot-starter-test = { module = "org.springframework.boot:spring-boot-starter-test" }
spring-boot-starter-jdbc-test = { module = "org.springframework.boot:spring-boot-starter-jdbc-test" }
spring-boot-starter-flyway-test = { module = "org.springframework.boot:spring-boot-starter-flyway-test" }
spring-boot-testcontainers = { module = "org.springframework.boot:spring-boot-testcontainers" }
spring-modulith-starter-test = { module = "org.springframework.modulith:spring-modulith-starter-test" }
testcontainers-postgresql = { module = "org.testcontainers:testcontainers-postgresql" }
testcontainers-junit-jupiter = { module = "org.testcontainers:testcontainers-junit-jupiter" }
junit-platform-launcher = { module = "org.junit.platform:junit-platform-launcher" }
archunit = { module = "com.tngtech.archunit:archunit", version.ref = "archunit" }
kotest-property = { module = "io.kotest:kotest-property", version.ref = "kotest" }
kotlinx-coroutines-core = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-core" }

[plugins]
kotlin-jvm = { id = "org.jetbrains.kotlin.jvm", version.ref = "kotlin" }
kotlin-spring = { id = "org.jetbrains.kotlin.plugin.spring", version.ref = "kotlin" }
spring-boot = { id = "org.springframework.boot", version.ref = "spring-boot" }
ktlint = { id = "org.jlleitschuh.gradle.ktlint", version.ref = "ktlint-plugin" }
```

Der Wert `postgres-image` ist die einzige Stelle für die Serverversion; `PostgresTestBase` und die Compose-Dateien unter `perf/compose/` lesen ihn. Gradle reicht ihn als Systemeigenschaft `protrack.postgres.image=postgres:18.7` an alle Test-Tasks und an die `JavaExec`-Aufgaben von `perf` weiter; `perf/scripts/db.sh` setzt daraus die Umgebungsvariable `PROTRACK_POSTGRES_IMAGE` für Compose. Jeder Test-Task erhält `protrack.rootDir` (Wurzelverzeichnis, absolut; Aufgabe 1). Die Test-Tasks und die `JavaExec`-Aufgaben von `perf` erhalten zusätzlich `protrack.repo.root` mit demselben Wert (Aufgaben 11 und 14). Tests erhalten außerdem `protrack.kotlin.version` mit dem Katalogwert `kotlin`; die Gradle-Eigenschaft `-Pprotrack.expectKotlin=<x>` ersetzt ihn für die Gegenprobe in Aufgabe 1 (dort mit dem Wert `2.4.20`, der keine Abhängigkeit ist und deshalb in keiner Tabelle steht). `spring-modulith-api` steht im Katalog, weil die Quellmenge `archFixture` die Annotation `@Modulithic` braucht (Aufgabe 4).

Unter `[versions]` stehen `ktlint` und `ktlint-plugin` nebeneinander. Gradle erzeugt daraus die Untergruppe `libs.versions.ktlint`; den Wert `1.8.0` selbst liefert `libs.versions.ktlint.asProvider()`.

### web/package.json

`"name": "protrack-web"`, `"private": true`, `"license": "AGPL-3.0-only"`, `"type": "module"`, `"packageManager": "pnpm@12.26.0"`, `"engines": { "node": ">=26.14.0 <27" }`. Skripte:

```json
{
  "dev": "vite",
  "build": "tsc -b && vite build",
  "typecheck": "tsc -b --noEmit",
  "lint": "eslint . && prettier --check .",
  "test": "vitest run",
  "e2e": "playwright test --project=chromium",
  "perf:gantt": "playwright test --config playwright.perf.config.ts",
  "peers": "sh scripts/check-peers.sh",
  "ci": "pnpm run peers && pnpm run lint && pnpm run typecheck && pnpm run test && pnpm run build && pnpm run e2e"
}
```

Das ist der Endstand. Das Skript `peers` und der Vorsatz `pnpm run peers && ` in `ci` kommen erst in Aufgabe 32, Schritt 13 dazu; bis dahin fehlen beide.

`dependencies` sind `@svar-ui/react-gantt`, `i18next`, `react`, `react-dom`, `react-i18next`; alle anderen Pakete der Tabelle „Oberfläche" sind `devDependencies`. Jede Version steht exakt wie in der Tabelle, ohne `^` und `~`. `pnpm-lock.yaml` wird eingecheckt.

## Dateistruktur

Entscheidung: ein Gradle-Modul `app` mit einem Paket je Fachmodul nach Spring Modulith, dazu ein zweites Gradle-Modul `perf`. Grund: Spring Modulith prüft Paketgrenzen innerhalb eines Moduls, die Anwendung bleibt eine deploybare Einheit (3.1), und das Messwerkzeug gelangt nicht in das Auslieferungsartefakt.

Basispaket: `org.protrack` („ProTrack" ist Arbeitstitel, 18 Nr. 11). Je Fachmodul gilt: Das Wurzelpaket `org.protrack.<modul>` ist die öffentliche Schnittstelle, alles unter `org.protrack.<modul>.internal` ist privat, SQL steht nur in `internal`.

```text
protrack/
├── LICENSE                         AGPL-3.0, unveränderter Text
├── README.md                       Bauen, Testen, Messen in zehn Zeilen
├── ci.sh                           einziger Einstieg für vollständige Läufe (fast | versions | perf-smoke)
├── settings.gradle.kts             Module app und perf, Versionskatalog
├── build.gradle.kts                gemeinsame Einstellungen: Kotlin, JDK 25, ktlint, Test-Tasks test und integrationTest
├── gradle/
│   ├── libs.versions.toml          alle Server-Versionen, einzige Stelle
│   └── wrapper/                    Gradle 9.9.3 mit SHA-256
├── gradlew, gradlew.bat
├── tools/
│   └── version-report.sh           Versionsbericht gegen Maven Central und Plugin Portal, auch für BOM-verwaltete Einträge
├── app/
│   ├── build.gradle.kts            Spring-Boot-Anwendung, Abhängigkeiten aus dem Katalog
│   └── src/
│       ├── main/kotlin/org/protrack/
│       │   ├── ProTrackApplication.kt        Startklasse
│       │   ├── common/                       offenes Modul: RevisionConflictException, SqlFragment, UuidV7 (die Revision ist überall Long)
│       │   ├── identity/                     Benutzer, Gruppen
│       │   ├── project/                      Projekte, Rollen, Berechtigungen, Sichtbarkeitsstufen
│       │   ├── workitem/                     work_item, Typen, Nummernzähler
│       │   ├── workflow/                     WorkflowRuntime, StatusProjector, Modell, Migrationsauftrag
│       │   │   ├── expression/               Ausdrucksprüfer (S0-7)
│       │   │   └── internal/                 Variante A, Variante B, SQL
│       │   ├── planning/
│       │   │   ├── core/                     Rechenkern, reine Funktion, ohne Spring und ohne JDBC (S0-8)
│       │   │   └── internal/                 SQL zu work_item_schedule und dependency
│       │   ├── agile/                        work_item_agile
│       │   └── query/                        AccessPredicate, WorkItemQueries; einziges Modul, das Views verbindet
│       ├── archFixture/kotlin/org/protrackfixture/   absichtlich verletzende Klassen für die Gegenprobe der Modulgrenzen (Aufgabe 4)
│       ├── main/resources/
│       │   ├── application.yaml              Konfiguration, alle Werte über Umgebungsvariablen überschreibbar
│       │   └── db/migration/<modul>/         Flyway-Skripte je Modul; der Ordner bestimmt den Tabellenbesitz
│       └── test/
│           ├── kotlin/org/protrack/
│           │   ├── architecture/             ModuleBoundaryTest, TableOwnershipTest, ViewContractTest
│           │   ├── testsupport/              PostgresTestBase, Testdaten-Erzeuger
│           │   └── <modul>/                  Tests je Modul, gleiche Paketstruktur wie main
│           └── resources/view-contracts/     je View eine Datei mit Spaltennamen und Typen (Vertrag)
├── perf/
│   ├── build.gradle.kts            hängt von app ab; Aufgaben generateData, measure, evaluate, measureNetLimit, evaluateNetLimit
│   ├── budgets.json                Budgets und Schwellen aus ADR 0002, maschinenlesbar
│   ├── migration-error-cases.json  Fehlerfälle des Migrationsauftrags je Variante (Bedingung 3 aus 5.5); ihr Hash steht in jeder Messdatei der Vergleichsmessung
│   ├── compose/                    docker-compose.s.yml, docker-compose.m.yml (Hardwareprofile S und M)
│   ├── scripts/                    db.sh, measure.sh, measure-netlimit.sh (alle mit --dry-run), perf-smoke.sh für ./ci.sh perf-smoke
│   ├── results/[<reihe>/]<jjjj-mm-tt>/   Rohergebnisse, je Lauf eine JSON-Datei, nie überschrieben
│   └── src/
│       ├── main/kotlin/org/protrack/perf/
│       │   ├── data/               Datengenerator (deterministisch, COPY)
│       │   ├── load/               Lasttreiber, Kernoperationen
│       │   ├── result/             MeasurementResult, Schreiber, Perzentilrechnung
│       │   └── eval/               Auswertung gegen budgets.json, Regel aus 5.5
│       └── test/kotlin/org/protrack/perf/
├── web/
│   ├── package.json, pnpm-lock.yaml, .nvmrc
│   ├── vite.config.ts, tsconfig.json, eslint.config.js, .prettierrc.json
│   ├── playwright.config.ts        Ende-zu-Ende, Chromium
│   ├── playwright.perf.config.ts   GANTT-Messung
│   ├── index.html
│   ├── src/
│   │   ├── main.tsx, App.tsx
│   │   ├── i18n/                   Einrichtung, Schlüsseltypen, Prüfung „kein fester Text"
│   │   ├── locales/de/             Übersetzungskatalog Deutsch, je Namensraum eine JSON-Datei
│   │   └── gantt/                  Adapter: types.ts, GanttChart.tsx (einzige Datei mit SVAR-Import), Testdaten
│   ├── e2e/                        Playwright-Tests
│   └── perf/                       gantt-thresholds.json, Playwright-Messskripte für Scrollen und Ziehen, node/ mit Wächter- und Schreibertests
└── docs/
    ├── konzept-v3.md, roadmap.md
    ├── adr/                        ADR nach Nummernschema, README.md mit Vorlage
    ├── auftraege/                  Auftrag Lizenzprüfung bpmn-js (S0-10)
    ├── nachweise/                  Nachweisbericht Stufe 0 (Gates G1 bis G3), Sicherheitsprüfungen, Fehlerfälle der Migration, Ist-Aufwand, Kalibrierung
    ├── vorlagen/                   Vorlagen an den Auftraggeber: entscheidungen-vor-beginn.md, g1-bedingung-3.md, g5-zeitrahmen.md
    ├── review-plan/                Gutachten zu diesem Plan (p1-agy.md)
    └── superpowers/plans/          dieser Plan
```

Flyway-Versionen sind über alle Ordner eindeutig und vierstellig: `V<NNNN>__<modul>_<inhalt>.sql`. Gruppe A vergibt `V0001` bis `V0099`, Gruppe C `V0100` bis `V0199`. Gruppen B und D schreiben keine Migrationen. Die Tabellen der Engine (`act_*`, `flw_*`) legt Flowable selbst an; kein Modul liest oder schreibt sie mit eigenem SQL außer den Größenmessungen in `perf`.

Das Modul `perf` ist kein Fachmodul. Sein Datengenerator darf alle Tabellen direkt füllen; die Besitzprüfung gilt nur für `app`.

## Schnittstellen zwischen den Aufgaben

Alles in diesem Abschnitt ist verbindlich. Wer eine Signatur ändern muss, ändert sie hier zuerst und nennt die betroffenen Aufgaben im Commit. Eine Signatur steht nur einmal: hier, wenn mehrere Aufgaben sie brauchen, sonst unter „Liefert" der Aufgabe. Aufgaben wiederholen Signaturen aus diesem Abschnitt nicht.

### Konfiguration und Start des Kontexts (Aufgaben 2, 3, 14, 16, 20)

Die Datenbank wird nur über `PROTRACK_DB_URL`, `PROTRACK_DB_USER` und `PROTRACK_DB_PASSWORD` gesetzt, die Laufzeit-Variante über `PROTRACK_WORKFLOW_RUNTIME`; `application.yaml` liest sie als `${NAME:standard}`. Die Namen `SPRING_DATASOURCE_*` werden nirgends gesetzt. Wer den Kontext im Code startet (`SpringApplicationBuilder` im Test oder in `perf`), übergibt abweichende Werte als Kommandozeilenargumente, zum Beispiel `.run("--spring.datasource.url=…", "--protrack.workflow.runtime=a")`. `SpringApplicationBuilder.properties(…)` ist dafür verboten: Es setzt Standardwerte mit der niedrigsten Priorität, und der Eintrag in `application.yaml` gewinnt.

### Gemeinsame Typen (`org.protrack.common`, Aufgabe 4)

```kotlin
package org.protrack.common

class RevisionConflictException(val resource: String, val id: java.util.UUID, val expected: Long) : RuntimeException()

data class SqlFragment(val sql: String, val params: Map<String, Any?>)

object UuidV7 { fun generate(clock: java.time.Clock = …, random: java.util.random.RandomGenerator = …): java.util.UUID }   // Aufgabe 4; JDK 25 hat keinen Erzeuger für UUIDv7
```

Schreibmuster für jede Teiltabelle: `UPDATE … SET …, revision = revision + 1 WHERE <schlüssel> = :id AND revision = :expected`. Null geänderte Zeilen führen zu `RevisionConflictException`. Neue Zeilen beginnen mit `revision = 1`.

### Tabellen (Aufgaben 7 und 8, Flyway `V0001` bis `V0099`)

Alle Tabellen liegen im Schema `public`. Schlüssel vom Typ `uuid` sind UUIDv7 und werden in Kotlin erzeugt. Zeitstempel sind `timestamptz`. Die Erweiterung `ltree` legt die erste Migration an.

| Besitzer | Tabelle | Spalten |
|---|---|---|
| `identity` | `app_user` | `id uuid PK`, `login text NOT NULL UNIQUE`, `display_name text NOT NULL` |
| `identity` | `user_group` | `id uuid PK`, `key text NOT NULL UNIQUE` |
| `identity` | `group_member` | `group_id uuid FK user_group`, `user_id uuid FK app_user`, PK beide |
| `project` | `project` | `id uuid PK`, `key text NOT NULL UNIQUE`, `name text NOT NULL`, `time_zone text NOT NULL` |
| `project` | `security_level` | `id uuid PK`, `project_id uuid FK project`, `key text NOT NULL`, `rank smallint NOT NULL`, `UNIQUE (project_id, key)`, `UNIQUE (project_id, rank)`. Rang 0 ist die offenste Stufe; höherer Rang ist restriktiver. |
| `project` | `project_role` | `id uuid PK`, `project_id uuid FK project`, `key text NOT NULL`, `clearance_rank smallint NOT NULL DEFAULT 0`, `UNIQUE (project_id, key)` |
| `project` | `role_permission` | `role_id uuid FK project_role`, `action text NOT NULL`, PK beide. Erlaubte Werte: `view`, `create`, `edit`, `transition`, `approve`, `plan`, `set_baseline`, `close_version`, `publish_release`, `deploy_workflow`, `start_migration`, `approve_plugin`, `administer` (9). |
| `project` | `role_member` | `role_id uuid FK project_role`, `group_id uuid FK user_group`, PK beide |
| `workitem` | `work_item_type` | `id uuid PK`, `key text NOT NULL UNIQUE`, `capabilities text[] NOT NULL` mit Werten aus `schedulable`, `milestone`, `container`, `estimable`, `sprintable`, `subitem` (4.2) |
| `workitem` | `work_item_number_seq` | `project_id uuid PK FK project`, `next_number bigint NOT NULL DEFAULT 1`. Der Zähler liegt bei `workitem`, damit `workitem` nicht in `project` schreibt. |
| `workitem` | `work_item` | `id uuid PK`, `project_id uuid NOT NULL FK project`, `number bigint NOT NULL`, `type_id uuid NOT NULL FK work_item_type`, `title text NOT NULL`, `description text`, `custom jsonb NOT NULL DEFAULT '{}'`, `parent_id uuid`, `path ltree NOT NULL`, `outline_number text`, `owner_id uuid FK app_user`, `reporter_id uuid FK app_user`, `priority smallint`, `security_level_id uuid NOT NULL FK security_level`, `revision bigint NOT NULL DEFAULT 1`. Dazu `UNIQUE (project_id, number)`, `UNIQUE (project_id, id)`, `FOREIGN KEY (project_id, parent_id) REFERENCES work_item (project_id, id)`, GiST-Index auf `path`, GIN-Index auf `custom`. Der Pfad besteht aus den `number`-Werten der Vorfahren und der eigenen, zum Beispiel `12.340.341`. |
| `workflow` | `workflow_definition` | `id uuid PK`, `key text NOT NULL UNIQUE` |
| `workflow` | `workflow_definition_version` | `id uuid PK`, `definition_id uuid FK workflow_definition`, `version int NOT NULL`, `bpmn_xml text NOT NULL`, `needs_engine boolean NOT NULL`, `UNIQUE (definition_id, version)` |
| `workflow` | `workflow_status` | `id uuid PK`, `definition_id uuid FK workflow_definition`, `key text NOT NULL`, `category text NOT NULL CHECK (category IN ('open','in_progress','done'))`, `is_end boolean NOT NULL`, `UNIQUE (definition_id, key)`. Ein Status behält seine `id` über alle Versionen einer Definition. |
| `workflow` | `work_item_workflow` | `work_item_id uuid PK FK work_item`, `status_id uuid NOT NULL FK workflow_status`, `definition_version_id uuid NOT NULL FK workflow_definition_version`, `process_instance_id text`, `revision bigint NOT NULL DEFAULT 1`, Index auf `status_id` |
| `planning` | `work_item_schedule` | `work_item_id uuid PK FK work_item`, `start_at timestamptz`, `end_at timestamptz`, `duration_min bigint`, `schedule_mode text NOT NULL DEFAULT 'auto' CHECK (schedule_mode IN ('auto','manual'))`, `task_type text NOT NULL DEFAULT 'fixed_duration'`, `effort_driven boolean NOT NULL DEFAULT false`, `constraint_type text NOT NULL DEFAULT 'asap' CHECK (constraint_type IN ('asap','snet','mso','mfo'))`, `constraint_at timestamptz`, `dates_derived boolean NOT NULL DEFAULT false`, `actual_start_at timestamptz`, `actual_end_at timestamptz`, `remaining_duration_min bigint`, `percent_done smallint CHECK (percent_done BETWEEN 0 AND 100)`, `estimate_min bigint`, `remaining_min bigint`, `story_points numeric(6,1)`, `revision bigint NOT NULL DEFAULT 1` |
| `planning` | `dependency` | `id uuid PK`, `project_id uuid NOT NULL FK project`, `predecessor_id uuid NOT NULL FK work_item_schedule`, `successor_id uuid NOT NULL FK work_item_schedule`, `type text NOT NULL CHECK (type IN ('FS','SS','FF','SF'))`, `lag_min bigint NOT NULL DEFAULT 0`, `UNIQUE (predecessor_id, successor_id)`, `CHECK (predecessor_id <> successor_id)`, Index auf `project_id` |
| `agile` | `work_item_agile` | `work_item_id uuid PK FK work_item`, `rank text COLLATE "C" NOT NULL`, `sprint_id uuid`, `release_id uuid`, `revision bigint NOT NULL DEFAULT 1`, Index auf `rank`. `sprint_id` und `release_id` haben in Stufe 0 keinen Fremdschlüssel; die Zieltabellen entstehen in Stufe 2. |

Invarianten in der Datenbank (Aufgabe 8, je mit eigenem Test): `(project_id, number)` eindeutig mit atomarem Zähler aus `work_item_number_seq` (`UPDATE … SET next_number = next_number + 1 … RETURNING`); Eltern im selben Projekt über den zusammengesetzten Fremdschlüssel; Abhängigkeit je Paar eindeutig; der Trigger `work_item_security_inheritance` lehnt ein `INSERT` oder `UPDATE` ab, wenn der Rang der eigenen Stufe größer ist als der Rang der Stufe des Elternteils, und ebenso das Senken des Rangs eines Elternteils unter den eines Kindes. Der Trigger liest den Rang über `v_project_security_level_v1`. Das ist der einzige erlaubte Lesezugriff eines Moduls außer `query` auf eine fremde View; `TableOwnershipTest` führt ihn als benannte Ausnahme `workitem -> v_project_security_level_v1`.

### Leseviews (Aufgabe 9)

| View | Spalten |
|---|---|
| `v_identity_user_v1` | `id`, `login`, `display_name` |
| `v_identity_group_member_v1` | `group_id`, `user_id` |
| `v_project_project_v1` | `id`, `key`, `name`, `time_zone` |
| `v_project_security_level_v1` | `id`, `project_id`, `key`, `rank` |
| `v_project_role_grant_v1` | `project_id`, `group_id`, `action`, `clearance_rank` (Verbund aus `project_role`, `role_permission`, `role_member`) |
| `v_workitem_type_v1` | `id`, `key`, `capabilities` |
| `v_workitem_item_v1` | alle Spalten von `work_item` in der Reihenfolge der Tabelle |
| `v_workflow_item_v1` | `work_item_id`, `status_id`, `status_key`, `status_category`, `definition_version_id`, `revision` |
| `v_planning_schedule_v1` | alle Spalten von `work_item_schedule` |
| `v_planning_dependency_v1` | `id`, `project_id`, `predecessor_id`, `successor_id`, `type`, `lag_min` |
| `v_agile_item_v1` | `work_item_id`, `rank`, `sprint_id`, `release_id`, `revision` |

Eine veröffentlichte View wird nie geändert. Eine andere Spaltenliste ist eine neue View mit `_v2`. `ViewContractTest` vergleicht `information_schema.columns` jeder View mit `app/src/test/resources/view-contracts/<view>.txt` (je Zeile `spalte typ`).

### Besitzprüfung (Aufgabe 5)

`TableOwnershipTest` leitet den Besitz aus dem Ordner ab: Eine Tabelle oder View, die ein Skript unter `db/migration/<modul>/` anlegt, gehört `<modul>`. Der Test liest alle Kotlin-Dateien unter `app/src/main/kotlin/org/protrack/<modul>/` und alle Migrationen des Moduls und bricht, wenn (a) nach `INSERT INTO`, `UPDATE`, `DELETE FROM`, `MERGE INTO`, `TRUNCATE`, `ALTER TABLE` oder `DROP TABLE` eine fremde Tabelle steht, (b) nach `FROM` oder `JOIN` eine fremde Basistabelle steht, (c) ein Modul außer `query` eine fremde View liest (Ausnahmeliste siehe oben), (d) SQL-Schlüsselwörter in einer Datei außerhalb von `internal` vorkommen. `REFERENCES` auf fremde Tabellen ist erlaubt.

### Rechteprüfung in SQL (Aufgabe 10)

```kotlin
package org.protrack.project

enum class PermissionAction(val key: String) {
    VIEW("view"), CREATE("create"), EDIT("edit"), TRANSITION("transition"), APPROVE("approve"),
    PLAN("plan"), SET_BASELINE("set_baseline"), CLOSE_VERSION("close_version"),
    PUBLISH_RELEASE("publish_release"), DEPLOY_WORKFLOW("deploy_workflow"),
    START_MIGRATION("start_migration"), APPROVE_PLUGIN("approve_plugin"), ADMINISTER("administer")
}
```

```kotlin
package org.protrack.query

object AccessPredicate {
    /** SQL-Bedingung für eine Zeile von v_workitem_item_v1 mit dem Alias [itemAlias]. Parameter: userId, action. */
    fun workItem(itemAlias: String, userId: UUID, action: PermissionAction = PermissionAction.VIEW): SqlFragment
}

data class WorkItemFilter(val projectId: UUID? = null, val statusCategory: String? = null, val ownerId: UUID? = null)
enum class WorkItemSort { NUMBER_ASC, RANK_ASC }
data class KeysetPage(val size: Int, val after: String? = null)   // size höchstens 200
data class WorkItemRow(val id: UUID, val projectId: UUID, val number: Long, val title: String, val statusKey: String, val rank: String?)
data class WorkItemPage(val rows: List<WorkItemRow>, val next: String?)

interface WorkItemQueries {
    fun list(userId: UUID, filter: WorkItemFilter, sort: WorkItemSort, page: KeysetPage): WorkItemPage
    fun count(userId: UUID, filter: WorkItemFilter): Long
}
```

Wortlaut der Bedingung, den `AccessPredicate.workItem("w", …)` liefert:

```sql
EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id
  WHERE gm.user_id = :userId
    AND rg.project_id = w.project_id
    AND rg.action = :action
    AND sl.rank <= rg.clearance_rank
)
```

Die Bedingung steht in der `WHERE`-Klausel derselben Abfrage, die sortiert, paginiert oder zählt. `itemAlias` wird gegen `^[a-z][a-z0-9_]{0,15}$` geprüft und sonst mit `IllegalArgumentException` abgelehnt. Jede weitere lesende Abfrage in `query` und in `perf` nutzt dieses Fragment; liest eine Abfrage Zeilen, die auf zwei Arbeitspakete verweisen (Abhängigkeiten), gilt die Bedingung für beide. Der SQL-Text selbst liegt in `org.protrack.query.internal.AccessPredicateSql`, weil SQL nur in `internal` stehen darf; `AccessPredicate` reicht ihn durch.

**Neuer Wortlaut, entschieden mit E-G3-4 am 2026-12-11 (Nachtrag 2026-12-11, Gruppe E, Aufgabe 45):** Freigegeben ist Wortlaut A; B gilt nur als Rückfall mit erneuter Freigabe. Der Wortlaut oben bleibt verbindlich, bis Aufgabe 45 nach der Prüfstunde des Auftraggebers in `main` ist. Signatur von `AccessPredicate.workItem(itemAlias, userId, action)`, die Parameter `userId` und `action`, das Aliasmuster und die Regel „jede lesende Abfrage in `query` und `perf` nutzt das Fragment, bei Abhängigkeiten für beide Arbeitspakete" bleiben gleich. Grund: Der alte Wortlaut verweist im `JOIN … ON` auf die äußere Zeile; PostgreSQL wandelt das `EXISTS` deshalb nicht in einen Semi-Join um und wertet es je Zeile aus (Belege in `docs/superpowers/plans/2026-12-10-g3-nacharbeit-lesewege.md`, Abschnitt „Ursachen mit Belegen", Punkt 1).

Option A (bevorzugt, bedeutungsgleich): Die Bedingung auf die äußere Zeile wandert aus dem `JOIN … ON` ins `WHERE`. Bei reinen Inner Joins ändert das die Bedeutung nicht.

```sql
EXISTS (
  SELECT 1
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.rank <= rg.clearance_rank
  WHERE gm.user_id = :userId
    AND rg.action = :action
    AND rg.project_id = w.project_id
    AND sl.id = w.security_level_id
)
```

Option B (Rückfall, nur wenn A den Plan-Form-Test aus Aufgabe 47 nicht besteht, dann mit erneuter Freigabe): IN-Form mit der Zusatzbedingung `sl.project_id = rg.project_id`.

```sql
(w.project_id, w.security_level_id) IN (
  SELECT rg.project_id, sl.id
  FROM v_identity_group_member_v1 gm
  JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
  JOIN v_project_security_level_v1 sl ON sl.project_id = rg.project_id
                                     AND sl.rank <= rg.clearance_rank
  WHERE gm.user_id = :userId
    AND rg.action = :action
)
```

B ist eine Teilmenge des alten Wortlauts und nie offener; gleichwertig ist B unter der Invariante aus V0006, Punkt 1 (die Stufe gehört zum Projekt der Zeile). Bis S1-1b ungeschützt ist nur ein direktes `UPDATE security_level.project_id`; dann verbirgt B das Ticket, statt es offenzulegen. Eine `NULL`-Stufe ist in A und B wie bisher unsichtbar.

### Workflow-Modell und Laufzeit (`org.protrack.workflow`, Aufgaben 18 bis 24)

```kotlin
package org.protrack.workflow

@JvmInline value class StatusKey(val value: String)          // ^[a-z][a-z0-9_]{0,39}$
@JvmInline value class TransitionKey(val value: String)      // ^[a-z][a-z0-9_]{0,39}$
enum class StatusCategory { OPEN, IN_PROGRESS, DONE }

data class StatusDef(val id: UUID, val key: StatusKey, val category: StatusCategory, val isEnd: Boolean)

data class TransitionDef(
    val key: TransitionKey,
    val from: StatusKey,
    val to: StatusKey,
    val condition: String? = null,                  // Quelltext für den Ausdrucksprüfer
    val timerAfter: java.time.Duration? = null,     // gesetzt: unterbrechende Timer-Boundary, feuert ohne Benutzer
)

data class WorkflowModel(
    val definitionId: UUID,
    val definitionVersionId: UUID,
    val version: Int,
    val initial: StatusKey,
    val statuses: List<StatusDef>,
    val transitions: List<TransitionDef>,
) {
    // init: require(...) für: initial ist ein bekannter Status und kein End-Status; jede Transition nennt bekannte Status;
    // Schlüssel von Status und Transitionen eindeutig. TransitionDef.init: timerAfter > 0; Timer-Transition ohne condition.
    val needsEngine: Boolean get() = transitions.any { it.timerAfter != null }
    fun status(key: StatusKey): StatusDef?
    fun transitionsFrom(status: StatusKey): List<TransitionDef>
}

enum class RuntimeVariant { A_ALWAYS_ENGINE, B_ENGINE_ON_DEMAND }

data class WorkflowState(
    val workItemId: UUID,
    val status: StatusDef,
    val definitionVersionId: UUID,
    val processInstanceId: String?,
    val revision: Long,
)

interface WorkflowRuntime {
    val variant: RuntimeVariant

    /** Legt die Zeile in work_item_workflow an (Status = model.initial) und, falls die Variante es verlangt, die Instanz. */
    fun start(workItemId: UUID, model: WorkflowModel): WorkflowState

    fun state(workItemId: UUID): WorkflowState?

    /** Direkt folgende Transitionen ohne Timer, deren Bedingung für [context] wahr ist. */
    fun availableTransitions(workItemId: UUID, context: ConditionContext): List<TransitionDef>

    /** Führt die Transition aus. Schreibt status_id nur über StatusProjector. Ein End-Status beendet die Instanz. */
    fun fire(workItemId: UUID, transition: TransitionKey, expectedRevision: Long, context: ConditionContext): WorkflowState

    /** Stellt ein Ticket auf [target] um. [statusMapping] ordnet fehlende Status zu. */
    fun migrate(workItemId: UUID, target: WorkflowModel, statusMapping: Map<StatusKey, StatusKey>): MigrationOutcome
}

class TransitionNotAllowedException(val workItemId: UUID, val transition: TransitionKey, val reason: Reason) : RuntimeException() {
    enum class Reason { UNKNOWN_TRANSITION, NOT_FROM_CURRENT_STATUS, CONDITION_FALSE, TIMER_ONLY }
}

interface StatusProjector {
    /** Einzige Schreibstelle für status_id. expectedRevision = null nur beim Anlegen. Liefert die neue Revision. */
    fun project(workItemId: UUID, status: StatusDef, definitionVersionId: UUID, processInstanceId: String?, expectedRevision: Long?): Long
}

interface WorkflowModelRegistry {
    /** Schreibt fehlende Zeilen für Definition, Version und Status und merkt sich das Modell für diesen Prozess.
     *  Vorhandene Zeilen (gleiche id) bleiben unverändert, auch key und bpmn_xml. Wiederholbar.
     *  Wirft InvalidWorkflowModelException bei CONDITION_REJECTED (Ausdrucksprüfer lehnt eine Bedingung ab, 5.2)
     *  und bei STATUS_ID_CHANGED (ein Status-Schlüssel trägt in einer früheren Version derselben Definition eine andere id). */
    fun register(model: WorkflowModel, bpmnXml: String)
    /** Wirft IllegalStateException, wenn die Version in diesem Prozess nicht registriert wurde. */
    fun byVersion(definitionVersionId: UUID): WorkflowModel
}

enum class ModelRule { CONDITION_REJECTED, STATUS_ID_CHANGED }                       // Aufgabe 19
data class ModelViolation(val rule: ModelRule, val subject: String)                  // subject = Schlüssel des Status oder der Transition
class InvalidWorkflowModelException(val violations: List<ModelViolation>) : RuntimeException()

enum class MigrationOutcome {
    MIGRATED, MIGRATED_INSTANCE_CREATED, UNCHANGED,
    BLOCKED_STATUS_MISSING, BLOCKED_END_STATUS, BLOCKED_ACTIVE_JOBS, FAILED   // BLOCKED_END_STATUS: Nachtrag 2026-12-07, Aufgabe 23
}

data class MigrationReport(val total: Int, val byOutcome: Map<MigrationOutcome, Int>, val blocked: List<UUID>, val failed: List<UUID>)

interface WorkflowMigrationJob {
    /** Stellt alle offenen Tickets von [fromVersionId] in Stapeln um. Ein Fehler betrifft nur das einzelne Ticket. */
    fun run(fromVersionId: UUID, target: WorkflowModel, statusMapping: Map<StatusKey, StatusKey>, batchSize: Int = 500): MigrationReport
}
```

Festlegungen dazu:

- Die Variante wählt die Eigenschaft `protrack.workflow.runtime` mit den Werten `a` oder `b`; Standard ist `b`. Genau eine `WorkflowRuntime`-Bean ist aktiv. Die Klassen heißen `org.protrack.workflow.internal.EngineWorkflowRuntime` (A) und `org.protrack.workflow.internal.TableWorkflowRuntime` (B).
- Der Spike baut `WorkflowModel` in Kotlin auf und erzeugt daraus BPMN-2.0-XML für Flowable. Die Analyse von fremdem BPMN-XML zum `TransitionCatalog` gehört zu Stufe 1. Prozessschlüssel: `wf_<definitionId ohne Bindestriche>`. Activity-ID eines Status: `status_<key>`. ID einer Transition im Modell: `tr_<key>`. Wie Variante A die Transition in der Engine auswählt, legt Aufgabe 21 fest; Prozessvariablen mit Ticket-Daten sind dabei verboten.
- Der Wechsel „Workflow erhält Timer" ist `WorkflowMigrationJob.run` auf ein `target` mit `needsEngine = true`. In Variante B entsteht dabei je offenem Ticket eine Instanz (`MIGRATED_INSTANCE_CREATED`), in Variante A nicht.
- Die Registry (Aufgabe 19) hält Modelle nur im Speicher. Jeder Prozess registriert seine Modelle nach dem Start, bevor er `start`, `state`, `fire` oder `migrate` aufruft; das gilt auch für jede Mess-JVM in `perf`. Das Laden eines Modells aus gespeichertem BPMN gehört zu Stufe 1.
- Einen `WorkflowModelValidator` gibt es in Stufe 0 nicht. Was die Erzeugung eines Modells braucht, prüft `require` im `init` (siehe Kommentar oben); die beiden Regeln der Registry stehen in `ModelRule`.
- `org.protrack.workflow.internal.EngineInstances` (Aufgabe 21) kapselt alle Aufrufe der Engine. Aufgabe 23 ergänzt dort `fun migrate(processInstanceId: String, target: WorkflowModel, from: StatusKey, to: StatusKey)`; ein `delete` gibt es nicht.
- Einen Probelauf (`dryRun`) und den Rückwechsel von einem Modell mit Timer auf eines ohne gibt es in Stufe 0 nicht. Die Regel „Ticket mit ausführbarem Job ist blockiert" (`BLOCKED_ACTIVE_JOBS`) bleibt; Dead-Letter-Jobs prüft Stufe 0 nicht.
- **Zählregel zu Bedingung (3) aus 5.5.** Ein Fehlerfall ist ein unterscheidbarer Auslöser, der den Migrationsauftrag für ein Ticket scheitern oder blockieren lässt, belegt durch eine Testmethode in `MigrationErrorCasesTest` (Aufgabe 23); Ausgangs- und Zielversion haben weder Timer noch asynchrone Aktion. Zwei Methoden mit demselben Auslöser sind ein Fall. Eine zusätzliche Zusicherung zu einem gemeinsamen Auslöser ist kein eigener Fall. Ein Fall zählt für jede Variante, in der seine Methode läuft. Die Zuordnung steht maschinenlesbar in `perf/migration-error-cases.json` (Aufgabe 16). Nach dieser Zählung steht es A = 5, B = 4 (seit F6 am 2026-12-07: A = 6, B = 5, siehe Nachtrag 2026-12-07 im Abschnitt „Stand am 2026-12-06"); der einzige Fall nur in A ist „Zeile verweist auf eine Instanz, die in der Engine fehlt".
- Diese Bedingung ist keine Messgröße. Nach der Zählung dieses Plans hat A mehr Fehlerfälle als B; (3) ist dann verletzt, gleich wie die Messung ausfällt. Das ist dem Auftraggeber vor Beginn von Stufe 0 vorgelegt (E2, `docs/vorlagen/g1-bedingung-3.md`); seine Antwort steht in ADR 0002. Bei Antwort (b) enthält `perf/migration-error-cases.json` je Variante die Ergebnisarten statt der Testnamen; `RuntimeRule` bleibt unverändert (`a.size <= b.size`).
- **Die Vergleichsmessung läuft in jedem Fall vollständig für A und B** (Roadmap S0-6b, 24 Dateien). `RuntimeRule.decide` wirft `IllegalStateException`, wenn Bedingung (1) oder (2) nicht gemessen ist, auch wenn (3) verletzt ist. ADR 0003 nennt alle drei Bedingungen mit Wert.
- Jede Methode von `WorkflowRuntime` läuft in einer Datenbank-Transaktion zusammen mit dem Aufruf des `StatusProjector`.
- Messungen legen Tickets für Variante A nur über `WorkflowRuntime.start` an, nie durch direktes Schreiben in `act_*`.

### Ausdrucksprüfer (`org.protrack.workflow.expression`, Aufgaben 25 bis 27)

```kotlin
package org.protrack.workflow.expression

sealed interface Expr {
    data class Comparison(val left: Operand, val op: Op, val right: Operand) : Expr
    data class RoleCheck(val roleKey: String) : Expr
}
enum class Op { EQ, NE, LT, LE, GT, GE }
sealed interface Operand {
    data class Field(val name: String) : Operand
    data class Literal(val value: Any?) : Operand                 // String, Long, Boolean oder null
    data class DateFunction(val name: DateFn, val args: List<Operand>) : Operand
}
enum class DateFn { NOW, TODAY, DAYS_BETWEEN }

sealed interface CheckResult {
    data class Accepted(val expr: Expr) : CheckResult
    data class Rejected(val reason: RejectionReason, val position: Int) : CheckResult
}
enum class RejectionReason {
    EMPTY, TOO_LONG, ILLEGAL_CHARACTER, TEMPLATE_DELIMITER, METHOD_CALL, PROPERTY_NAVIGATION,
    UNKNOWN_FUNCTION, WRONG_ARGUMENTS, LOGICAL_OPERATOR, ARITHMETIC, INDEX_ACCESS, TRAILING_INPUT, SYNTAX
}

interface ExpressionChecker {
    fun check(source: String): CheckResult
}

interface ConditionContext {                                       // nur lesende Fassade (5.2)
    fun field(name: String): Any?
    fun hasRole(roleKey: String): Boolean
    val now: java.time.Instant
    val zone: java.time.ZoneId
}

interface ExpressionEvaluator {
    fun evaluate(expr: Expr, context: ConditionContext): Boolean
}
```

Positivliste (5.2), vollständig:

```text
expr        := comparison | roleCheck
comparison  := operand op operand
op          := "==" | "!=" | "<" | "<=" | ">" | ">="
operand     := field | literal | dateFn
field       := "field." name            name := [a-z][a-z0-9_]{0,63}
literal     := 'text' | ganze Zahl | "true" | "false" | "null"
dateFn      := "now()" | "today()" | "daysBetween(" operand "," operand ")"
roleCheck   := "hasRole(" 'text' ")"
```

Die Quelle ist höchstens 500 Zeichen lang und enthält nur druckbares ASCII. Textliterale stehen in einfachen Anführungszeichen ohne Escape-Folgen. Verknüpfungen (`and`, `or`, `not`, `&&`, `||`, `!`) stehen nicht in der Positivliste des Konzepts und werden mit `LOGICAL_OPERATOR` abgelehnt; ob 1.0 sie braucht, ist eine Frage an den Auftraggeber und kein Teil von Stufe 0. Alles andere wird abgelehnt, darunter `${…}` und `#{…}`, Punkt-Navigation hinter `field.name`, Methodenaufrufe, Bean-Namen, Indexzugriffe und Rechenzeichen. Aufgabe 27 ersetzt den Expression-Manager der Engine, sodass Flowable keinen Ausdruck selbst auswertet.

### Rechenkern (`org.protrack.planning.core`, Aufgaben 28 bis 31)

```kotlin
package org.protrack.planning.core

data class WorkWindow(val startMinuteOfDay: Int, val endMinuteOfDay: Int)      // 0 <= start < end <= 1440

data class ProjectCalendar(
    val zone: java.time.ZoneId,
    val week: Map<java.time.DayOfWeek, List<WorkWindow>>,
    val holidays: Set<java.time.LocalDate>,
) {
    fun addWorkMinutes(from: java.time.Instant, minutes: Long): java.time.Instant
    fun subtractWorkMinutes(from: java.time.Instant, minutes: Long): java.time.Instant
    fun workMinutesBetween(from: java.time.Instant, to: java.time.Instant): Long
    fun nextWorkStart(at: java.time.Instant): java.time.Instant
}

enum class DependencyType { FS, SS, FF, SF }

data class PlanTask(val id: UUID, val durationMin: Long)
data class PlanDependency(val predecessor: UUID, val successor: UUID, val type: DependencyType = DependencyType.FS, val lagMin: Long = 0)

data class PlanInput(
    val calendar: ProjectCalendar,
    val projectStart: java.time.Instant,
    val projectEnd: java.time.Instant? = null,       // Bezugspunkt der Rückwärtsrechnung; null = errechnetes Projektende
    val tasks: List<PlanTask>,
    val dependencies: List<PlanDependency>,
)

data class PlannedTask(
    val id: UUID,
    val start: java.time.Instant, val end: java.time.Instant,
    val lateStart: java.time.Instant, val lateEnd: java.time.Instant,
    val totalFloatMin: Long,                          // negativ bei Konflikt
    val critical: Boolean,
)

sealed interface PlanResult {
    data class Planned(val tasks: List<PlannedTask>, val projectEnd: java.time.Instant) : PlanResult
    data class Cycle(val path: List<UUID>) : PlanResult
    data class Invalid(val reason: Reason, val taskId: UUID?) : PlanResult {
        enum class Reason { UNKNOWN_TASK, DUPLICATE_TASK, NEGATIVE_DURATION, NEGATIVE_LAG, CALENDAR_WITHOUT_WORK_TIME, UNSUPPORTED_DEPENDENCY_TYPE }
    }
}

fun computePlan(input: PlanInput): PlanResult
```

Festlegungen dazu:

- `computePlan` ist eine reine Funktion auf oberster Ebene der Datei `PlanCalculator.kt`. Das Paket `planning.core` hängt von nichts außer der Kotlin- und Java-Standardbibliothek ab; eine ArchUnit-Regel in Aufgabe 28 erzwingt das.
- Dauer und Versatz sind Arbeitsminuten nach dem Projektkalender. Dauer 0 ist ein Meilenstein. `lagMin < 0` ergibt `Invalid(NEGATIVE_LAG)`; negativer Versatz und manueller Modus gehören zu S2-1 und S3-1.
- Stufe 0 rechnet nur Ende-Anfang (`FS`); die anderen drei Arten ergeben `Invalid(UNSUPPORTED_DEPENDENCY_TYPE)`. Einschränkungen, Container und abgeleitete Termine gehören zu den Stufen 2 und 3.
- Der Kalender kennt Wochenfenster, Zeitzone und Feiertage als Menge von Tagen. Ausnahmen je Datum und Fenster in der Umstellungsstunde gehören zu S2-1.
- Die Reihenfolge von `Planned.tasks` entspricht der von `PlanInput.tasks`. Gleiche Eingabe ergibt gleiche Ausgabe.
- **Netzlimit:** die größte Aufgabenzahl N, bei der `computePlan` für ein Netz aus N Aufgaben und 1,5 × N Abhängigkeiten auf Profil S im 95. Perzentil das Budget der Operation `planning.recalculate` aus `perf/budgets.json` hält. Gemessen wird für N aus 1 000, 2 000, 5 000, 10 000, 20 000, 50 000, mit Bürozeiten in `Europe/Berlin` und 10 Feiertagen je Jahr (feste Liste im Generator für 2027 bis 2226), damit die Rechnung die Kosten von 1.0 trägt. Das Ergebnis steht in ADR 0004.

### GANTT-Adapter (`web/src/gantt/types.ts`, Aufgaben 36 bis 38)

```ts
export type GanttTaskKind = 'task' | 'milestone' | 'container';
export type GanttLinkType = 'FS' | 'SS' | 'FF' | 'SF';

export interface GanttTask {
  id: string;
  parentId: string | null;
  outlineNumber: string;      // z. B. "1.3.2"
  title: string;
  start: string;              // ISO 8601 mit Zeitzone
  end: string;
  durationMin: number;
  percentDone: number;        // 0 bis 100
  kind: GanttTaskKind;
}

export interface GanttLink {
  id: string;
  predecessorId: string;
  successorId: string;
  type: GanttLinkType;
  lagMin: number;
}

export interface GanttTaskMove {
  id: string;
  start: string;
  end: string;
}

export interface GanttChartProps {
  tasks: readonly GanttTask[];
  links: readonly GanttLink[];
  locale: string;                                  // 'de'
  readOnly?: boolean;                              // die Bibliothek nennt die Eigenschaft `readonly`; der Adapter bildet ab
  onTaskMove: (move: GanttTaskMove) => void;       // Ziehen eines Balkens; der Adapter rechnet nicht
}
```

`web/src/gantt/GanttChart.tsx` exportiert `GanttChart: (props: GanttChartProps) => JSX.Element` (mit `import type { JSX } from 'react'`; den globalen Namensraum `JSX` gibt es in `@types/react` 19 nicht mehr) und ist die einzige Datei, die `@svar-ui/react-gantt` importiert; eine ESLint-Regel `no-restricted-imports` erzwingt das. Kein Typ der Bibliothek erscheint in `types.ts`. `web/src/gantt/sampleData.ts` exportiert `makeSampleProject(taskCount: number, seed: number): { tasks: GanttTask[]; links: GanttLink[] }` und liefert für gleiche Argumente dieselben Daten. Die Messung nutzt `makeSampleProject(5000, 1)`.

### Übersetzung (`web/src/i18n`, Aufgaben 33 und 34)

Schlüssel haben die Form `<namensraum>:<bereich>.<name>` in camelCase, zum Beispiel `common:app.title`. Katalogdateien: `web/src/locales/de/<namensraum>.json`. Namensräume in Stufe 0: `common`, `gantt`. `web/src/i18n/index.ts` exportiert `initI18n(locale: 'de'): Promise<i18n>`. Ein fehlender Schlüssel ist im Test ein Fehler, nicht ein stiller Rückfall auf den Schlüsseltext. Die Prüfung „kein fester Text" (Aufgabe 34) kennt in Stufe 0 die Regeln `jsx-text`, `jsx-expression` und `jsx-attribute` und die HTML-Prüfung; Objektliterale prüft sie nicht.

### Messdateien (`org.protrack.perf.result`, Aufgabe 11)

Dateiname: `perf/results/<jjjj-mm-tt>/<suite>-<profil>-<zustand>-<lauf>.json`, zum Beispiel `perf/results/2026-12-18/baseline-S-cold-1.json`. Eine Datei je Lauf. Einzige Ausnahme ist die Suite `rechenkern`, die je Netzgröße misst: Ihre Dateien liegen unter `perf/results/netzlimit-<N>/<jjjj-mm-tt>/rechenkern-<profil>-<zustand>-<lauf>.json`, mit N gleich `dataset.networkTasks`. `ResultFilesTest` prüft beide Formen.

Maßgeblich für die Form ist `MeasurementResult.violations()` in Kotlin. Ein JSON-Schema gibt es nicht. Kotlin und TypeScript verweisen auf diese Tabelle:

| Feld | Typ | Erlaubte Werte |
|---|---|---|
| `schemaVersion` | ganze Zahl | `1` |
| `suite` | Text | `baseline`, `runtime-a`, `runtime-b`, `rechenkern`, `gantt` |
| `task` | Text | `S0-4`, `S0-6b`, `S0-8`, `S0-9` |
| `gitCommit` | Text | 40 Zeichen `0-9a-f` |
| `startedAt` | Text | ISO 8601 mit Zeitzone |
| `durationSec` | Zahl | mindestens 0 |
| `hardwareProfile` | Text | `S`, `M`, `browser` |
| `state` | Text | `cold`, `warm` |
| `run` | ganze Zahl | mindestens 1 |
| `dataset.name` | Text | `ci-small`, `arch-1m`, `net`, `gantt-5000` |
| `dataset.seed` | ganze Zahl | |
| `dataset.openWorkItems` | ganze Zahl | mindestens 0 |
| `dataset.networkTasks` | ganze Zahl, optional | mindestens 0 |
| `environment` | Objekt Text → Text | Pflicht: `host`, `cpuLimit`, `memoryLimit`; je Suite zusätzlich die Hash-Schlüssel unten; weitere Schlüssel erlaubt |
| `operations[]` | Objekt | `name` (Text), `unit` (`ms`), `samples` (ganze Zahl ab 1), `errors` (ganze Zahl ab 0), `min`, `p50`, `p95`, `p99`, `max` (Zahl) |
| `gauges[]` | Objekt | `name` (Text), `unit` (`rows`, `bytes`, `ratio`, `count`), `value` (Zahl) |

Alle Felder außer `dataset.networkTasks` sind Pflicht. Unbekannte Felder sind außerhalb von `environment` ein Fehler. Jede Zahl ist endlich; `NaN` und Unendlich in `durationSec`, `min`, `p50`, `p95`, `p99`, `max` und `value` sind ein Fehler (`MeasurementResult.violations()`, Commit `98f0107`).

**Hash der geltenden Schwellen.** Jede Messdatei, die an einer Schwelle hängt, trägt in `environment` den SHA-256 (64 Zeichen, klein, hexadezimal) der Datei, gegen die sie gewertet wird:

| Suite | Pflichtschlüssel | Inhalt |
|---|---|---|
| `runtime-a`, `runtime-b`, `rechenkern` | `budgetsSha256` | SHA-256 der Bytes von `perf/budgets.json` |
| `runtime-a`, `runtime-b` | `ruleSha256` | SHA-256 über die Bytes von `perf/src/main/kotlin/org/protrack/perf/eval/RuntimeRule.kt`, gefolgt von den Bytes von `perf/migration-error-cases.json` |
| `gantt` | `thresholdsSha256` | SHA-256 der Bytes von `web/perf/gantt-thresholds.json` |
| `baseline` | keiner | Die Basismessung läuft vor ADR 0002 (Messregel 1). |

Kotlin-Seite in `org.protrack.perf.result`:

```kotlin
data class MeasurementResult(/* Felder der Tabelle */) { fun violations(): List<String> }   // leer = gültig, prüft Tabelle und Hash-Schlüssel je Suite
data class OperationStats(val name: String, val unit: String, val samples: Int, val errors: Int, val min: Double, val p50: Double, val p95: Double, val p99: Double, val max: Double)
data class Gauge(val name: String, val unit: String, val value: Double)
class LatencyRecorder(name: String) { fun record(nanos: Long); fun recordError(); fun stats(): OperationStats }   // recordError zählt errors ohne Stichprobe
object ResultWriter { fun write(result: MeasurementResult, root: java.nio.file.Path): java.nio.file.Path }   // weigert sich, eine vorhandene Datei zu überschreiben
object FileHash { fun sha256(vararg files: java.nio.file.Path): String }                                   // Bytes der Dateien in der genannten Reihenfolge
```

Perzentile nach der Nearest-Rank-Methode über alle Stichproben. `ResultFilesTest` liest jede Datei unter `perf/results/` streng und ruft `violations()`. Nachtrag 2026-12-07: Ein Ordner mit `FEHLVERSUCH.md` (Aufgabe 14) bleibt im Repository, seine Messdateien zählen aber für keine Auswertung. Jede Stelle, die „alle Dateien unter `perf/results`" für Budgets, Regel oder Bericht liest (`BudgetsTest` in Aufgabe 15, `evaluate` und `DecisionRecordTest` in Aufgabe 17), lässt diese Ordner aus; nur `ResultFilesTest` liest sie weiter streng. Nachtrag 2026-12-11 (Gruppe E, Aufgabe 42; entschieden mit E-G3-1 am 2026-12-11), **Ablöseregel:** Eine gültige Messreihe, die eine neuere vollständige Reihe ablöst, bleibt unverändert im Repository und erhält die Markierungsdatei `ABGELOEST.md`. Ihre erste Zeile lautet `Abgelöst durch: perf/results/<ordner>`; der genannte Ordner muss existieren und darf selbst weder `ABGELOEST.md` noch `FEHLVERSUCH.md` tragen, sonst bricht das Lesen mit `IllegalStateException` ab. `PerfMain.readResults(resultsRoot)` lässt Ordner mit `FEHLVERSUCH.md` oder `ABGELOEST.md` aus; `BudgetsTest`, `BaselineCompletenessTest`, `ComparisonCompletenessTest`, `evaluate` und der Berichtstest in `DecisionRecordTest` nutzen denselben Filter. `PerfMain.readFolders(resultsRoot, folders)` liest genau die genannten Ordner ohne Markierungsfilter; damit lesen die beiden Tests zu ADR 0003 fest `2026-12-07` und `2026-12-08`. `ResultFilesTest` liest markierte Ordner weiter streng und lässt neben `FEHLVERSUCH.md` auch `ABGELOEST.md` als Datei im Ordner zu. `FEHLVERSUCH.md` bleibt ungültigen Reihen vorbehalten; die Markierungen der Reihen `2026-12-07` und `2026-12-08` setzt erst Aufgabe 50 im selben Commit wie die neue Reihe. Die Oberfläche schreibt dieselbe Form aus `web/perf/` mit `hardwareProfile = "browser"`; ihr Typ `MeasurementResult` in `web/perf/result.ts` nennt dieselben Feldnamen.

Feste Namen der Operationen:

| Name | Bedeutung | Gemessen in |
|---|---|---|
| `workitem.get` | ein Arbeitspaket mit allen vier Teilen lesen, mit Rechteprüfung | S0-4 |
| `workitem.list` | Liste eines Projekts, sortiert, Keyset-Seite mit 50 Zeilen, mit Rechteprüfung | S0-4 |
| `workitem.count` | Anzahl nach Filter, mit Rechteprüfung | S0-4 |
| `workitem.create` | Arbeitspaket mit Nummer aus dem Zähler und drei Teilzeilen anlegen | S0-4 |
| `workitem.update_title` | Titel ändern mit Revision | S0-4 |
| `board.load` | Board des heißen Projekts: offene Arbeitspakete nach Status, nach Rang sortiert | S0-4 |
| `agile.rerank` | Rang eines Arbeitspakets ändern mit Revision | S0-4 |
| `gantt.load` | Planzeilen und Abhängigkeiten des heißen Projekts lesen | S0-4 |
| `db.lock_wait` | Wartezeit auf Zeilensperren während des Lastlaufs | S0-4, S0-6b |
| `workflow.transition` | `WorkflowRuntime.fire` | S0-6b |
| `workflow.start` | `WorkflowRuntime.start` | S0-6b |
| `workflow.migrate_batch` | ein Stapel von 500 Tickets im Migrationsauftrag | S0-6b |
| `planning.recalculate` | `computePlan` für ein Netz der Größe `dataset.networkTasks` | S0-8 |
| `gantt.initial_render` | Zeit bis zur ersten Darstellung (erster Balken und erste Tabellenzeile, zweites Bild danach) | S0-9 |
| `gantt.scroll_frame` | Dauer eines Bildes beim Scrollen | S0-9 |
| `gantt.drag_frame` | Dauer eines Bildes beim Ziehen eines Balkens | S0-9 |
| `gantt.drag_drop` | Zeit vom Loslassen eines gezogenen Balkens bis zum zweiten Bild nach der Anzeige von `onTaskMove` (Nachtrag 2026-12-08, ADR 0005) | S0-9 |

Feste Namen der Messgrößen: `engine.tables.rows`, `engine.tables.bytes`, `engine.tables.dead_tuple_ratio`, `db.total.bytes`, `outbox.backlog.max`. Stufe 0 hat keine Outbox; ADR 0002 setzt das Budget für `outbox.backlog.max`, gemessen wird es ab Stufe 1.

### Datensätze (`org.protrack.perf.data`, Aufgabe 12)

```kotlin
package org.protrack.perf.data

data class DatasetProfile(
    val name: String, val seed: Long,
    val users: Int, val projects: Int, val openWorkItems: Int, val closedWorkItems: Int,
    val hotProjectWorkItems: Int, val hotProjectEditors: Int,
    val hotProjectNetworkTasks: Int, val hotProjectDependencies: Int,
) {
    companion object {
        val CI_SMALL = DatasetProfile("ci-small", 1, 50, 5, 10_000, 1_000, 2_000, 10, 500, 750)
        val ARCH_1M = DatasetProfile("arch-1m", 1, 1_000, 500, 1_000_000, 100_000, 20_000, 200, 5_000, 7_500)
    }
}

interface DataGenerator {
    fun generate(profile: DatasetProfile, dataSource: javax.sql.DataSource)
}
```

Die Zahlen außer 1 Mio. offenen Tickets (5.5, 11.2) sind Festlegungen dieses Plans. Der Generator ist deterministisch: gleicher Seed ergibt dieselben Zeilen. Er vergibt drei Sichtbarkeitsstufen je Projekt und Rollen mit unterschiedlichem `clearance_rank`, damit die Rechteprüfung Zeilen ausschließt. Für `runtime-a` und `runtime-b` ruft er nach dem Füllen der Fachtabellen `WorkflowRuntime.start` je offenem Ticket auf. Vor diesem Aufruf sind Benutzer, Projekte, Rollen, Typen, Definitionen, Versionen, Status, alle Zeilen von `work_item` und die Workflow-Zeilen der geschlossenen Arbeitspakete geschrieben und committet, weil der Schreiber der offenen Workflows auf eigenen Verbindungen arbeitet.

### Budgets (`perf/budgets.json`, Aufgabe 15)

```json
{
  "schemaVersion": 1,
  "adr": "0002",
  "decidedAt": "JJJJ-MM-TT",
  "profiles": {
    "S": {
      "operations": { "workitem.get": { "p95Ms": 0, "p99Ms": 0 } },
      "gauges": { "engine.tables.bytes": { "max": 0 } }
    },
    "M": { "operations": {}, "gauges": {} }
  }
}
```

Jede Operation und jede Messgröße aus den Tabellen oben außer den vier `gantt.*`-Operationen hat in beiden Profilen einen Eintrag. Die Nullen sind Platzhalter der Form; die Zahlen setzt Aufgabe 15.

Einfrieren ohne Git-Historie (Aufgabe 15, Messregel 1):

```kotlin
package org.protrack.perf.eval

data class AdrHead(val status: String, val date: java.time.LocalDate, val reviewer: String)
data class RunStamp(val file: String, val suite: String, val startedAt: java.time.Instant, val budgetsSha256: String?, val ruleSha256: String?)

object BudgetFreeze {
    /** Leere Liste = eingehalten. ruleSha256 = null, solange RuntimeRule.kt oder migration-error-cases.json fehlt. */
    fun violations(adr: AdrHead, decidedAt: java.time.LocalDate, budgetsSha256: String, ruleSha256: String?, runs: List<RunStamp>): List<String>
}
```

Regeln: (a) ADR 0002 hat den Status `angenommen` und einen Prüfer; (b) das Datum des ADR ist gleich `decidedAt`; (c) für jeden Lauf der Suiten `runtime-a`, `runtime-b` und `rechenkern` ist das Datum von `startedAt` (UTC) nicht vor `decidedAt`, und sein `budgetsSha256` gleicht dem Hash der heutigen `perf/budgets.json`; (d) für jeden Lauf der Suiten `runtime-a` und `runtime-b` gleicht `ruleSha256` dem heutigen Hash. `BudgetsFrozenTest` wendet das auf das Repository an. Wer Budget oder Regel nach einer Messung ändert, macht damit jede abhängige Messdatei ungültig; der Test ist rot. `MeasureGuard.requireFrozenBudgets(repoRoot: Path)` (Aufgabe 16) prüft vor jedem Lauf der Suiten `runtime-a` und `runtime-b` nur: ADR 0002 ist angenommen, und der Arbeitsbaum ist außerhalb von `perf/results` sauber (`git status --porcelain -- . ":(exclude)perf/results"` leer; der Ordner ist ausgenommen, weil dort während einer Messreihe Dateien entstehen). Die Suite `rechenkern` hängt nicht an Aufgabe 16; dort prüft `perf/scripts/measure-netlimit.sh` (Aufgabe 31) dieselbe Bedingung am Arbeitsbaum und verlangt einen grünen `BudgetsFrozenTest`. Für die GANTT-Schwelle gilt dieselbe Bauart mit `thresholdsSha256`, ADR 0005, dem Datum von `startedAt` in UTC und `web/perf/node/thresholdsFrozen.test.ts` (Aufgabe 35). `Datum` von ADR 0002 und `decidedAt` in `perf/budgets.json` sind der Tag der Annahme; dasselbe gilt für ADR 0005 und `web/perf/gantt-thresholds.json`.

### ADR (`docs/adr/`)

Dateiname: `docs/adr/NNNN-titel-in-kleinbuchstaben.md`, vierstellige Nummer. Kopf jeder Datei:

```markdown
# ADR NNNN: Titel

- Status: vorgeschlagen | angenommen | ersetzt durch NNNN
- Datum: JJJJ-MM-TT
- Aufgabe: S0-x
- Geprüft von: (Name des menschlichen Prüfers; bei ADR 0001, 0002, 0003 und 0005 der Auftraggeber oder die von ihm benannte Person)

## Kontext
## Entscheidung
## Belege
## Folgen
```

Feste Zuordnung:

| Nummer | Datei | Aufgabe | Inhalt | Geschrieben in |
|---|---|---|---|---|
| 0001 | `0001-versionskombination.md` | S0-1 | Getragene Kombination aus Flowable, Spring Boot, JDK, PostgreSQL; Ergebnis des Rauchtests; Tabelle „Bewusste Abweichungen von der neuesten Version" mit den Ergebnissen der Gegenproben; Entscheidungen JdbcClient, i18next, SPDX-Kennung; Abbruchregel | Aufgabe 3 |
| 0002 | `0002-schwellen-und-lastbudgets.md` | S0-5 | Schwellen zu Bedingung (1) und (2) aus 5.5; Zählregel zu Bedingung (3) mit der Antwort des Auftraggebers zu E2 in der festen Zeile `Antwort des Auftraggebers zu E2: (a)` oder `(b)`; Budgets je Kernoperation (95. und 99. Perzentil), Sperrwartezeit, Rückstand der Outbox; datiert vor der Vergleichsmessung | Aufgabe 15 |
| 0003 | `0003-workflow-laufzeit.md` | S0-6b | Entscheidung A oder B mit den drei Bedingungen aus 5.5 und den Messdateien als Beleg (Gate G1) | Aufgabe 17 |
| 0004 | `0004-netzlimit.md` | S0-8 | Netzlimit je Projekt für die synchrone Rechnung (Gate G2) | Aufgabe 31 |
| 0005 | `0005-gantt-schwelle-bedienbar.md` | S0-9 | Schwelle für „bedienbar" bei 5 000 Arbeitspaketen (Scrollen, Ziehen, erste Darstellung); datiert vor dem Spike | Aufgabe 35 |
| 0006 | `0006-gantt-bibliothek.md` | S0-9 | Ergebnis des Spikes gegen ADR 0005; SVAR-MIT-Kern bleibt oder wird ersetzt | Aufgabe 38 |

`docs/adr/README.md` mit Vorlage und dieser Tabelle legt Aufgabe 1 an.

Absatz „Grenzen der Messung", wörtlich unter „Folgen" in ADR 0002, 0003, 0004 und 0006, im Nachweisbericht und in der Kalibrierung:

> Alle Messungen stammen von einem einzigen Rechner. Die Profile S und M sind Container- und JVM-Grenzen auf diesem Rechner, keine getrennte Hardware. Datenträger: (Art laut `lsblk -d -o NAME,ROTA,MODEL` zum Zeitpunkt der Messung). Die Werte sind auf andere Hardware nicht übertragbar. Sie belegen den Vergleich der Varianten und das Einhalten der Budgets auf diesem Rechner.

Die Datenträgerart steht in ADR 0002. Der Nachweisbericht wird erzeugt (`GateReport.document`, Aufgabe 17) und schreibt an ihrer Stelle `Datenträger: siehe ADR 0002, Abschnitt „Folgen".`; die Kalibrierung (Aufgabe 40) übernimmt die Art aus ADR 0002.

## Stand am 2026-12-06

**Nachtrag 2026-12-06, 20:07 Uhr:** ADR 0001 ist angenommen (Versionen des BOM, Kotlin 2.4.21). E1, E2 (b), E6, E7 und E9 stehen in `docs/vorlagen/entscheidungen-vor-beginn.md`, die Antwort zu E2 auch in `docs/vorlagen/g1-bedingung-3.md` (Zusage im Chat, eingetragen durch Claude im Auftrag des Auftraggebers). Die Wartepunkte 1 und 4 sind damit erledigt; Angaben „mündlich zugesagt" in diesem Abschnitt sind überholt. Welle 2 beginnt.

**Nachtrag 2026-12-06, 20:45 Uhr:** Welle 2 ist gebaut und gegengeprüft (Aufgaben 7 bis 10 auf `spur/a2`, Aufgabe 19 auf `spur/c3`; `:app:test` und `:app:integrationTest` grün). Am 2026-12-06 hat der Auftraggeber Aufgabe 8 (Trigger, `cbcd402`), Aufgabe 10 (Rechte-SQL, `e3970b7`), Aufgabe 19 (`StatusProjector`, `ab466cc`) und den Ausdrucksprüfer (Aufgabe 27, Schritt 16) geprüft, ohne Befunde (im Chat bestätigt, eingetragen durch Claude); Welle 2 ist in `main`. Abweichung, jetzt in die Aufgabentexte übernommen: PostgreSQL 18.7 meldet das Löschen gegen einen Fremdschlüssel mit `ON DELETE RESTRICT` als SQLSTATE `23001`, nicht `23503`. Folgepunkt für S1-1b (Entscheidung des Auftraggebers): Schutz gegen direkte Änderungen an `security_level.rank` und `security_level.project_id` (Roadmap, Abschnitt 9).

**Nachtrag 2026-12-07 (Spur c5):** Entscheidung des Auftraggebers im Chat: Zeigt `statusMapping` bei einer Migration auf einen End-Status der Zielversion, wird das Ticket nicht umgestellt; neues Ergebnis `BLOCKED_END_STATUS` (Aufgabe 23, Festlegung 4a). Vorher stellten A und B das Ticket in diesem Fall mit `MIGRATED` um (rot gesehen in allen neuen Tests). Umgesetzt in `EngineWorkflowRuntime`, `TableWorkflowRuntime` und `BatchWorkflowMigrationJob` (`blocked`), belegt durch drei Vertragstests je Variante (jetzt 30) und den Fehlerfall F6 in `MigrationErrorCases` (A 6, B 5 Methoden). Folge für die Zählung zu Bedingung (3): Nach der Zählregel des Plans steht es jetzt A = 6, B = 5, der Unterschied hängt weiter allein an F5; nach der Antwort (b) zu E2 (Ergebnisarten) hat jede Variante drei Ergebnisarten (`BLOCKED_STATUS_MISSING`, `BLOCKED_END_STATUS`, `FAILED`). Die Stoppregel aus Aufgabe 23, Schritt 11 („andere Zählung als A = 5, B = 4") ist damit dem Wortlaut nach berührt: Die Vorlage `docs/vorlagen/g1-bedingung-3.md` nennt im Sachverhalt noch vier gemeinsame Fälle; Berichtigung und neue Vorlage vor der Annahme von ADR 0002 liegen beim Auftraggeber. Einzelheiten in `docs/nachweise/migration-fehlerfaelle.md`, Abschnitt (a). Der Test `today's count under answer (a) is five for A and four for B` aus Aufgabe 16 gilt nur bei Antwort (a) und müsste dann 6 und 5 erwarten.

**Nachtrag 2026-12-07:** Die Basismessung wird wiederholt. Grund: Poolsättigung. Hikari lief mit 10 Verbindungen gegen 25 virtuelle Benutzer (S) und 100 (M), und der `LockWaitSampler` hielt eine davon. Das 95. Perzentil lag bei 10 bis 50 s, auf M endeten etwa 9 % der Operationen mit `Connection is not available`. Entscheidung des Auftraggebers im Chat: „Pool fixen, neu messen". Die Messung vom 2026-12-06 bleibt als Fehlversuch im Repository (`perf/results/2026-12-06/FEHLVERSUCH.md`). Auf `spur/b3` sind Poolgröße, `max_connections` und die Verbindung des Samplers festgelegt, dazu ein Teilindex für `gantt.load` (Aufgabe 14, Nachtrag 2026-12-07). Die neue Basismessung (Aufgabe 14, Schritte 14 bis 16) liegt auf `spur/b3` in `perf/results/2026-12-07` (Commit `b1b9c3e`, gemessen an `fc0b663`): keine Fehler mehr, aber `board.load`, `workitem.count` und `gantt.load` im 95. Perzentil bei 27 bis 65 s (S) und 57 bis 141 s (M), weil die CPU von PostgreSQL nicht reicht. Ob sie als Basismessung für Aufgabe 15 gilt, entscheidet der Auftraggeber, ebenso JIT und Lastprofil.

**Nachtrag 2026-12-07, Welle 3 in `main`:** Spur c4 (Aufgaben 20 bis 24, Merge `814416b`), Spur c5 (`BLOCKED_END_STATUS`, Merge `4b3a4fa`) und Spur b3 (Aufgaben 12 bis 14, Merge `576078e`) sind zusammengeführt, jeweils nach Abnahme durch den Auftraggeber im Chat. Entscheidungen vom 2026-12-07: (1) Die wiederholte Basismessung (`b1b9c3e`, `perf/results/2026-12-07`) gilt als Basis für Aufgabe 15; JIT bleibt beim Standard. Der Befund „schwere Lesevorgänge mit Rechteprüfung sind CPU-gebunden" steht als Risiko in der Roadmap (Abschnitt 9) und ist Eingabe für ADR 0002. (2) Nach F6 greift die Stoppregel nach Aufgabe 23 dem Wortlaut nach (A = 6, B = 5): Der Sachverhalt in `docs/vorlagen/g1-bedingung-3.md` ist berichtigt und wird vor der Annahme von ADR 0002 neu vorgelegt. Offen in Stufe 0: Aufgaben 15 bis 17 und 31 (Welle 4, warten auf E3, E4 und die erneute Bestätigung zu E2), 37 und 38 (warten auf ADR 0005), 39 Schritt 6 (E8), 40. Die Tabelle unten zeigt den Stand vom 2026-12-06 und ist durch die Nachträge überholt.

**Nachtrag 2026-12-07 (Spur e5, ADR 0005 berichtigt):** ADR 0005 bleibt „vorgeschlagen". `minSamples` von `gantt.initial_render` ist 20 statt 10 (je Lauf 20 Ladevorgänge), in ADR, Schwellendatei und Aufgaben 35 und 38; Aufgabe 37 nennt keine Zahl. Neu ist der Prüftest `web/perf/node/thresholdsSampling.test.ts` (Nearest-Rang unter `minSamples`, Ladevorgänge im ADR gleich `minSamples`). Ergänzt im ADR: Nearest Rank, `errors`, Eckdaten von `testbox`, Begründung der Zahlen. Zehn Punkte aus der Fremdprüfung stehen im ADR unter „Offene Punkte zur Annahme", je mit Empfehlung (darunter `maxMs` 100, `p50Ms` 18, `drag_drop`, Folge nach `maxInvalidSeries`, 90. Perzentil statt `minSamples` 20); entschieden ist davon keiner. Aufgabe 38, Ablauf Punkt 5 zählt jetzt Bildabstände statt Bilder (Befund agy, Runde 4). Wartepunkt 2 unten bleibt offen, ohne den Befund zu `minSamples`. `thresholdsFrozen.test.ts` bleibt bis zur Annahme rot (3 von 4 Tests).

**Nachtrag 2026-12-08 (Spur e5, ADR 0005 angenommen):** Entscheidung E5 des Auftraggebers im Chat: „Annehmen mit allen Empfehlungen" (eingetragen durch Claude in ADR 0005 und `docs/vorlagen/entscheidungen-vor-beginn.md`, `Geprüft von: MR (Auftraggeber)`, `Datum` und `decidedAt` 2026-12-08). Alle zehn offenen Punkte sind nach Empfehlung entschieden, der Abschnitt „Offene Punkte zur Annahme" ist gestrichen: `maxMs` 100 und neues `p50Ms` 18 bei `gantt.scroll_frame` und `gantt.drag_frame`; neue Operation `gantt.drag_drop` (`minSamples` 20, `p95Ms` 200, `maxMs` 500; 20 gezogene Balken je Lauf); Folge nach `maxInvalidSeries`; kalt nur für die erste Darstellung; übrige Punkte ohne Änderung der Zahlen. Nachgezogen: Kopf („Messdateien"), Aufgaben 35, 37 (Schritt 1: 5 Tests) und 38 (`ViolationMetric` `'p50'`, `evaluate.test.ts`, Ablauf Punkte 2 und 6, Tabellenvergleich jetzt in `thresholdsSampling.test.ts`). Die Schwellendatei ist eingefroren, SHA-256 `5d3e6c5dae70f86b938996dcfcfe12f4dcc81a91940a18ce0869a9536fd9cd38`, geprüft vom neuen fünften Test in `thresholdsFrozen.test.ts`. Wartepunkt 2 ist damit erledigt; `thresholdsFrozen.test.ts` (5 Tests) und `thresholdsSampling.test.ts` (3 Tests) sind grün, ebenso `pnpm --dir web test`. Aufgabe 37 ist frei.

**Nachtrag 2026-12-08, Annahmen:** ADR 0002 (Aufgabe 15, Merge `06a54ae`) und ADR 0005 (Aufgabe 35 Schritte 5 und 6, Merge `1f8b86a`) sind vom Auftraggeber im Chat angenommen und durch Claude eingetragen; E4 und E5 stehen in `docs/vorlagen/entscheidungen-vor-beginn.md`. `thresholdsFrozen.test.ts` ist damit grün. Frei sind jetzt die Aufgaben 16, 17 (nach 16), 31 und 37 (danach 38). Offen bleiben E8 (Aufgabe 39, Schritt 6), E10 und Aufgabe 40. Die Tabelle unten und die Wartepunkte vom 2026-12-06 sind durch diesen und die vorigen Nachträge überholt.

Dieser Abschnitt hält den Fortschritt fest. Er ändert keine Aufgabe, keine Vorbedingung und keine Entscheidung. Quellen: `git log` auf `main` (Stand `5e9f6dc`), `docs/nachweise/stufe-0-ist-aufwand.md`, `docs/nachweise/sicherheitspruefungen.md`, `docs/nachweise/fremdpruefung-welle-1.md`, `docs/adr/`.

Welle 1 ist umgesetzt und in `main` zusammengeführt. Sie lief in vier Spuren, jede in einem eigenen Git-Worktree: Spur a (Aufgaben 2, 3, 5, 6, 11, Merge `09485e8`), Spur c1 (18, 25, 26, Merge `26ac0af`), Spur c2 (28 bis 30, Merge `2171029`), Spur d (32 bis 35, Merge `6a4bd75`). Die Aufgaben 1 und 4 liegen davor, Aufgabe 27 danach direkt auf `main`.

| Aufgabe | Paket | Stand | Beleg | Wartet auf |
|---|---|---|---|---|
| 1 | S0-1 | fertig | `26cfe81` | E1 schriftlich (Vorbedingung von Aufgabe 1; bisher nur mündlich zugesagt) |
| 2 | S0-1 | fertig | `d5af717` | – |
| 3 | S0-1 | fertig; ADR 0001 am 2026-12-06 angenommen (BOM-Versionen, Kotlin 2.4.21) | `c140fff`, `8cbc628` | Schritt 14: Annahme von ADR 0001 (E6, E7) |
| 4 | S0-1 | fertig | `2b966dd`, `25efa9c` | – |
| 5 | S0-1 | fertig | `b985c7d` | – |
| 6 | S0-1 | fertig | `d09fb2f` | – |
| 7 bis 10 | S0-2 | offen, freigegeben (Welle 2) | – | – |
| 11 | S0-4 | fertig, vor Aufgabe 10 (E9 mündlich zugesagt) | `f9f4fae`, `a952b25`, `a441294`, `ab91a16`, `98f0107` | – |
| 12 bis 14 | S0-4 | offen | – | Aufgabe 12: Aufgabe 10 |
| 15 | S0-5 | offen | – | Aufgabe 14; E2 bis E4 |
| 16, 17 | S0-6b | offen | – | Aufgaben 15, 24 und 31 |
| 18 | S0-6a | fertig, vor Aufgabe 6 (E9 mündlich zugesagt) | `89051c6` | – |
| 19 bis 24 | S0-6a | offen | – | Aufgabe 19: Aufgabe 8 |
| 25, 26 | S0-7 | fertig; Aufgabe 25 vor Aufgabe 6 (E9 mündlich zugesagt) | `4031c62`, `31b3e77`, `116b1b1`, `67f65e7`, `bbebf8a` | – |
| 27 | S0-7 | fertig bis auf Schritt 16; Code liegt in `main`, der Vermerk steht auf „ausstehend" | `709d12f`, `33c76af`, `f905b3f`, `8bc0f3f` | Schritt 16: menschliche Prüfstunde |
| 28 bis 30 | S0-8 | fertig, vor Aufgabe 15 (E9 mündlich zugesagt) | `3f74928`, `dbbdb11`, `b03bf84`, `7f13a74`, `45891e2`, `2d8729b` | – |
| 31 | S0-8 | offen | – | Aufgabe 15 (ADR 0002) |
| 32 bis 34 | S0-3 | fertig; Aufgabe 32 vor Aufgabe 6 (E9 mündlich zugesagt) | `13a37cf` bis `14e0602`, `08095bd` | – |
| 35 | S0-9 | fertig bis auf die Schritte 5 und 6; ADR 0005 steht auf „vorgeschlagen" | `e5a6787` | Schritt 5: Annahme von ADR 0005 (E5) |
| 36 | S0-9 | fertig (Welle 2, Spur d2, Merge `bec51c1`) | `0f4500e`, `0cc9b37` | – |
| 37, 38 | S0-9 | offen | – | Aufgabe 37: Annahme von ADR 0005 |
| 39 | S0-10 | Schritte 1 bis 5 fertig (Welle 2, Spur e, Merge `eb58738`); Schritt 6 offen | `52f1549` | Schritt 6: E8 (Beauftragen durch den Auftraggeber) |
| 40 | Abschluss | offen | – | Aufgaben 1 bis 39 |

Hinweise zum Stand:

- Die Datei zum Ist-Aufwand führt auch die Aufgaben 3, 27 und 35 mit Abschlussdatum, obwohl ihr menschlicher Schritt offen ist. Sie hat 18 Zeilen mit zusammen 0,22 Personentagen. Gezählt ist nur die Laufzeit des KI-Agenten (Stunden ÷ 8); der menschliche Prüfaufwand fehlt noch (Globale Vorgaben, Ist-Aufwand).
- Bis zur Annahme von ADR 0005 sind drei der vier Tests in `web/perf/node/thresholdsFrozen.test.ts` rot (Commit `e5a6787`). Nach `web/vite.config.ts` gehören sie zu `pnpm --dir web test` und damit zum Skript `ci` und zu `./ci.sh` (Aufgabe 35, Schritt 6).
- Die Arbeitsregel „menschliche Prüfung vor dem Merge" (Globale Vorgaben, Arbeitsregeln) ist für den Ausdrucksprüfer nicht eingehalten: `f905b3f` liegt in `main`, die Zeile in `sicherheitspruefungen.md` steht auf „ausstehend".
- Die Fremdprüfung (`docs/nachweise/fremdpruefung-welle-1.md`) ersetzt keine menschliche Prüfung und keine Annahme eines ADR.

**Wartepunkte beim Auftraggeber:**

1. ADR 0001 annehmen (Aufgabe 3, Schritt 14; E6, E7). Das sperrt Aufgabe 7 und damit die Kette 7 → 8 → 9 → 10 → 12 → 13 → 14 → 15 und über Aufgabe 19 den Spike S0-6a. Dazu gehört die Frage, ob Versionen aus den grünen Gegenproben (Lauf 1 bis 3 in ADR 0001) übernommen werden und ob die Befunde der Stufe low aus der Fremdprüfung eingearbeitet werden.
2. ADR 0005 annehmen (Aufgabe 35, Schritt 5; E5). Vorher zu klären: Bei `minSamples` 10 ist das 95. Perzentil nach Nearest Rank gleich dem größten Wert (Rang `ceil(0,95 · 10) = 10`), `maxMs` 3000 greift also nie allein. Dazu die fachlichen Fragen der Fremdprüfung zu `maxMs`, `p50Ms` und weiteren Operationen. Das sperrt Aufgabe 37.
3. Prüfstunde am Ausdrucksprüfer (Aufgabe 27, Schritt 16) mit Vermerk in `docs/nachweise/sicherheitspruefungen.md`.
4. Schriftliche Eintragung der mündlich zugesagten Entscheidungen in `docs/vorlagen/entscheidungen-vor-beginn.md` (Abschnitt „Entscheidungen des Auftraggebers vor Beginn").
5. E8 besetzen: Wer beauftragt die Lizenzprüfung bpmn-js und bei wem? Das sperrt Aufgabe 39, Schritt 6.
6. Kleinfragen 1, 2, 4 und 5 aus der Fremdprüfung (Kotlin-Flag, Suche nach `peer` in `check-peers.sh`, Lizenzregel nur für direkte Abhängigkeiten, Patch-Updates). Jede ändert Plan, Version oder Regel.
7. Die Stellen in diesem Plan, die als „Vorschlag, Entscheidung des Auftraggebers" markiert sind: Lizenzregel und Ist-Aufwand (Globale Vorgaben), Kotlin-Flag (Versionen), `minSamples` in ADR 0005 (Aufgabe 35), E9 in der Abschlussprüfung (Abschluss von Stufe 0).

Aufgabe 36 und die Schritte 1 bis 5 von Aufgabe 39 sind seit Welle 2 erledigt. Ohne den Auftraggeber kann damit keine Aufgabe mehr weiterlaufen. Alle anderen offenen Aufgaben hängen mittelbar an ADR 0001 oder ADR 0005. Die Reihenfolge der offenen Aufgaben steht im Abschnitt „Ausführung in Wellen".

## Aufgabenübersicht

Eine Aufgabe ist die kleinste Einheit mit eigenem Testzyklus, die ein Prüfer getrennt abnehmen oder ablehnen kann. Die Nummernbereiche je Gruppe sind fest.

**Gruppe A (Aufgaben 1 bis 10): S0-1 und S0-2**

| Nr. | Titel | Kürzel | Vorbedingung |
|---|---|---|---|
| 1 | Repository, Gradle-Build und Versionskatalog; leere Anwendung mit einem Unit-Test; `LICENSE`, `docs/adr/README.md`, `docs/vorlagen/` | S0-1 | E1 |
| 2 | Testgerüst mit echter PostgreSQL: `PostgresTestBase`, Flyway-Start, Tasks `test` und `integrationTest` | S0-1 | 1 |
| 3 | Versionskombination verifizieren: Flowable-Rauchtest auf JDK 25 und PostgreSQL 18.7, Start auf leerer und bestehender Datenbank; Gegenprobe neueste Versionen; ADR 0001 mit Abweichungstabelle und Abbruchregel | S0-1 | 2 |
| 4 | Modulgrenzen im Build: Paketgerüst der sieben Module, `org.protrack.common`, `ModuleBoundaryTest` (Spring Modulith und ArchUnit) | S0-1 | 1 |
| 5 | Tabellenbesitz im Build: `TableOwnershipTest` mit Gegenprobe durch absichtlich verletzende Beispieldateien | S0-1 | 2, 4 |
| 6 | `ci.sh` mit Unterbefehlen und Versionsprüfung (`tools/version-report.sh`, `pnpm outdated`) | S0-1 | 2 |
| 7 | Tabellen von `identity` und `project`: Benutzer, Gruppen, Rollen, Berechtigungen, Sichtbarkeitsstufen | S0-2 | 3, 5, E6 |
| 8 | Die vier Arbeitspaket-Tabellen mit Hilfstabellen, Revision je Teiltabelle und Datenbank-Invarianten | S0-2 | 7 |
| 9 | Leseviews `_v1` je Modul und `ViewContractTest` | S0-2 | 8 |
| 10 | Rechteprüfung in SQL: `AccessPredicate`, `WorkItemQueries.list` und `count`, Angriffstests | S0-2 | 9 |

**Gruppe B (Aufgaben 11 bis 17): S0-4, S0-5, S0-6b**

| Nr. | Titel | Kürzel | Vorbedingung |
|---|---|---|---|
| 11 | Modul `perf` und Messdatei-Format | S0-4 | 2 |
| 12 | Datengenerator | S0-4 | 10, 11 |
| 13 | Lasttreiber und Kernoperationen ohne Engine | S0-4 | 6, 12 |
| 14 | Hardwareprofile, Messskripte und Basismessung | S0-4 | 13 |
| 15 | ADR 0002 und `perf/budgets.json`; Einfrieren über Hash | S0-5 | 14, E2 bis E4 |
| 16 | Vergleichsmessung A gegen B bei 1 Mio. offenen Tickets | S0-6b | 15, 24 |
| 17 | Auswertung nach der Regel aus 5.5, ADR 0003, Nachweisbericht | S0-6b | 16, 31 |

**Gruppe C (Aufgaben 18 bis 31): S0-6a, S0-7, S0-8**

| Nr. | Titel | Kürzel | Vorbedingung |
|---|---|---|---|
| 18 | `WorkflowModel` mit Status und Transitionen | S0-6a | 4 |
| 19 | `StatusProjector` als einzige Schreibstelle für `status_id`, mit Revision; `WorkflowModelRegistry` mit `ModelRule` | S0-6a | 8, 18 |
| 20 | Variante B: `TableWorkflowRuntime`; Vertragstest mit 16 Fällen, darunter Nebenläufigkeit und Planzeile ohne Sperre | S0-6a | 19, 26 |
| 21 | Variante A: BPMN-Erzeugung aus `WorkflowModel` und `EngineWorkflowRuntime` | S0-6a | 3, 19, 20, 26 |
| 22 | Gegenproben zur Status-Invariante (Nebenläufigkeit, Planzeile ohne Sperre) für A und B | S0-6a | 20, 21 |
| 23 | Migrationsauftrag für einfache Workflows: Blocker, Stapel, `MigrationErrorCasesTest` | S0-6a | 22 |
| 24 | Wechsel „Workflow erhält Timer": Instanzen für offene Tickets, Timer feuert als Transition | S0-6a | 23 |
| 25 | Ausdrucksprüfer: Zerlegung in den Syntaxbaum nach Positivliste | S0-7 | 4 |
| 26 | Ausdrucksprüfer: Auswertung über `ConditionContext` | S0-7 | 25 |
| 27 | Angriffstests je abgelehnter Form und Ersatz des Expression-Managers der Engine | S0-7 | 3, 26 |
| 28 | Rechenkern: `ProjectCalendar` mit Arbeitsminuten, ArchUnit-Regel für `planning.core` | S0-8 | 4, 15 |
| 29 | Rechenkern: `computePlan` mit Vorwärts- und Rückwärtsrechnung und Zykluserkennung | S0-8 | 28 |
| 30 | Rechenkern: Property-Tests (keine Zyklen, Vorgänger vor Nachfolger, Idempotenz) | S0-8 | 29 |
| 31 | Netzlimit messen und ADR 0004 | S0-8 | 11, 15, 30 |

**Gruppe D (Aufgaben 32 bis 39): S0-3, S0-9, S0-10**

| Nr. | Titel | Kürzel | Vorbedingung |
|---|---|---|---|
| 32 | `web/`-Gerüst mit pnpm, Vite, TypeScript, ESLint, Prettier, Vitest, Playwright und Skript `ci` | S0-3 | 1 |
| 33 | Übersetzungsgerüst mit i18next, Katalog Deutsch und Fehler bei fehlendem Schlüssel | S0-3 | 32 |
| 34 | Prüfung „kein fester Text im Code" für `web/src` | S0-3 | 33 |
| 35 | ADR 0005 – Schwelle für „bedienbar" mit Zahlen je `gantt.*`-Operation, datiert vor dem Spike; Wächtertest `thresholdsFrozen.test.ts` zuerst | S0-9 | 32 |
| 36 | GANTT-Adapter – `types.ts`, `makeSampleProject`, Import-Sperre für die Bibliothek | S0-9 | 32 |
| 37 | `GanttChart` mit SVAR React Gantt hinter dem Adapter, Meldung von `onTaskMove` | S0-9 | 33, 35, 36 |
| 38 | Messung mit 5 000 Arbeitspaketen (erste Darstellung, Scrollen, Ziehen) und ADR 0006 | S0-9 | 11, 35, 37 |
| 39 | Auftrag Lizenzprüfung bpmn-js als Dokument | S0-10 | – |

**Abschluss (Aufgabe 40, steht im Teil „Abschluss von Stufe 0")**

| Nr. | Titel | Kürzel | Vorbedingung |
|---|---|---|---|
| 40 | Kalibrierung und Vorlage zu G5 | Roadmap 2, G5 | 1 bis 39 |

Aufgabe 40: Vorbedingung zusätzlich: Aufgabe 51 (Nachtrag 2026-12-11, Gruppe E).

**Gruppe E (Aufgaben 41 bis 51): Nacharbeit Lesewege, G3 (Nachtrag 2026-12-11; Schritte in `docs/superpowers/plans/2026-12-10-g3-nacharbeit-lesewege.md`)**

| Nr. | Titel | Kürzel | Vorbedingung |
|---|---|---|---|
| 41 | Planänderung und Entscheidungsvorlage: neue Gruppe E, Wortlaut im Kopf, Ablöseregel, ADR-Form | S0-4/S0-6b | – |
| 42 | Ablösemarkierung im Auswertewerkzeug, Completeness-Tests, ADR-0003-Tests auf die alte Reihe binden | S0-4 | 41, E-G3-1 |
| 43 | Diagnosewerkzeug: Ergebnisziel, Sperrprotokoll, generische Pläne, `cpu.stat`, Diagnose-Start | S0-4 | 41 |
| 44 | Diagnoselauf am heutigen Stand, Kosten von `migrate_batch` und leichten Operationen, Streuung (Tor 1) | S0-4 | 43, E-G3-6 |
| 47 | Plan-Form-Tests für board, count, gantt, get, list – rot vor 45 (Tor 2 nach 45/46) | S0-4 | 44 |
| 45 | Rechteprädikat ohne Korrelation (sicherheitskritisch) | S0-2 | 47 Schritt 1–3, E-G3-4 |
| 46 | Indizes in den Besitzer-Modulen und `openTickets` indexfähig | S0-2/S0-6a | 44 |
| 48 | Probelauf auf `arch-1m`, nicht gewertet (Tor 3) | S0-4 | 45, 46, 47 in `main`, Vermerk aus 45 |
| 49 | Schreibwege, nur bei Beleg: Zählerweg und `statusBelongsToVersion` | S0-4/S0-6a | 44 oder 48 mit Beleg, E-G3-5 |
| 50 | Neue Messreihe baseline, runtime-a, runtime-b; Markierungen; `evaluate` | S0-4/S0-6b | 42, 48 bestanden, E-G3-2 |
| 51 | ADR 0007, Anschluss an Aufgabe 40 und Roadmap | S0-6b | 50 |

Die Reihenfolge der Zeilen ist die Ausführungsreihenfolge; die Nummern bleiben, damit Verweise stabil sind. „E-G3-1" bis „E-G3-7" verweisen auf `docs/vorlagen/entscheidungen-vor-beginn.md` und auf den Abschnitt „Offene Entscheidungen des Auftraggebers" in `docs/superpowers/plans/2026-12-10-g3-nacharbeit-lesewege.md`. Neues ADR der Gruppe: `docs/adr/0007-g3-nach-nacharbeit-lesewege.md` (ADR 0006 bleibt Aufgabe 38 vorbehalten); ADR 0003 bleibt angenommen und unverändert.

Reihenfolge der Messkette nach Messregel 1: Aufgabe 14, dann 15, dann 16. Aufgaben 18 bis 24 dürfen vor Aufgabe 15 beginnen (die Roadmap erlaubt das für S0-6a). Die Roadmap setzt S0-8 hinter S0-5; deshalb trägt Aufgabe 28 die Vorbedingung 15. Technisch hängt nur die Messung in Aufgabe 31 am Budget. Ob die Aufgaben 28 bis 30 vorgezogen werden dürfen, entscheidet der Auftraggeber (E9); ohne seine Zusage gilt die Tabelle. Stand 2026-12-06: E9 ist mündlich zugesagt, die schriftliche Eintragung steht aus (Abschnitt „Stand am 2026-12-06"). Die Vorbedingungen der Tabelle sind technische: Die Aufgaben 11, 18, 25 und 32 nennen nur, woran sie hängen, und könnten damit beginnen, bevor ihr Vorgängerpaket der Roadmap (S0-2 beziehungsweise S0-1) ganz abgeschlossen ist. Auch das steht unter E9; ohne Zusage beginnt 11 erst nach Aufgabe 10, und 18, 25 und 32 beginnen erst nach Aufgabe 6. Aufgabe 7 beginnt erst, wenn ADR 0001 angenommen ist (E6). Aufgabe 21 braucht den Vertragstest aus Aufgabe 20, Aufgabe 13 den Einstieg `./ci.sh perf-smoke` aus Aufgabe 6, Aufgabe 37 das Übersetzungsgerüst aus Aufgabe 33. Aufgabe 40 liest die Ist-Aufwand-Zeilen aller Aufgaben 1 bis 39. Aufgabe 37 beginnt erst, wenn ADR 0005 aus Aufgabe 35 angenommen ist. „E1" bis „E10" verweisen auf den Abschnitt „Entscheidungen des Auftraggebers vor Beginn".

## Ausführung in Wellen

Stand: 2026-12-06. Dieser Abschnitt ordnet die offenen Aufgaben in Wellen. Er ändert keine Vorbedingung der Aufgabenübersicht und nicht die Reihenfolge der Roadmap. Eine Spur ist eine Folge von Aufgaben in einem eigenen Git-Worktree. Eine Welle endet an einem Wartepunkt beim Auftraggeber oder beim Prüfer.

**Welle 1 (abgeschlossen, in `main`):** Aufgaben 1 bis 6, 11, 18, 25 bis 30 und 32 bis 35, in den Spuren a, c1, c2 und d (Abschnitt „Stand am 2026-12-06"). Die Aufgaben 11, 18, 25, 28 bis 30 und 32 liefen vor dem Abschluss ihres Vorgängerpakets der Roadmap. Grundlage war die mündliche Zusage des Auftraggebers zu E9; der schriftliche Eintrag steht aus.

**Wartepunkt vor Welle 2 (Auftraggeber):**

- ADR 0001 annehmen. Erst dann beginnt Aufgabe 7 (E6). Offen dazu laut Fremdprüfung: Kotlin 2.5.0 und JDBC-Treiber 42.7.15 übernehmen oder bei der BOM bleiben; die Befunde zu ADR 0001 einarbeiten lassen oder nicht.
- E1, E2, E6, E7 und E9 schriftlich in `docs/vorlagen/entscheidungen-vor-beginn.md` eintragen.
- Menschliche Prüfung des Ausdrucksprüfers (Aufgabe 27, Schritt 16). Sie sperrt keine Aufgabe. Ihre Abbruchregel hält aber die Aufgaben 20 bis 24 an. Sie sollte deshalb vor Aufgabe 20 liegen.

**Welle 2 (nach Annahme von ADR 0001):**

| Spur | Aufgaben | Wartet auf |
|---|---|---|
| A Schema und Rechte | 7 → 8 → 9 → 10 | Vermerk mit `Reviewed-by:` in 8 und 10 vor dem Merge |
| C Workflow | 19, sobald 8 in `main` ist | Vermerk zum `StatusProjector` vor dem Merge |
| D GANTT | 36 | – |
| E Lizenz | 39, Schritte 1 bis 5 | Schritt 6 wartet auf E8 |

Die Aufgaben 36 und 39 (Schritte 1 bis 5) hängen an nichts Offenem und können schon vor der Annahme von ADR 0001 laufen. Die Aufgaben 37 und 38 hängen nur an 33, 35, 36 und an der Annahme von ADR 0005 (E5). Ist ADR 0005 angenommen, laufen sie in Spur D direkt nach 36, sonst in Welle 4. Vor der Annahme liegt der bestätigte Befund der Fremdprüfung: Bei `minSamples` 10 ist das 95. Perzentil gleich dem Maximum. Die Korrektur entscheidet der Auftraggeber. Nachtrag 2026-12-07: Auf `spur/e5` ist `minSamples` 20 als Vorschlag eingearbeitet; die übrigen Punkte stehen im ADR unter „Offene Punkte zur Annahme".

**Welle 3 (nach Merge von 10 und 19 mit Vermerk):**

| Spur | Aufgaben | Wartet auf |
|---|---|---|
| B Messkette | 12 → 13 → 14 | – |
| C Workflow | 20 → 21 → 22 → 23 → 24 | Stopp nach Aufgabe 23, wenn die Zählung von A = 5, B = 4 abweicht (Vorlage zu E2) |

Aufgabe 16 braucht 15 und 24. Spur C sollte deshalb vor dem Ende der Basismessung (Aufgabe 14) fertig sein. Sonst wartet die Vergleichsmessung.

**Wartepunkt vor Welle 4 (Auftraggeber):** E3 und E4 entscheiden, E2 schriftlich eintragen. Danach Aufgabe 15 und die Annahme von ADR 0002.

**Welle 4:** Aufgabe 15, dann 31 und 16 (beides Messläufe, also nacheinander, siehe unten), dann 17; dazu 37 und 38, falls noch offen. Aufgabe 40 ist die letzte Aufgabe. Sie braucht die Ist-Aufwand-Zeilen der Aufgaben 1 bis 39.

**Nachtrag 2026-12-11, Gruppe E (Nacharbeit Lesewege, G3):** Nach ADR 0003 (G3 verletzt) folgen die Aufgaben 41 bis 51. Ihre Wellen, Spuren (j1 Auswertung: 41 → 42; j2 Diagnose: 43 → 44, `testbox` exklusiv für 44; j3 Rechte: 47 rot → 45 → 47 Tor 2 in einem Zweig; j4 Indizes: 46 nach 44), Tore 1 bis 3, Abbruchregeln und Aufräumregeln stehen in `docs/superpowers/plans/2026-12-10-g3-nacharbeit-lesewege.md`, Abschnitt „Ausführung in Wellen". Wartepunkt beim Auftraggeber: E-G3-1 bis E-G3-4 und E-G3-6. Ohne E-G3-1 und E-G3-2 beginnt Aufgabe 50 nicht, ohne E-G3-4 wird Aufgabe 45 nicht nach `main` übernommen. Aufgabe 40 beginnt erst nach Aufgabe 51 mit `Ergebnis G3: gehalten`. Die Regeln unten gelten weiter; Zielverzeichnisse auf `testbox` heißen `~/work/protrack-j<n>`.

**Ausführung auf testbox:**

- Alle Läufe von Gradle, pnpm, Testcontainers und Playwright laufen über `tb-run` auf `testbox`, wie in Welle 1. Das gilt auch für einzelne Tests, solange mehrere Spuren laufen.
- Jede Spur hat ein eigenes Zielverzeichnis, zum Beispiel `testbox:work/protrack-a/`, und ein eigenes Label `protrack-a:<was>`. Sonst löscht `rsync --delete` einer Spur die Dateien einer anderen.
- Messläufe (Aufgaben 14, 16, 31 und 38) laufen allein. Während einer Messung startet keine Spur dieses Projekts einen Lauf auf `testbox`. Vor dem Start zeigt `tb-status` die Belegung; sie steht im Protokoll der Messung.

**Lehren aus Welle 1:**

- Vor jeder Abgabe `./ci.sh fast` laufen lassen (Unit-Tests und ktlint). Zwei Nacharbeiten betrafen nur den Stil (`bbebf8a`, `2d8729b`).
- Texte in Ausnahmen und Logs sind englisch (Globale Vorgaben, „Keine festen Texte im Code"). Nacharbeit `45891e2`.
- Paketvorgaben, Signaturen und Testnamen wörtlich aus dem Plan übernehmen und vor der Abgabe vergleichen. Nacharbeiten `116b1b1` (Parameter von `rejects`) und `ab91a16` (nur Pakete `tools.jackson`).
- Sicherheitskritische Teile bleiben auf ihrem Zweig, bis Prüfer und Datum im Vermerk stehen (Globale Vorgaben, Arbeitsregeln). Für den Ausdrucksprüfer ist das in Welle 1 nicht eingehalten: `f905b3f` ist in `main`, der Vermerk ist offen.
- Fremdprüfung früh und gestaffelt einplanen, nicht gebündelt am Ende der Welle. Mammouth hat ein Budget von 1 USD je 3 Stunden; in Welle 1 war es beim ersten Lauf erschöpft. agy führt im nicht interaktiven Modus keine Befehle aus; die Dateien gehören deshalb in den Auftrag. Sicherheitskritische Teile (Aufgaben 8, 10 und 19) zuerst.
- Annahmen des Plans über Werkzeuge vor dem Bau prüfen. Die Annahme zu TypeScript 6 in Aufgabe 32 war falsch (Fremdprüfung, Kleinfrage 3), ebenso die zu `pnpm install --frozen-lockfile` als Peer-Prüfung (Commit `ad3e5d0`).

## Prüfschwerpunkte

Die fünf Eingabeklassen, die das Konzept nahelegt und die am leichtesten ungetestet bleiben, wahrscheinlichste zuerst.

1. **Rechte erst nach der Paginierung oder Aggregation angewendet.** Ein Benutzer ohne ausreichenden `clearance_rank` darf weder in `count` noch als Lücke in einer Keyset-Seite erkennen, dass verborgene Arbeitspakete existieren; ein Benutzer mit zwei Rollen sieht jede Zeile einmal; ein Benutzer ohne Gruppe sieht nichts. Dazu gehört das Kind, das restriktiver als sein Elternteil gesetzt werden soll. Tests in Aufgabe 10 (Abfragen) und Aufgabe 8 (Trigger).
2. **Zwei gleichzeitige Transitionen auf demselben Ticket.** Genau eine gewinnt, die andere endet mit `RevisionConflictException`; danach stimmen `status_id` und der Zustand der Laufzeit überein, und in Variante A gibt es höchstens eine Execution und einen Task. Derselbe Test läuft gegen A und B und ist vor der Umsetzung der jeweiligen Laufzeit rot. Aufgaben 20 bis 22.
3. **Ausdrücke, die die Positivliste über die Schreibweise umgehen.** `${…}` und `#{…}` innerhalb eines Textliterals und außerhalb, Navigation hinter einem Feld (`field.title.class`), Methodenaufruf mit Leerraum vor der Klammer, Bean-Name statt `field.`, Nicht-ASCII-Zeichen und Steuerzeichen, Eingabe mit 501 Zeichen, Rest hinter einem gültigen Ausdruck. Je Form ein Test mit dem erwarteten `RejectionReason`, dazu der Nachweis, dass die Engine nach dem Ersatz des Expression-Managers keinen Ausdruck selbst auswertet. Aufgabe 27 (Parserfälle beginnen in Aufgabe 25).
4. **Kalendergrenzen im Rechenkern.** Dauer 0, Versatz über Wochenende und Feiertag, negativer Versatz (muss `Invalid(NEGATIVE_LAG)` liefern), Bürozeiten über die Zeitumstellung hinweg, Start außerhalb eines Arbeitsfensters, Kalender ohne jede Arbeitszeit (muss `Invalid(CALENDAR_WITHOUT_WORK_TIME)` liefern und darf nicht endlos laufen). Aufgaben 28 und 29.
5. **Migration mit Blockern und Teilfehlern.** Ein Ticket, dessen Status im Ziel fehlt und nicht zugeordnet ist, bleibt auf der alten Version und steht in `blocked`; ein Ticket mit ausführbarem Job ebenso; ein Fehler mitten im Stapel lässt die übrigen Tickets des Stapels umgestellt; beim Wechsel „Workflow erhält Timer" in Variante B entsteht nie eine Instanz ohne passende Zeile in `work_item_workflow` und nie eine Zeile mit `needs_engine`-Version ohne Instanz. Aufgaben 23 und 24.

## Prüfhistorie

Zwei interne Prüfer haben den Plan gegen Konzept und Roadmap gelesen. Danach hat ein externer Leser gegengeprüft (Gemini über `agy`, ohne Shell); sein Gutachten liegt in `docs/review-plan/p1-agy.md`, und jeder Befund wurde am Quelltext der festgelegten Versionen nachgeprüft. Geändert wurde daraufhin: Abweichungen von der neuesten Version stehen in einer eigenen Tabelle mit Gegenprobe und brauchen die Zustimmung des Auftraggebers; Tests, die beim ersten Lauf grün gewesen wären, entstehen jetzt vor dem geprüften Artefakt; Stücke, die erst zu Stufe 1 bis 3 gehören (Erreichbarkeitsprüfung des Modells, Probelauf und Rückwechsel der Migration, manueller Modus, Kalenderausnahmen, drei der sechs Property-Tests), sind gestrichen. Die Einfrierprüfung der Schwellen vergleicht Hashes statt Git-Daten, beide Laufzeit-Varianten werden in jedem Fall vollständig gemessen, die Zählweise von Bedingung (3) liegt als Vorlage beim Auftraggeber, und Aufgabe 40 liefert die Kalibrierung zu G5. Das Gutachten konnte Versionen nur per Websuche prüfen; zwei seiner Versionsangaben (`@svar-ui/react-gantt`, `bpmn-js`) wurden an der Registry widerlegt, zwei Rückstände des Plans (`org.postgresql:postgresql`, Kotlin) hat die Nachprüfung bestätigt.

**Welle 1 (2026-12-06):** Umgesetzt sind die Aufgaben 1 bis 6, 11, 18, 25 bis 30 und 32 bis 35 (Abschnitt „Stand am 2026-12-06"). Alle Läufe von Gradle, pnpm, Testcontainers und Playwright liefen auf `testbox` über `tb-run`, die Spuren parallel in eigenen Git-Worktrees. Danach hat Gemini (über `agy`, Modell Gemini 4 Hydrogen, ohne Werkzeuge, alle Dateien im Prompt) ADR 0001, ADR 0005 und den Ausdrucksprüfer gegengeprüft. Ein erster Durchgang brachte kein Ergebnis: `agy` durfte im nicht interaktiven Modus keine Befehle ausführen, und ein Lauf mit DeepSeek über Mammouth scheiterte am Ausgabenlimit von 1 USD je 3 Stunden. In Runde 3 hat DeepSeek den Ausdrucksprüfer (keine Umgehung, drei Befunde der Stufe low, alle planmäßig) und ADR 0005 geprüft (bestätigt die Befunde von Gemini; neu: Endpunkt der ersten Darstellung und Folge nach `maxInvalidSeries`). Ergebnis in `docs/nachweise/fremdpruefung-welle-1.md`: zum Ausdrucksprüfer keine Befunde; zu ADR 0001 ein Befund zum Beleg von `FlywayStartIT`, den ein voller Lauf von `:app:integrationTest` auf `d6c76fe` ausräumt, und vier Befunde der Stufe low; zu ADR 0005 der Fehler „95. Perzentil gleich größter Wert bei `minSamples` 10", zwei fehlende Definitionen und fachliche Fragen zu den Schwellen; dazu fünf Kleinfragen. Jeder Befund wurde am Plan und am Code nachgeprüft. Die Fremdprüfung ersetzt weder die Prüfstunde aus Aufgabe 27, Schritt 16, noch die Annahme von ADR 0001 und ADR 0005.

Geändert wurde daraufhin am Plan: die Abschnitte „Stand am 2026-12-06" und „Ausführung in Wellen"; Berichtigungen an Stellen, die nachweislich vom umgesetzten Stand abweichen (Datei `sicherheitspruefungen.md` besteht seit Aufgabe 27; Eigenschaft `historyLevel` in Aufgabe 3; strikte Prüfung von TypeScript 6 und `pnpm peers check` in Aufgabe 32; endliche Zahlen im Messdatei-Format; eigener Expression-Manager in Aufgabe 21; nachgeholter Lauf aus Aufgabe 27 in Aufgabe 24; erwartetes Rot bis zur Annahme von ADR 0005; Ist-Aufwand-Zeile von Aufgabe 39 im KI-Anteil; Trailer `Reviewed-by:` in Aufgabe 19). Was eine Regel, eine Version, eine Schwelle oder die Rechenregel der Kalibrierung ändert, steht nur als „Vorschlag, Entscheidung des Auftraggebers" im Text.

## Gruppe A: Aufgaben 1 bis 10 (S0-1 und S0-2)

Schreibweise in dieser Gruppe:

- „lokal" heißt Aufruf auf dem Entwicklerrechner. „testbox" heißt Aufruf über `tb-run` nach den globalen Vorgaben; alle Läufe von `integrationTest` gehören dorthin. `<root>` ist das Wurzelverzeichnis des Repositorys.
- „Kopf" ist der Teil des Plans vor den Aufgabengruppen. Signaturen, die dort unter „Schnittstellen zwischen den Aufgaben" stehen, wiederholt keine Aufgabe.
- Steht eine Testklasse als Tabelle, ist jede Zeile eine Testmethode mit genau diesem Namen. Eine Zahl wie `23505` in der Spalte „Erwartung" heißt `assertSqlState("23505") { … }` um die genannte Handlung (Aufgabe 7).
- Der letzte Commit jeder Aufgabe enthält ihre Zeile `| <Nr.> | <S0-x> | <Personentage> | <Datum> |` in `docs/nachweise/stufe-0-ist-aufwand.md`. Die Datei steht deshalb in jedem letzten `git add`.

---

### Aufgabe 1: Repository, Gradle-Build und Versionskatalog; leere Anwendung mit einem Unit-Test; `LICENSE`, `docs/adr/README.md`, `docs/vorlagen/` (S0-1)

**Vorbedingung:** E1 liegt schriftlich vor (Kopf, Abschnitt „Entscheidungen des Auftraggebers vor Beginn").

**Dateien:**

- Anlegen: `.gitignore`, `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml`, `gradle/wrapper/gradle-wrapper.properties`, `gradle/wrapper/gradle-wrapper.jar`, `gradlew`, `gradlew.bat`, `app/build.gradle.kts`, `app/src/main/kotlin/org/protrack/ProTrackApplication.kt`, `LICENSE`, `README.md`, `docs/adr/README.md`, `docs/vorlagen/entscheidungen-vor-beginn.md`, `docs/vorlagen/g1-bedingung-3.md`, `docs/nachweise/stufe-0-ist-aufwand.md`
- Test: `app/src/test/kotlin/org/protrack/ProTrackApplicationTest.kt`, `app/src/test/kotlin/org/protrack/ToolchainTest.kt`, `app/src/test/kotlin/org/protrack/architecture/RepositoryLayoutTest.kt`

**Schnittstellen:**

- Verbraucht: nichts.
- Liefert:
  - `@SpringBootApplication class ProTrackApplication` und `fun main(args: Array<String>)` in `org.protrack`.
  - Versionskatalog `libs`, wörtlich aus dem Kopf, Abschnitt „gradle/libs.versions.toml".
  - Systemeigenschaften in jedem Test-Task: `protrack.rootDir` (absoluter Pfad von `<root>`) und `protrack.kotlin.version` (Katalogwert `kotlin`; `-Pprotrack.expectKotlin=<x>` ersetzt ihn).
  - Gradle-Tasks `:app:test`, `ktlintCheck`.
  - Zwei Vorlagen an den Auftraggeber mit leeren Antwortfeldern und die Tabelle für den Ist-Aufwand.

**Schritte:**

- [ ] **1. Werkzeuge prüfen.** Auf dem Entwicklerrechner und auf `testbox`: `java -version` (erwartet: `openjdk version "25` und `Temurin`), `node --version` (erwartet: `v26.14.0`), `pnpm --version` (erwartet: `12.26.0`), `docker version` (erwartet: Abschnitt `Server` ohne Fehler). Auf `testbox` zusätzlich `sudo -n true` (erwartet: Exit-Code 0). Fehlt eines, Stopp: erst einrichten.

- [ ] **2. Repository anlegen.** `git init -b main` in `<root>`. `.gitignore` mit genau diesen Einträgen: `build/`, `.gradle/`, `.kotlin/`, `node_modules/`, `dist/`, `.idea/`, `*.iml`, `.mcp.json`, `.pindex/`, `.claude/settings.local.json`, `web/test-results/`, `web/playwright-report/`. Commit:
  `git add .gitignore docs && git commit -m "docs: Konzept, Roadmap und Plan aufnehmen"`

- [ ] **3. Build-Gerüst ohne Produktivcode anlegen.**
  - Gradle-Wrapper ohne installiertes Gradle: `gradle-9.9.3-bin.zip` von `services.gradle.org/distributions` laden, mit `sha256sum -c` gegen die Prüfsumme `S` aus dem Kopf (Tabelle „Server und Build", Zeile Gradle) prüfen, entpacken und daraus `gradle wrapper --gradle-version 9.9.3 --distribution-type bin --gradle-distribution-sha256-sum "$S"` ausführen.
  - `gradle/libs.versions.toml`: wörtlich aus dem Kopf.
  - `settings.gradle.kts`: `rootProject.name = "protrack"`, `include("app")`; Plugins aus `gradlePluginPortal()` und `mavenCentral()`, Bibliotheken nur aus `mavenCentral()` mit `FAIL_ON_PROJECT_REPOS`. Kein Toolchain-Resolver-Plugin.
  - `build.gradle.kts` (Wurzel): die vier Plugins des Katalogs mit `apply false`. In `subprojects`: `group = "org.protrack"`, `version = "0.0.1-SNAPSHOT"`. Innerhalb von `pluginManager.withPlugin("org.jetbrains.kotlin.jvm")`:
    - ktlint-Plugin anwenden, `version.set(rootProject.libs.versions.ktlint.asProvider())`;
    - `jvmToolchain(<Katalogwert jdk>)`, `freeCompilerArgs` mit `-Xjsr305=strict` und `-Xannotation-default-target=param-property`;
    - `tasks.named<Test>("test") { useJUnitPlatform() }`;
    - für jeden Test-Task (`tasks.withType<Test>().configureEach`):
      ```kotlin
      systemProperty("protrack.rootDir", rootDir.absolutePath)
      systemProperty(
          "protrack.kotlin.version",
          providers.gradleProperty("protrack.expectKotlin").orElse(rootProject.libs.versions.kotlin).get(),
      )
      ```
  - `app/build.gradle.kts`: Plugins `kotlin-jvm`, `kotlin-spring`, `spring-boot`. Abhängigkeiten: `implementation(platform(libs.spring.boot.bom))`, `implementation(libs.spring.boot.starter.jdbc)`, `implementation(libs.kotlin.reflect)`; `testImplementation(platform(libs.spring.boot.bom))`, `testImplementation` für `spring.boot.starter.test`, `kotest.property`, `kotlinx.coroutines.core`; `testRuntimeOnly(libs.junit.platform.launcher)`.

- [ ] **4. Tests schreiben.** `ToolchainTest` und der Wrapper-Fall sind **Prüftests des Gerüsts, erwartet grün ab Schritt 6** (ohne Gerüst läuft kein Test); ihre Gegenprobe steht in Schritt 7. Alle anderen Fälle sind fehlschlagende Tests.

  | Klasse | Test | Zusicherung |
  |---|---|---|
  | `ProTrackApplicationTest` | `application class is the root of all modules` | `ProTrackApplication::class.java.packageName` ist `org.protrack`; die Klasse trägt `@SpringBootApplication` |
  | `ToolchainTest` | `runs on JDK 25` | `Runtime.version().feature()` ist 25 |
  | `ToolchainTest` | `kotlin standard library matches the catalog` | `assertThat(KotlinVersion.CURRENT.toString()).isEqualTo(System.getProperty("protrack.kotlin.version"))` |
  | `ToolchainTest` | `kotest property runs inside a jupiter test` | in `runBlocking<Unit>`: `checkAll(50, Arb.int()) { runs++ }`, danach `assertThat(runs).isEqualTo(50)` |

  `RepositoryLayoutTest.kt` liest jede Datei relativ zu `Path.of(System.getProperty("protrack.rootDir"))`:

  | Test | Datei | Zusicherung |
  |---|---|---|
  | `license is the unmodified AGPL 3_0 text` | `LICENSE` | erste nicht leere Zeile, getrimmt, ist `GNU AFFERO GENERAL PUBLIC LICENSE`; enthält `Version 3, 19 November 2007` und `END OF TERMS AND CONDITIONS` |
  | `adr readme lists the six planned decisions and the template` | `docs/adr/README.md` | enthält die sechs Dateinamen aus dem Kopf, Abschnitt „ADR", und `- Status:`, `- Datum:`, `- Aufgabe:`, `- Geprüft von:`, `## Kontext`, `## Entscheidung`, `## Belege`, `## Folgen` |
  | `decision template lists E1 to E10 with answer columns` | `docs/vorlagen/entscheidungen-vor-beginn.md` | für jedes n von 1 bis 10 eine Zeile, die mit `\| E<n> \|` beginnt; die Kopfzeile der Tabelle endet mit `\| Antwort \| Datum \| Name \|` |
  | `template for condition 3 offers the three answers` | `docs/vorlagen/g1-bedingung-3.md` | enthält `**Sachverhalt.**`, `(a) Die Zählung des Plans gilt.`, `(b) Gezählt werden die Ergebnisse`, `(c) Der Auftraggeber fasst (3) im Konzept neu`, `**Antwort:**` |
  | `effort log has the fixed header` | `docs/nachweise/stufe-0-ist-aufwand.md` | enthält die Zeile `\| Aufgabe \| Paket \| Personentage \| Abgeschlossen am \|` |
  | `wrapper pins gradle 9_9_3 with checksum` (Prüftest) | `gradle/wrapper/gradle-wrapper.properties` | enthält `gradle-9.9.3-bin.zip` und `distributionSha256Sum=` gefolgt von der Prüfsumme aus dem Kopf |

  Kein Test prüft, ob ein Antwortfeld leer ist; der Auftraggeber füllt sie später.

- [ ] **5. Test ausführen, Fehlschlag sehen.** Lokal: `./gradlew :app:test`. Erwartet: `compileTestKotlin` bricht mit `Unresolved reference 'ProTrackApplication'`. Bricht der Lauf stattdessen an `checkAll`, `Arb` oder am Kotlin-Plugin selbst, ist das die offene Verträglichkeitsfrage 4: Fehlermeldung für ADR 0001 notieren und Stopp nach der Abbruchregel für S0-1.

- [ ] **6. Kleinste Umsetzung in zwei Teilen, damit `RepositoryLayoutTest` rot gesehen wird.**
  - Zuerst nur `ProTrackApplication.kt`: `@SpringBootApplication class ProTrackApplication` und `fun main(args: Array<String>) { runApplication<ProTrackApplication>(*args) }`. Dann `./gradlew :app:test`. Erwartet: Der Code kompiliert; die ersten fünf Fälle von `RepositoryLayoutTest` schlagen mit `NoSuchFileException` fehl, die Prüftests und `ProTrackApplicationTest` sind grün. Erst danach die folgenden Dateien anlegen.
  - `LICENSE`: `curl -fsSLo LICENSE https://www.gnu.org/licenses/agpl-3.0.txt`. Nicht bearbeiten.
  - `docs/adr/README.md`: Namensregel, Kopf-Vorlage und Zuordnungstabelle 0001 bis 0006, wörtlich aus dem Kopf, Abschnitt „ADR".
  - `docs/vorlagen/entscheidungen-vor-beginn.md`: die Tabelle E1 bis E10 aus dem Kopf, ergänzt um die leeren Spalten „Antwort", „Datum", „Name", und der Satz, wer ADR 0001, 0002, 0003 und 0005 annimmt.
  - `docs/vorlagen/g1-bedingung-3.md`: Überschrift „Vorlage zu E2: Bedingung (3) der Regel aus Konzept 5.5" und der Wortlaut aus dem Kopf, unverändert, mit leerer Antwortzeile.
  - `docs/nachweise/stufe-0-ist-aufwand.md`: Überschrift und Kopfzeile aus den globalen Vorgaben.
  - `README.md`: zehn Zeilen: Bauen, Testen, `testbox` mit `tb-run`, Verweis auf `docs/superpowers/plans/`.

  Ein KI-Agent füllt kein Antwortfeld der beiden Vorlagen. Die schriftliche Antwort zu E1 überträgt der Auftraggeber oder die von ihm benannte Person.

- [ ] **7. Test ausführen, grün; Gegenprobe der Prüftests mit Rücknahme.** Lokal: `./gradlew :app:test`. Erwartet: 10 Tests, alle grün. Danach einmalig:
  1. In `gradle/wrapper/gradle-wrapper.properties` ein Zeichen der Prüfsumme ändern. `GRADLE_USER_HOME=$(mktemp -d) ./gradlew :app:test --tests "*RepositoryLayoutTest"`. Erwartet: Abbruch schon beim Wrapper-Start mit `Verification of Gradle distribution failed!`. Der Wrapper prüft nur beim Download; das leere `GRADLE_USER_HOME` erzwingt ihn. `git checkout -- gradle/wrapper/gradle-wrapper.properties`.
  2. `./gradlew :app:test -Pprotrack.expectKotlin=2.4.20`. Erwartet: `kotlin standard library matches the catalog` rot mit `expected: "2.4.20"` und `but was: "2.4.21"`.
  3. In `ToolchainTest` vorübergehend `isEqualTo(51)` statt `isEqualTo(50)`. Erwartet: rot. Zurücknehmen; `git status` zeigt keine Änderung an Testdateien.

- [ ] **8. ktlint prüfen.** Lokal: `./gradlew ktlintCheck`. Erwartet: grün. Bei einem Parserfehler an gültigem Code gilt die Regel aus der Versionstabelle des Kopfes: Plugin entfernen, Fehlermeldung für ADR 0001 notieren.

- [ ] **9. Commit.** `git add` für alle Pfade unter „Dateien" (`gradle/` als Ordner); Nachricht: `build(build): Gradle-Gerüst, Versionskatalog, leere Anwendung und Vorlagen anlegen`.

---

### Aufgabe 2: Testgerüst mit echter PostgreSQL: `PostgresTestBase`, Flyway-Start, Tasks `test` und `integrationTest` (S0-1)

**Dateien:**

- Anlegen: `app/src/main/resources/application.yaml`, `app/src/main/resources/db/migration/workitem/V0001__workitem_extension_ltree.sql`, `app/src/test/kotlin/org/protrack/testsupport/PostgresTestBase.kt`, `app/src/test/kotlin/org/protrack/testsupport/PostgresContainerConfig.kt`
- Ändern: `build.gradle.kts`, `app/build.gradle.kts`
- Test: `app/src/test/kotlin/org/protrack/testsupport/FlywayStartIT.kt`

**Schnittstellen:**

- Verbraucht: `ProTrackApplication`, Katalog `libs` (Aufgabe 1).
- Liefert:
  ```kotlin
  package org.protrack.testsupport

  @TestConfiguration(proxyBeanMethods = false)
  class PostgresContainerConfig {
      /** Image aus der Systemeigenschaft protrack.postgres.image. */
      @Bean @ServiceConnection
      fun postgres(): org.testcontainers.postgresql.PostgreSQLContainer
  }

  @SpringBootTest
  @Import(PostgresContainerConfig::class)
  @Tag("integration")
  abstract class PostgresTestBase {
      @Autowired protected lateinit var jdbc: org.springframework.jdbc.core.simple.JdbcClient
      @Autowired protected lateinit var dataSource: javax.sql.DataSource
      @Autowired protected lateinit var postgres: org.testcontainers.postgresql.PostgreSQLContainer
  }
  ```
  - Gradle-Task `integrationTest` in jedem Kotlin-Modul; `test` schließt den Tag `integration` aus; `check` hängt von beiden ab.
  - Systemeigenschaft `protrack.postgres.image` (`postgres:` plus Katalogwert `postgres-image`) in jedem Test-Task.
  - `application.yaml`: `spring.datasource.url=${PROTRACK_DB_URL:jdbc:postgresql://localhost:5432/protrack}`, `spring.datasource.username=${PROTRACK_DB_USER:protrack}`, `spring.datasource.password=${PROTRACK_DB_PASSWORD:protrack}`, `spring.flyway.locations=classpath:db/migration`, `spring.application.name=protrack`.
  - Migration `V0001` (Erweiterung `ltree`). Flyway liest `db/migration` mit allen Unterordnern. Der Container ist eine Bean im gecachten Testkontext, also startet je Testlauf einer.

**Schritte:**

- [ ] **1. Fremde Schnittstellen an der festgelegten Version prüfen und hier eintragen.** Die Klassennamen in „Liefert" sind Annahmen. Zu prüfen am JAR von Maven Central (`unzip -l`, `javap -cp <jar> <klasse>`):

  | Annahme | Fundstelle |
  |---|---|
  | `org.testcontainers.postgresql.PostgreSQLContainer` ohne Typparameter, Konstruktor mit `DockerImageName`, Methoden `getJdbcUrl`, `getUsername`, `getPassword` | `testcontainers-postgresql` in der BOM-Version – belegt (BOM 4.2.0: `testcontainers.version` 2.0.5; `testcontainers-postgresql-2.0.5.jar`, SHA-256 `8dbfb2fd…7ce9f`, und `-sources`): `javap` zeigt `public class org.testcontainers.postgresql.PostgreSQLContainer extends org.testcontainers.containers.JdbcDatabaseContainer<org.testcontainers.postgresql.PostgreSQLContainer>` (selbstbezüglich, also ohne eigenen Typparameter), Konstruktoren `(String)` und `(DockerImageName)`; `PostgreSQLContainer.java` Z. 19, 49, 89 `getJdbcUrl`, 108 `getUsername`, 113 `getPassword` |
  | `@ServiceConnection` erkennt diesen Typ und liefert die JDBC-Verbindung | `spring-boot-testcontainers` in der Version des Spring-Boot-BOM (Katalogwert `spring-boot`; nach einem Rückfall in Aufgabe 3, Schritt 6, an der dort getragenen Version erneut prüfen), Paket `org.springframework.boot.testcontainers.service.connection` und die Einträge in `META-INF/spring.factories` – belegt mit Abweichung der Fundstelle (4.2.0-Jars und -sources): `ServiceConnection.java` Z. 34–35 (`@Target` FIELD, METHOD, ANNOTATION_TYPE, also auf `@Bean`-Methoden); `spring.factories` von `spring-boot-testcontainers` registriert nur `ServiceConnectionContextCustomizerFactory`, `TestcontainersLifecycleApplicationContextInitializer` und einen FailureAnalyzer. Die JDBC-Anbindung liegt in Boot 4 im Modul `spring-boot-jdbc` (kommt über `spring-boot-starter-jdbc`): dessen `META-INF/spring.factories` trägt unter `org.springframework.boot.autoconfigure.service.connection.ConnectionDetailsFactory` den Eintrag `org.springframework.boot.jdbc.testcontainers.JdbcContainerConnectionDetailsFactory` (`extends ContainerConnectionDetailsFactory<JdbcDatabaseContainer<?>, JdbcConnectionDetails>`, Z. 22–26; Z. 42–53 reichen `getUsername`, `getPassword`, `getJdbcUrl` des Containers durch). `PostgreSQLContainer` ist ein `JdbcDatabaseContainer` und wird damit erkannt. Signatur in „Liefert" unverändert. |

  Weicht etwas ab, wird die Signatur in „Liefert" berichtigt und die Abweichung für ADR 0001 notiert, bevor Schritt 2 beginnt.

- [ ] **2. Fehlschlagenden Test schreiben.** `FlywayStartIT : PostgresTestBase()`:

  | Test | Zusicherung |
  |---|---|
  | `server is the PostgreSQL of the catalog` | `expected = System.getProperty("protrack.postgres.image").removePrefix("postgres:")` passt auf `\d+\.\d+`; `SHOW server_version` beginnt mit `expected` |
  | `flyway applied migration 0001 from a module folder` | `SELECT version FROM flyway_schema_history WHERE success` enthält `0001` |
  | `ltree extension is installed` | `SELECT extname FROM pg_extension` enthält `ltree` |

  Der erste Fall vergleicht mit dem Katalogwert und nicht mit einem Literal, damit die Gegenprobe in Aufgabe 3 (Lauf 2) aussagekräftig bleibt.

- [ ] **3. Test ausführen, Fehlschlag sehen.** Lokal: `./gradlew :app:compileTestKotlin`. Erwartet: `Unresolved reference 'PostgresTestBase'`.

- [ ] **4. Testgerüst umsetzen (noch ohne Migration).**
  - `build.gradle.kts` (Wurzel), im Block für Kotlin-Module: Jeder Test-Task erhält zusätzlich `systemProperty("protrack.postgres.image", "postgres:" + rootProject.libs.versions.postgres.image.get())`. `test` läuft mit `useJUnitPlatform { excludeTags("integration") }`. Neuer Task `integrationTest` vom Typ `Test`, Gruppe `verification`, mit Klassen und Laufzeit-Klassenpfad des Quellsatzes `test`, `useJUnitPlatform { includeTags("integration") }` und `shouldRunAfter("test")`. `check` hängt von `integrationTest` ab.
  - `app/build.gradle.kts`, ergänzen: `implementation` für `spring.boot.starter.flyway` und `flyway.postgresql`; `runtimeOnly(libs.postgresql)`; `testImplementation` für `spring.boot.starter.jdbc.test`, `spring.boot.starter.flyway.test`, `spring.boot.testcontainers`, `testcontainers.postgresql`, `testcontainers.junit.jupiter`.
  - `application.yaml` mit den Werten aus „Liefert".
  - `PostgresContainerConfig` und `PostgresTestBase` nach der Signatur. Der Container entsteht mit `PostgreSQLContainer(DockerImageName.parse(System.getProperty("protrack.postgres.image")))`.

- [ ] **5. Test ausführen, zweiter Fehlschlag.** testbox: `./gradlew :app:integrationTest --tests "org.protrack.testsupport.FlywayStartIT"`. Erwartet: der erste Fall grün; die beiden anderen rot, mit `relation "flyway_schema_history" does not exist` beziehungsweise `Expecting … to contain "ltree"`.

- [ ] **6. Migration anlegen.** `V0001__workitem_extension_ltree.sql` mit der einzigen Anweisung `CREATE EXTENSION IF NOT EXISTS ltree;`. Der Ordner ist `workitem`, weil `work_item.path` die Erweiterung braucht.

- [ ] **7. Test ausführen, grün.** testbox: derselbe Befehl wie in Schritt 5. Erwartet: 3 Tests grün.

- [ ] **8. Trennung der Tasks prüfen.** Lokal: `./gradlew :app:test --tests "org.protrack.testsupport.FlywayStartIT"`. Erwartet: Fehlschlag mit `No tests found for given includes`. Lokal: `./gradlew :app:test`. Erwartet: die 10 Unit-Tests aus Aufgabe 1 grün, kein `Creating container` im Protokoll.

- [ ] **9. Commit.** `git add` für alle Pfade unter „Dateien" und die Ist-Aufwand-Datei; Nachricht: `test(build): Testgerüst mit PostgreSQL, Flyway-Start und Task integrationTest`.

---

### Aufgabe 3: Versionskombination verifizieren: Flowable-Rauchtest auf JDK 25 und PostgreSQL 18.7, Start auf leerer und bestehender Datenbank; Gegenprobe neueste Versionen; ADR 0001 mit Abweichungstabelle und Abbruchregel (S0-1)

**Dateien:**

- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/EngineAfterFlywayPostProcessor.kt`, `docs/adr/0001-versionskombination.md`
- Ändern: `app/build.gradle.kts`, `app/src/main/resources/application.yaml`; bei Rückfall `gradle/libs.versions.toml`
- Test: `app/src/test/kotlin/org/protrack/workflow/FlowableSmokeIT.kt`, `app/src/test/kotlin/org/protrack/workflow/RestartOnExistingDatabaseIT.kt`, `app/src/test/kotlin/org/protrack/architecture/AdrFilesTest.kt`, `app/src/test/resources/bpmn/smoke.bpmn20.xml`

**Schnittstellen:**

- Verbraucht: `PostgresTestBase` (Aufgabe 2).
- Liefert:
  - Beans der Engine aus `flowable-spring-boot-starter-process`: `org.flowable.engine.ProcessEngine`, `RepositoryService`, `RuntimeService`, `TaskService`, `HistoryService`, `ManagementService`.
  - Konfiguration in `application.yaml`: `flowable.database-schema-update=true`, `flowable.history-level=none`, `flowable.check-process-definitions=false`, `flowable.idm.enabled=false`, `flowable.eventregistry.enabled=false`.
  - `class EngineAfterFlywayPostProcessor : BeanFactoryPostProcessor` in `org.protrack.workflow.internal`: trägt für die Bean-Definition `processEngine` die Abhängigkeit `flywayInitializer` ein (`BeanDefinition.setDependsOn`), sodass Flyway vor der Schema-Migration der Engine läuft.
  - `docs/adr/0001-versionskombination.md`.

Der Rauchtest ist die vorab festgelegte Erwartung zu den Verträglichkeitsfragen 1 bis 4; das ADR entsteht aus seinem Ergebnis.

**Schritte:**

- [ ] **1. Fremde Schnittstellen an der festgelegten Version prüfen und hier eintragen.** Die Namen in „Liefert" und im Rauchtest sind Annahmen. Zu prüfen am Quelltext des Tags `flowable-8.0.0` beziehungsweise am JAR:

  | Annahme | Fundstelle |
  |---|---|
  | Eigenschaften `flowable.database-schema-update`, `flowable.history-level`, `flowable.check-process-definitions` | `org.flowable.spring.boot.FlowableProperties`. Belegt (flowable-spring-boot-autoconfigure-8.0.0-sources.jar): `FlowableProperties.java` Z. 30 `@ConfigurationProperties(prefix = "flowable")`, Z. 36 `checkProcessDefinitions = true`, Z. 64 `databaseSchemaUpdate = "true"`, Z. 95 `HistoryLevel historyLevel = HistoryLevel.AUDIT`; Namen stimmen. |
  | Schalter `flowable.idm.enabled` und `flowable.eventregistry.enabled` | `org.flowable.spring.boot.idm.FlowableIdmProperties` und die Nachbarklasse für die Event-Registry. Belegt: `FlowableIdmProperties.java` Z. 24 `prefix = "flowable.idm"`, Z. 30 `enabled = true`; `eventregistry/FlowableEventRegistryProperties.java` Z. 26 `prefix = "flowable.eventregistry"`, Z. 69 `enabled = true`; ausgewertet in `condition/ConditionalOnIdmEngine.java` (`name = {"db-identity-used","idm.enabled"}`) und `condition/ConditionalOnEventRegistry.java` Z. 40. Die Starter-POM `flowable-spring-boot-starter-process-8.0.0.pom` bringt nur `flowable-engine` und `flowable-spring` mit; IDM- und Event-Registry-Engine fehlen ohnehin auf dem Klassenpfad. |
  | Bean-Name `processEngine` | `org.flowable.spring.boot.ProcessEngineAutoConfiguration`. Abweichende Fundstelle, Name stimmt: definiert in `org.flowable.spring.boot.ProcessEngineServicesAutoConfiguration.StandaloneEngineConfiguration` Z. 92 `public ProcessEngineFactoryBean processEngine(SpringProcessEngineConfiguration configuration)`; die Bean-Definition `processEngine` ist eine `FactoryBean`. |
  | Bean-Name `flywayInitializer`, Typ `FlywayMigrationInitializer` | `org.springframework.boot.flyway.autoconfigure.FlywayAutoConfiguration` in Spring Boot 4.2.0. Belegt (spring-boot-flyway-4.2.0-sources.jar): `FlywayAutoConfiguration.FlywayConfiguration` Z. 326 bis 331 `@Bean @ConditionalOnMissingBean FlywayMigrationInitializer flywayInitializer(Flyway flyway, …)`. |
  | `processEngineConfiguration.history` liefert den Text `none`; `act_ge_property` trägt `schema.version` | `org.flowable.engine.ProcessEngineConfiguration`, SQL-Skripte unter `org/flowable/db/create`. Abweichung: `ProcessEngineAutoConfiguration.java` Z. 265 setzt `conf.setHistoryLevel(flowableProperties.getHistoryLevel())`, nicht `setHistory(…)`; `ProcessEngineConfiguration.getHistory()` (Z. 239) bleibt beim Standard `HistoryLevel.AUDIT.getKey()` (Z. 88). Der Test prüft deshalb `processEngineConfiguration.historyLevel.key` (`getHistoryLevel()` Z. 471, `HistoryLevel.NONE("none")` in `org.flowable.common.engine.impl.history.HistoryLevel` Z. 26, `getKey()` Z. 53). `schema.version` belegt: flowable-engine-8.0.0.jar, `org/flowable/db/create/flowable.postgres.create.engine.sql` Z. 352 `values ('schema.version', '8.0.0.0', 1)`. |

  Abweichende Namen werden in „Liefert", im Test aus Schritt 2 und später im ADR eingetragen, bevor Schritt 2 beginnt.

- [ ] **2. Fehlschlagende Tests schreiben.**
  `smoke.bpmn20.xml`: Prozess mit `id="smoke"`, `isExecutable="true"`, Startereignis, ein `userTask` mit `id="status_open"`, Endereignis, zwei Sequenzflüsse. Keine Ausdrücke, keine Variablen.
  `FlowableSmokeIT : PostgresTestBase()` (injiziert `ApplicationContext`, `ProcessEngine`, `RepositoryService`, `RuntimeService`, `TaskService`, `HistoryService`):

  | Test | Zusicherung |
  |---|---|
  | `engine runs on JDK 25 against the PostgreSQL of the catalog` | `Runtime.version().feature()` ist 25; `SHOW server_version` beginnt mit dem Katalogwert (wie in `FlywayStartIT`); `SELECT value_ FROM act_ge_property WHERE name_ = 'schema.version'` beginnt mit `8.0.0` |
  | `history level is none` | `engine.processEngineConfiguration.historyLevel.key` ist `none` (nicht `history`: Spring Boot setzt `historyLevel`, `getHistory()` bleibt beim Standard `audit`; siehe Schritt 1) |
  | `only the process engine is active` | `context.containsBean(…)` ist falsch für `idmEngine`, `cmmnEngine`, `dmnEngine`, `eventRegistryEngine`, `appEngine` |
  | `flyway runs before the engine migrates its schema` | `beanFactory.getBeanDefinition("processEngine").dependsOn` enthält `flywayInitializer`; `context.containsBean("flywayInitializer")` ist wahr |
  | `flyway history contains no engine tables` | kein `script` in `flyway_schema_history` enthält `act_` oder `flw_` |

  Dazu wörtlich, weil hier die Zusicherungen die Festlegung sind (5.5: eine Execution, ein Task, keine Identity-Links, keine Variablen, keine Historie):
  ```kotlin
  @Test
  fun `process with one user task runs to its end with one execution and one task and no history`() {
      repositoryService.createDeployment().addClasspathResource("bpmn/smoke.bpmn20.xml").deploy()
      val instance = runtimeService.startProcessInstanceByKey("smoke")

      val tasks = taskService.createTaskQuery().processInstanceId(instance.id).list()
      assertThat(tasks).hasSize(1)
      assertThat(tasks.single().taskDefinitionKey).isEqualTo("status_open")
      // Prozessinstanz plus eine Kind-Execution am Task
      assertThat(runtimeService.createExecutionQuery().processInstanceId(instance.id).onlyChildExecutions().count()).isEqualTo(1)
      assertThat(jdbc.sql("SELECT count(*) FROM act_ru_identitylink").query(Long::class.java).single()).isZero()
      assertThat(jdbc.sql("SELECT count(*) FROM act_ru_variable").query(Long::class.java).single()).isZero()

      taskService.complete(tasks.single().id)

      assertThat(runtimeService.createProcessInstanceQuery().processInstanceId(instance.id).count()).isZero()
      assertThat(historyService.createHistoricProcessInstanceQuery().count()).isZero()
      assertThat(historyService.createHistoricTaskInstanceQuery().count()).isZero()
  }
  ```
  `RestartOnExistingDatabaseIT : PostgresTestBase()`, ein Test `second start on the existing database changes neither flyway history nor engine schema`: `snapshot()` ist das Tripel aus `count(*)` von `flyway_schema_history`, der Zahl der Tabellen im Schema `public` und `schema.version` aus `act_ge_property`. Der Test nimmt `before = snapshot()` (der erste Start lief auf der leeren Datenbank des Containers), startet dann einen zweiten Kontext mit `SpringApplicationBuilder(ProTrackApplication::class.java).run("--spring.datasource.url=${postgres.jdbcUrl}", "--spring.datasource.username=…", "--spring.datasource.password=…")` (Argumente, nicht `.properties(…)`; Kopf, „Konfiguration und Start des Kontexts"), prüft in `.use { … }`, dass `getBean(ProcessEngine::class.java).name` gleich `default` ist, und verlangt danach `snapshot() == before`.
  `AdrFilesTest.kt` (Unit-Test, liest `<root>/docs/adr`):

  | Test | Zusicherung |
  |---|---|
  | `every adr carries the fixed header and sections` | Es gibt mindestens eine Datei nach `\d{4}-[a-z0-9-]+\.md`. Jede passt auf `(?m)^# ADR \d{4}: .+$`, `(?m)^- Status: (vorgeschlagen\|angenommen\|ersetzt durch \d{4})$`, `(?m)^- Datum: \d{4}-\d{2}-\d{2}$`, `(?m)^- Aufgabe: S0-\d+[ab]?$` und enthält `- Geprüft von:`, `## Kontext`, `## Entscheidung`, `## Belege`, `## Folgen`. |
  | `adr 0001 names the verified combination and the stop rule` | `0001-versionskombination.md` enthält `Flowable 8.0.0`, `Spring Boot 4.`, `Spring Modulith 2.`, `JDK 25`, `PostgreSQL 18.7`, `Flyway 12.11.0`, `Kotlin 2.4.21`, `Gradle 9.9.3`, `Kotest 6.2.7`, `ktlint`, `JdbcClient`, `TypeScript 6.0.3`, `AGPL-3.0-only`, `Abbruchregel`, `FlowableSmokeIT`, `RestartOnExistingDatabaseIT`. |
  | `adr 0001 carries the deviations from the newest versions` | dieselbe Datei enthält `Abweichungen von der neuesten Version`, `2.5.0`, `19.0`, `13.13.0`, `3.3.0`, `42.7.15`, `7.0.2`. |

- [ ] **3. Tests ausführen, Fehlschlag sehen.** Lokal: `./gradlew :app:compileTestKotlin`. Erwartet: `Unresolved reference 'flowable'`.

- [ ] **4. Flowable einbinden, Versuch (a): Spring Boot 4.2.0 mit Spring Modulith 2.2.0.** `app/build.gradle.kts`: `implementation(platform(libs.flowable.bom))` und `implementation(libs.flowable.starter.process)`. `application.yaml`: die fünf `flowable.*`-Werte. Noch kein `EngineAfterFlywayPostProcessor`.

- [ ] **5. Tests ausführen, erwarteter Fehlschlag.** testbox: `./gradlew :app:integrationTest --tests "org.protrack.workflow.*"`. Erwartet: genau ein roter Test, `flyway runs before the engine migrates its schema`, mit `Expecting … to contain "flywayInitializer"`. Lokal: `./gradlew :app:test --tests "org.protrack.architecture.AdrFilesTest"`. Erwartet: rot mit `NoSuchFileException: …/docs/adr/0001-versionskombination.md` beziehungsweise `Expecting actual not to be empty`.
  Auswertung, wenn mehr rot ist:
  - Der Kontext startet nicht, und die Ursache ist ein Bindungsfehler zwischen Flowable und Spring (`NoSuchMethodError`, `NoClassDefFoundError`, `ClassNotFoundException`, `BeanCreationException` aus `org.flowable.spring.boot`): Fehlermeldung mit Stacktrace-Kopf sichern, weiter mit Schritt 6.
  - Ein Bean-Name oder Schalter weicht trotz Schritt 1 ab: mit `context.getBeanNamesForType(…)` den echten Namen ermitteln, im Test und in Schritt 7 einsetzen, im ADR vermerken.
  - Ein anderer Test ist rot, weil die Engine auf JDK 25 oder gegen PostgreSQL 18.7 nicht läuft: Abbruchregel, weiter mit Schritt 11 (Variante „Stopp").

- [ ] **6. Nur bei Bindungsfehler in Schritt 5: Versuch (b).** In `gradle/libs.versions.toml` genau zwei Zeilen ändern: `spring-boot = "4.1.3"`, `spring-modulith = "2.1.3"`. Die beiden Test-Starter `spring-boot-starter-jdbc-test` und `spring-boot-starter-flyway-test` bleiben nur, wenn `./gradlew :app:dependencies --configuration testRuntimeClasspath` sie auflöst; sonst entfernen. Schritt 5 wiederholen. Scheitert auch (b) an einem Bindungsfehler: Abbruchregel, weiter mit Schritt 11 (Variante „Stopp"). Eine Linie 4.0.x wird nicht versucht.

- [ ] **7. Kleinste Umsetzung für die Startreihenfolge.** `EngineAfterFlywayPostProcessor` nach „Liefert", als `@Component`. Fehlt eine der beiden Bean-Definitionen, wirft er `IllegalStateException("processEngine or flywayInitializer bean definition missing")`.

- [ ] **8. Tests ausführen, grün.** testbox: `./gradlew :app:integrationTest --tests "org.protrack.workflow.*"`. Erwartet: 7 Tests grün. Aus demselben Stand für die Belege im ADR sichern:
  - `./gradlew :app:dependencyInsight --configuration runtimeClasspath --dependency tools.jackson.core:jackson-databind` (erwartet bei Versuch (a): 3.1.8);
  - dasselbe für `org.springframework:spring-core` und `org.postgresql:postgresql`;
  - die Liste der Tabellen der Engine: `SELECT table_name FROM information_schema.tables WHERE table_schema = 'public' AND (table_name LIKE 'act\_%' OR table_name LIKE 'flw\_%') ORDER BY 1` (in `RestartOnExistingDatabaseIT` einmalig über `println` ausgeben und danach wieder entfernen).

- [ ] **9. Commit des Rauchtests.** `git add` für `gradle/libs.versions.toml`, `app/build.gradle.kts`, `application.yaml`, `EngineAfterFlywayPostProcessor.kt`, `app/src/test/kotlin/org/protrack/workflow`, `smoke.bpmn20.xml`; Nachricht: `test(workflow): Flowable auf JDK 25 und PostgreSQL per Rauchtest belegen`.

- [ ] **10. Gegenprobe neueste Versionen.** Entfällt bei Variante „Stopp". Arbeitskopie außerhalb des Repositorys: `git worktree add --detach ../protrack-probe HEAD`. Nichts daraus wird eingecheckt. Drei getrennte Läufe; jeder beginnt mit `git -C ../protrack-probe checkout -- .`:

  | Lauf | Änderung in der Arbeitskopie | Zusätzlich zu prüfen |
  |---|---|---|
  | 1 | Katalog: `kotlin = "2.5.0"`. `app/build.gradle.kts`: `implementation(platform("org.jetbrains.kotlin:kotlin-bom:2.5.0"))` | `ToolchainTest` meldet 2.5.0 (sonst hat das BOM nicht gegriffen) |
  | 2 | Katalog: `postgres-image = "19.0"` | `FlywayStartIT` und `FlowableSmokeIT` laufen gegen 19.0 |
  | 3 | `app/build.gradle.kts`: `runtimeOnly("org.postgresql:postgresql:42.7.15")` statt `runtimeOnly(libs.postgresql)` | `dependencyInsight` für `org.postgresql:postgresql` zeigt 42.7.15 |

  Je Lauf lokal in der Arbeitskopie `./gradlew :app:test ktlintCheck`, dann auf testbox `./gradlew :app:integrationTest` (Arbeitskopie nach `testbox:work/protrack-probe/` übertragen, Kennung `protrack:probe`). Ergebnis je Lauf: „grün" oder die erste Fehlermeldung im Wortlaut. Danach `git worktree remove --force ../protrack-probe` und das Verzeichnis auf testbox löschen. Kein Ergebnis ändert den Katalog; das entscheidet der Auftraggeber (E6).

- [ ] **11. ADR 0001 schreiben.** `docs/adr/0001-versionskombination.md` mit dem Kopf aus dem Abschnitt „ADR", `Aufgabe: S0-1`, Datum des Tages, `Status: vorgeschlagen`, „Geprüft von" leer.
  - **Kontext:** die Verträglichkeitsfragen 1 bis 4 und die Vorgabe „nur aktuelle Bibliotheken".
  - **Entscheidung:** (1) die getragene Kombination als Tabelle mit den tatsächlich aufgelösten Versionen: JDK 25, Kotlin 2.4.21, Gradle 9.9.3, Spring Boot 4.x.y, Spring Modulith 2.x.y, Flowable 8.0.0, PostgreSQL 18.7, Flyway 12.11.0, Kotest 6.2.7, ktlint 1.8.0 (oder „entfernt" mit Grund). (2) Unter der Überschrift „Abweichungen von der neuesten Version" die Tabelle aus dem Kopf, Abschnitt „Bewusste Abweichungen von der neuesten Version", wörtlich, mit dem Satz, dass jede Zeile die Zustimmung des Auftraggebers braucht. (3) Drei Entscheidungen des Plans: Datenzugriff über `JdbcClient`, kein jOOQ; i18next; SPDX-Kennung `AGPL-3.0-only` als Annahme.
  - **Belege:** je Versuch (a) und (b) das Ergebnis mit Datum; `FlowableSmokeIT` und `RestartOnExistingDatabaseIT` mit dem Commit aus Schritt 9; die Ausgaben aus Schritt 8; die in Schritt 1 und 5 ermittelten Namen; das Ergebnis von `ToolchainTest` und `ktlintCheck` aus Aufgabe 1; je Lauf der Gegenprobe aus Schritt 10 eine Zeile mit Datum und Ergebnis.
  - **Folgen:** die Regel „vor jeder Stufe und bei jedem Abhängigkeits-Update Versionen erneut prüfen" mit Verweis auf `./ci.sh versions`; der Absatz **Abbruchregel**: Trägt weder (a) noch (b), oder läuft die Engine nicht auf JDK 25 oder PostgreSQL 18.7, endet die Arbeit an Stufe 0, und der Stack geht als Entscheidung an den Auftraggeber.
  - **Variante „Stopp":** dasselbe Dokument mit der Entscheidung „keine getragene Kombination" und den gesicherten Fehlermeldungen als Belegen. Danach beginnt keine Aufgabe, die Aufgabe 3 als Vorbedingung hat (7, 21, 27 und alles dahinter); Vorlage beim Auftraggeber.

- [ ] **12. Test ausführen, grün.** Lokal: `./gradlew :app:test --tests "org.protrack.architecture.AdrFilesTest"`. Erwartet: 3 Tests grün.

- [ ] **13. Commit.** `git add` für das ADR und `AdrFilesTest.kt`; Nachricht: `docs(adr): ADR 0001 Versionskombination mit Rauchtest, Abweichungen und Abbruchregel`.

- [ ] **14. Annahme durch den Auftraggeber (E6, E7) und Commit.** Vor der Vorlage trägt ein KI-Agent unter „Belege" zwei Zeilen nach, die im ADR noch fehlen: (1) die TypeScript-Zeile aus der Nachricht von Commit `f4320bd` (Aufgabe 32, Schritt 20: „Aufgabe 3 übernimmt sie"), (2) den vollen Lauf `./gradlew :app:integrationTest` auf `d6c76fe` vom 2026-12-06, BUILD SUCCESSFUL mit `FlywayStartIT`, `FlowableSmokeIT`, `RestartOnExistingDatabaseIT` und `EngineEvaluatesNothingTest` (Fremdprüfung Welle 1). Status und „Geprüft von" bleiben dabei unverändert. Der Auftraggeber oder die von ihm benannte Person entscheidet über jede Zeile der Abweichungstabelle und über E7 und setzt `Status: angenommen` und den Namen; ein KI-Agent setzt den Status nicht. Ohne Entscheidung bleiben die festgelegten Versionen, und Aufgabe 7 beginnt nicht. Verlangt er eine neuere Version, deren Lauf in Schritt 10 grün war, wird der Katalog geändert, Schritt 8 und `./gradlew :app:test ktlintCheck` werden wiederholt, und das ADR nennt die neue Kombination.
  Commit: `git add` für das ADR und die Ist-Aufwand-Datei; Nachricht: `docs(adr): ADR 0001 angenommen`.

---

### Aufgabe 4: Modulgrenzen im Build: Paketgerüst der sieben Module, `org.protrack.common`, `ModuleBoundaryTest` (Spring Modulith und ArchUnit) (S0-1)

**Dateien:**

- Anlegen: je `app/src/main/kotlin/org/protrack/<modul>/ModuleMetadata.kt` für `common`, `identity`, `project`, `workitem`, `workflow`, `planning`, `agile`, `query`; `app/src/main/kotlin/org/protrack/common/RevisionConflictException.kt`, `…/common/SqlFragment.kt`, `…/common/UuidV7.kt`
- Anlegen (Gegenprobe, eigener Quellsatz `archFixture`): `app/src/archFixture/kotlin/org/protrackfixture/internalaccess/InternalAccessFixture.kt`, `…/internalaccess/alpha/AlphaApi.kt`, `…/internalaccess/alpha/internal/AlphaSecret.kt`, `…/internalaccess/beta/BetaService.kt`, `app/src/archFixture/kotlin/org/protrackfixture/cycle/CycleFixture.kt`, `…/cycle/gamma/Gamma.kt`, `…/cycle/delta/Delta.kt`
- Ändern: `app/build.gradle.kts`
- Test: `app/src/test/kotlin/org/protrack/architecture/ModuleBoundaries.kt`, `…/architecture/ModuleBoundaryTest.kt`, `app/src/test/kotlin/org/protrack/common/CommonTypesTest.kt`, `…/common/UuidV7Test.kt`

**Schnittstellen:**

- Verbraucht: `ProTrackApplication` (Aufgabe 1).
- Liefert:
  - `RevisionConflictException`, `SqlFragment`, `UuidV7`: Signaturen im Kopf, Abschnitt „Gemeinsame Typen". Die Vorgabewerte von `UuidV7.generate` sind `java.time.Clock.systemUTC()` und `java.security.SecureRandom()`. Form nach RFC 9562: 48 Bit Millisekunden seit 1970, danach Zufall.
  - Testcode:
    ```kotlin
    package org.protrack.architecture

    object ModuleBoundaries {
        /** Wirft org.springframework.modulith.core.Violations oder AssertionError bei einer Verletzung. */
        fun verify(applicationClass: Class<*>)
    }
    ```
  - Je Modul eine Klasse `ModuleMetadata` mit `@org.springframework.modulith.PackageInfo` und `@org.springframework.modulith.ApplicationModule(displayName = "<modul>")`. `common` trägt zusätzlich `type = ApplicationModule.Type.OPEN`.
  - Regel für alle folgenden Aufgaben: Fremde Module benutzen nur Typen im Wurzelpaket `org.protrack.<modul>`; jedes Unterpaket ist privat.

**Schritte:**

- [ ] **1. Fremde Schnittstellen an Spring Modulith 2.2.0 prüfen und hier eintragen.** Belegt am Quelltext des Tags 2.2.0 sind: `ApplicationModules.of(Class)`; `ModulithMetadata.of(Class)` verlangt an der Wurzelklasse `@Modulith`, `@Modulithic` oder `@SpringBootApplication`; `@org.springframework.modulith.Modulithic` liegt in `spring-modulith-api`. Noch zu prüfen:

  | Annahme | Fundstelle |
  |---|---|
  | `@PackageInfo` und `ApplicationModule.Type.OPEN` | `spring-modulith-api`, Paket `org.springframework.modulith` – belegt (2.2.0-sources): `PackageInfo.java` Z. 30–32 `@Target({ ElementType.TYPE }) public @interface PackageInfo {}`; `ApplicationModule.java` Z. 80–96 `enum Type { CLOSED, OPEN }` |
  | `ApplicationModules.verify()` wirft `org.springframework.modulith.core.Violations`; die Meldung nennt die beteiligten Typen und bei einem Zyklus das Wort `Cycle` | `spring-modulith-core`, `ApplicationModules.detectViolations` und `Violations` – belegt (2.2.0-sources): `ApplicationModules.java` Z. 434–455 `verify()` ruft `detectViolations(options)` und `violations.throwIfPresent()`; Z. 611–618 `assertNoCyclesFor` mit ArchUnit `slices().assignedFrom(…).should().beFreeOfCycles()` (Meldung „Cycle detected“); `Violations.java` Z. 34 `class Violations extends RuntimeException`, Z. 101–105 `throwIfPresent()`; `ApplicationModule.java` Z. 1391 `"Module '%s' depends on non-exposed type %s within module '%s'!"` plus Zeilenumbruch und ArchUnit-Beschreibung der Abhängigkeit (nennt Quelltyp) |
  | `ApplicationModule.getIdentifier().toString()` liefert den Paketnamen des Moduls | `spring-modulith-core`, `ApplicationModuleIdentifier` – belegt mit Einschränkung (2.2.0-sources): `ApplicationModuleIdentifier.java` Z. 69–71 `toString()` gibt `identifier` zurück; `ApplicationModuleSource.java` Z. 90–92 setzt ihn ohne `@ApplicationModule(id)` auf `rootPackage.getTrailingName(pkg)`, also den Paketnamen relativ zum Wurzelpaket (`identity`, nicht `org.protrack.identity`) |

  Gibt es `@PackageInfo` nicht, tritt an die Stelle jeder `ModuleMetadata.kt` eine Datei `app/src/main/java/org/protrack/<modul>/package-info.java` mit derselben `@ApplicationModule`-Annotation. Abweichende Meldungstexte werden in Schritt 8 und 12 eingesetzt. ADR 0001 erhält dazu je eine Zeile unter „Belege".

- [ ] **2. Fehlschlagende Tests für `common` schreiben.**
  `fixed(millis)` ist `Clock.fixed(Instant.ofEpochMilli(millis), ZoneOffset.UTC)`, `Random` ist `java.util.Random`.

  | Klasse | Test | Zusicherung |
  |---|---|---|
  | `CommonTypesTest` | `revision conflict carries resource id and expected revision` | `RevisionConflictException("work_item_workflow", id, 3)` ist eine `RuntimeException` mit `resource`, `id` und `expected == 3L` |
  | `CommonTypesTest` | `sql fragment is a value` | `SqlFragment("a = :a", mapOf("a" to 1))` ist gleich einem zweiten mit denselben Werten |
  | `UuidV7Test` | `version is 7 and variant is RFC` | `UuidV7.generate()`: `version()` ist 7, `variant()` ist 2 |
  | `UuidV7Test` | `first 48 bits are the clock in milliseconds` | `UuidV7.generate(fixed(1_796_342_400_000), Random(1)).mostSignificantBits ushr 16` ist `1_796_342_400_000` |
  | `UuidV7Test` | `later clock sorts later as text` | Text der ID zu `fixed(1_796_342_400_000)` ist kleiner als der zu `fixed(1_796_342_400_001)`, beide mit `Random(1)` |
  | `UuidV7Test` | `same clock and same random source give the same id` | `generate(fixed(5), Random(42))` zweimal ergibt dieselbe ID |

- [ ] **3. Tests ausführen, Fehlschlag sehen.** Lokal: `./gradlew :app:test --tests "org.protrack.common.*"`. Erwartet: `Unresolved reference 'RevisionConflictException'`, `'SqlFragment'`, `'UuidV7'`.

- [ ] **4. Kleinste Umsetzung.** Die drei Dateien in `org.protrack.common`. `UuidV7.generate` liest genau 10 Byte aus `random` (`nextBytes`), setzt die Versions-Bits `0111` und die Varianten-Bits `10`.

- [ ] **5. Tests ausführen, grün.** Lokal: derselbe Befehl. Erwartet: 6 Tests grün.

- [ ] **6. Commit.** `git add app/src/main/kotlin/org/protrack/common app/src/test/kotlin/org/protrack/common`; Nachricht: `feat(common): RevisionConflictException, SqlFragment und UuidV7`.

- [ ] **7. Gegenprobe anlegen (absichtliche Verletzungen).** Der Quellsatz `archFixture` liegt außerhalb von `org.protrack` (die echte Prüfung sieht ihn nicht) und außerhalb des Test-Ausgabeordners (Spring Modulith blendet ihn nicht als Testklasse aus).
  - `app/build.gradle.kts`: `val archFixture by sourceSets.creating`; `"archFixtureImplementation"(platform(libs.spring.modulith.bom))` und `"archFixtureImplementation"(libs.spring.modulith.api)`; `implementation(platform(libs.spring.modulith.bom))`, `implementation(libs.spring.modulith.starter.core)`; `testImplementation(archFixture.output)`, `testImplementation(platform(libs.spring.modulith.bom))`, `testImplementation(libs.spring.modulith.starter.test)`, `testImplementation(libs.archunit)`.
  - `org.protrackfixture.internalaccess`: `@org.springframework.modulith.Modulithic class InternalAccessFixture` (Wurzel); `alpha.AlphaApi` (leer); `alpha.internal.AlphaSecret` (leer); `beta.BetaService` mit dem Feld `val secret = org.protrackfixture.internalaccess.alpha.internal.AlphaSecret()`.
  - `org.protrackfixture.cycle`: `@org.springframework.modulith.Modulithic class CycleFixture` (Wurzel); `gamma.Gamma` mit Feld vom Typ `delta.Delta?`; `delta.Delta` mit Feld vom Typ `gamma.Gamma?`.

- [ ] **8. Fehlschlagenden Test schreiben.** `ModuleBoundaryTest.kt`:

  | Test | Zusicherung |
  |---|---|
  | `application consists of the open module common and the seven stage 0 modules` | `ApplicationModules.of(ProTrackApplication::class.java).map { it.identifier.toString() }` ist `containsExactlyInAnyOrder("common", "identity", "project", "workitem", "workflow", "planning", "agile", "query")` |
  | `production code respects module boundaries` | `ModuleBoundaries.verify(ProTrackApplication::class.java)` wirft nicht |
  | `access to an internal package of another module breaks the check` | `ModuleBoundaries.verify(InternalAccessFixture::class.java)` wirft `Violations`; die Meldung enthält `AlphaSecret` und `BetaService` |
  | `cycle between two modules breaks the check` | `ModuleBoundaries.verify(CycleFixture::class.java)` wirft `Violations`; die Meldung enthält `Cycle` |
  | `production code does not use jackson 2 databind` (Prüftest, erwartet grün) | ArchUnit über `ClassFileImporter().withImportOption(DO_NOT_INCLUDE_TESTS).importPackages("org.protrack")`: `noClasses().should().dependOnClassesThat().resideInAPackage("com.fasterxml.jackson.databind..")` |

  Die Gegenprobe des Prüftests steht in Schritt 12.

- [ ] **9. Test ausführen, Fehlschlag sehen.** Lokal: `./gradlew :app:test --tests "org.protrack.architecture.ModuleBoundaryTest"`. Erwartet: `Unresolved reference 'ModuleBoundaries'`. Zwischenmeldung, falls an einer Fixture-Wurzel `@Modulithic` fehlt: Nach Schritt 10 enden die beiden Gegenproben nicht mit `Violations`, sondern mit `IllegalArgumentException` und dem Text „… is not annotated with either @Modulith, @Modulithic or @SpringBootApplication".

- [ ] **10. Kleinste Umsetzung.**
  - `ModuleBoundaries.verify`: zuerst `ApplicationModules.of(applicationClass).verify()`; danach die ArchUnit-Regel `slices().matching("<basispaket>.(*)..").should().beFreeOfCycles()` über die mit `ClassFileImporter` importierten Klassen des Basispakets (ohne Testklassen). `<basispaket>` ist das Paket von `applicationClass`; der Slice `common` ist ausgenommen. Eine Variante über `ApplicationModules.of(String)` wird nicht gebaut.
  - Die acht Dateien `ModuleMetadata.kt` nach „Liefert".

- [ ] **11. Test ausführen, grün.** Lokal: derselbe Befehl wie in Schritt 9. Erwartet: 5 Tests grün.

- [ ] **12. Abnahmekriterium „Build bricht" am echten Code nachweisen.** Vorübergehend `app/src/main/kotlin/org/protrack/identity/internal/Probe.kt` (`class Probe`) und in `app/src/main/kotlin/org/protrack/project/ProbeUser.kt` ein Feld `val p = org.protrack.identity.internal.Probe()` anlegen. Lokal: `./gradlew :app:check -x integrationTest`. Erwartet: `BUILD FAILED`, Test `production code respects module boundaries` rot mit `Module 'project' depends on non-exposed type org.protrack.identity.internal.Probe`. Beide Dateien löschen, `git status` zeigt sie nicht mehr. Gegenprobe des Prüftests: in `production code does not use jackson 2 databind` vorübergehend das Paket `org.springframework.boot..` einsetzen. Erwartet: rot mit `ProTrackApplication` in der Meldung; zurücknehmen. Danach derselbe Befehl. Erwartet: `BUILD SUCCESSFUL`.

- [ ] **13. Commit.** `git add` für `app/build.gradle.kts`, `app/src/archFixture`, die acht `ModuleMetadata.kt`, `ModuleBoundaries.kt`, `ModuleBoundaryTest.kt` und die Ist-Aufwand-Datei; Nachricht: `test(build): Modulgrenzen mit Spring Modulith und ArchUnit prüfen, mit Gegenprobe`.

---

### Aufgabe 5: Tabellenbesitz im Build: `TableOwnershipTest` mit Gegenprobe durch absichtlich verletzende Beispieldateien (S0-1)

**Dateien:**

- Anlegen (Gegenprobe, reine Textdateien): unter `app/src/test/resources/ownership-fixtures/violations/` und `…/ownership-fixtures/clean/` je die Unterordner `kotlin/org/protrack/…` und `migration/<modul>/…` mit den Dateien aus Schritt 1
- Test: `app/src/test/kotlin/org/protrack/architecture/OwnershipScanner.kt`, `app/src/test/kotlin/org/protrack/architecture/TableOwnershipTest.kt`

**Schnittstellen:**

- Verbraucht: Paketgerüst (Aufgabe 4), Ordner `db/migration/<modul>/` (Aufgabe 2), `protrack.rootDir`.
- Liefert (Testcode, auch von Aufgabe 9 benutzt):
  ```kotlin
  package org.protrack.architecture

  data class OwnershipViolation(val file: String, val rule: Rule, val module: String, val objectName: String) {
      enum class Rule {
          WRITE_FOREIGN_TABLE, READ_FOREIGN_TABLE, READ_FOREIGN_VIEW, SQL_OUTSIDE_INTERNAL,
          ENGINE_TABLE, FOREIGN_KEY_WITHOUT_RESTRICT,
      }
  }

  class OwnershipScanner(
      private val kotlinRoot: java.nio.file.Path,        // …/kotlin/org/protrack
      private val migrationRoot: java.nio.file.Path,     // …/db/migration
      private val viewReadExceptions: Set<String> = setOf("workitem -> v_project_security_level_v1"),
  ) {
      /** Name der Tabelle oder View -> besitzendes Modul. Wirft IllegalStateException, wenn zwei Module denselben Namen anlegen. */
      fun owners(): Map<String, String>
      fun views(): Set<String>
      fun violations(): List<OwnershipViolation>
  }
  ```
  `file` ist der Pfad relativ zu `kotlinRoot` beziehungsweise `migrationRoot` mit `/` als Trenner.

Die Regel selbst steht im Kopf, Abschnitt „Besitzprüfung", Buchstaben (a) bis (d). Die folgenden Punkte legen nur fest, was der Kopf offen lässt:

1. **Besitz:** In `migrationRoot/<modul>/*.sql` ergibt `CREATE [OR REPLACE] TABLE|VIEW [IF NOT EXISTS] <name>` (Groß- und Kleinschreibung egal) den Eintrag `<name> -> <modul>`. Das Modul einer Datei ist der erste Ordner unter der jeweiligen Wurzel.
2. **SQL-Text:** bei `.sql`-Dateien der ganze Inhalt ohne Kommentare (`-- …`, `/* … */`). Bei `.kt`-Dateien nur Zeichenketten-Literale (`"…"`, `"""…"""`), die ohne Beachtung der Groß- und Kleinschreibung auf `\b(SELECT\b[\s\S]*\bFROM\b|INSERT\s+INTO|UPDATE\s+\w+\s+SET|DELETE\s+FROM|MERGE\s+INTO|TRUNCATE\b|CREATE\s+(TABLE|VIEW|INDEX)|ALTER\s+TABLE|DROP\s+(TABLE|VIEW))` passen.
3. **Zu (d), `SQL_OUTSIDE_INTERNAL`:** eine `.kt`-Datei ohne Pfadsegment `internal` mit einem Literal nach Punkt 2. `objectName` ist leer.
4. **Zu (a) bis (c):** Der SQL-Text wird in Bezeichner `[A-Za-z_][A-Za-z0-9_]*` zerlegt. Für jeden Bezeichner, der klein geschrieben ein Name aus `owners()` mit fremdem Besitzer ist:
   - Vorgänger ist `REFERENCES`: erlaubt, wenn (nach einer optionalen Spaltenliste) `ON DELETE RESTRICT` folgt; sonst `FOREIGN_KEY_WITHOUT_RESTRICT`.
   - Der Name ist eine View: erlaubt für `query` und für Paare aus `viewReadExceptions`; sonst `READ_FOREIGN_VIEW`.
   - Der Name ist eine Tabelle hinter `INSERT INTO`, `UPDATE`, `DELETE FROM`, `MERGE INTO`, `TRUNCATE [TABLE]`, `ALTER TABLE [IF EXISTS] [ONLY]` oder `DROP TABLE [IF EXISTS]`: `WRITE_FOREIGN_TABLE`.
   - Der Name ist eine Tabelle an jeder anderen Stelle: `READ_FOREIGN_TABLE`, auch für `query`. Das ist strenger als (b) im Kopf und erfasst auch Kommalisten und `CREATE INDEX … ON`.
5. **`ENGINE_TABLE`** (globale Vorgabe „Engine"): ein Bezeichner beginnt mit `act_` oder `flw_`.
6. Je Datei und Kombination aus Regel und Name höchstens ein Eintrag.

**Schritte:**

- [ ] **1. Gegenprobe anlegen.** Dateien unter `ownership-fixtures/violations/`:

  | Datei | Inhalt (Kern) | Erwartete Verletzung |
  |---|---|---|
  | `migration/workitem/V9001__workitem.sql` | `CREATE TABLE work_item (id uuid PRIMARY KEY, title text);` und `CREATE VIEW v_workitem_item_v1 AS SELECT id, title FROM work_item;` | keine |
  | `migration/agile/V9002__agile.sql` | `CREATE TABLE work_item_agile (work_item_id uuid PRIMARY KEY REFERENCES work_item, rank text);` | `FOREIGN_KEY_WITHOUT_RESTRICT`, `agile`, `work_item` |
  | `kotlin/org/protrack/planning/internal/PlanWriter.kt` | `val sql = "UPDATE work_item SET title = :t WHERE id = :id"` | `WRITE_FOREIGN_TABLE`, `planning`, `work_item` |
  | `kotlin/org/protrack/agile/internal/BoardReader.kt` | `val sql = """SELECT a.rank FROM work_item_agile a JOIN work_item w ON w.id = a.work_item_id"""` | `READ_FOREIGN_TABLE`, `agile`, `work_item` |
  | `kotlin/org/protrack/planning/internal/GanttReader.kt` | `val sql = "SELECT id FROM v_workitem_item_v1"` | `READ_FOREIGN_VIEW`, `planning`, `v_workitem_item_v1` |
  | `kotlin/org/protrack/agile/AgileApi.kt` | `val sql = "SELECT rank FROM work_item_agile"` | `SQL_OUTSIDE_INTERNAL`, `agile`, leer |
  | `kotlin/org/protrack/workflow/internal/EnginePeek.kt` | `val sql = "SELECT count(*) FROM act_ru_task"` | `ENGINE_TABLE`, `workflow`, `act_ru_task` |
  | `kotlin/org/protrack/query/internal/Shortcut.kt` | `val sql = "SELECT id FROM work_item"` | `READ_FOREIGN_TABLE`, `query`, `work_item` |

  Dateien unter `ownership-fixtures/clean/`:
  - `migration/project/V9001__project.sql`: `CREATE TABLE security_level (id uuid PRIMARY KEY, rank smallint);` und `CREATE VIEW v_project_security_level_v1 AS SELECT id, rank FROM security_level;`
  - `migration/workitem/V9002__workitem.sql`: `CREATE TABLE work_item (id uuid PRIMARY KEY, security_level_id uuid REFERENCES security_level (id) ON DELETE RESTRICT);`, `CREATE VIEW v_workitem_item_v1 AS SELECT id FROM work_item;` und eine Funktion, deren Rumpf `SELECT rank FROM v_project_security_level_v1` enthält (die benannte Ausnahme).
  - `migration/agile/V9003__agile.sql`: `CREATE TABLE work_item_agile (work_item_id uuid PRIMARY KEY REFERENCES work_item ON DELETE RESTRICT, rank text); -- reads work_item in a comment only`
  - `kotlin/org/protrack/query/internal/Lists.kt`: `val sql = "SELECT w.id FROM v_workitem_item_v1 w JOIN v_project_security_level_v1 s ON s.id = w.id"`
  - `kotlin/org/protrack/planning/internal/Names.kt`: `val resource = "work_item"` und `val message = "cannot update schedule from here"` (kein SQL nach Punkt 2).

- [ ] **2. Fehlschlagenden Test schreiben.** `TableOwnershipTest.kt`. `fixture(name)` baut den Scanner über `ownership-fixtures/<name>/kotlin/org/protrack` und `…/<name>/migration`; `production` baut ihn über `app/src/main/kotlin/org/protrack` und `app/src/main/resources/db/migration`.

  | Test | Zusicherung |
  |---|---|
  | `ownership follows the migration folder` | `fixture("clean").owners()` ist genau `security_level -> project`, `v_project_security_level_v1 -> project`, `work_item -> workitem`, `v_workitem_item_v1 -> workitem`, `work_item_agile -> agile`; `views()` ist genau die beiden Views |
  | `clean fixture has no violations` | `fixture("clean").violations()` ist leer |
  | `each deliberate violation is reported with its rule` | `fixture("violations").violations()` ist `containsExactlyInAnyOrder` die sieben Einträge der Tabelle aus Schritt 1, zum Beispiel `OwnershipViolation("agile/V9002__agile.sql", Rule.FOREIGN_KEY_WITHOUT_RESTRICT, "agile", "work_item")` |
  | `the same name created by two modules is an error` | In einem `@TempDir` legen `migration/agile/V1__a.sql` und `migration/planning/V2__b.sql` beide `CREATE TABLE t (id uuid);` an; `owners()` wirft `IllegalStateException` mit `t` in der Meldung |
  | `production code and migrations respect table ownership` (Prüftest) | `production.violations()` ist leer |
  | `every migration folder is a stage 0 module and versions are unique and four digits` (Prüftest) | Es gibt mindestens eine `.sql`-Datei unter `db/migration`. Jeder Ordnername ist einer aus `identity`, `project`, `workitem`, `workflow`, `planning`, `agile`, `query`. Jeder Dateiname passt auf `^V(\d{4})__([a-z]+)_[a-z0-9_]+\.sql$`; Gruppe 1 ist über alle Dateien eindeutig; Gruppe 2 gleicht dem Ordnernamen |

  Die beiden Prüftests sind beim ersten Lauf grün; ihre Gegenprobe ist Schritt 6.

- [ ] **3. Test ausführen, Fehlschlag sehen.** Lokal: `./gradlew :app:test --tests "org.protrack.architecture.TableOwnershipTest"`. Erwartet: `Unresolved reference 'OwnershipScanner'`.

- [ ] **4. Kleinste Umsetzung.** `OwnershipScanner.kt` nach Signatur, Kopf und den Punkten 1 bis 6.

- [ ] **5. Test ausführen, grün.** Lokal: derselbe Befehl. Erwartet: 6 Tests grün.

- [ ] **6. Abnahmekriterium „Build bricht" am echten Code nachweisen (Gegenprobe der Prüftests).** Vorübergehend `app/src/main/resources/db/migration/agile/V0099__agile_probe.sql` mit `CREATE TABLE probe_agile (id uuid PRIMARY KEY);`, `app/src/main/kotlin/org/protrack/planning/internal/Probe.kt` mit `val sql = "DELETE FROM probe_agile"` und eine leere Datei `app/src/main/resources/db/migration/agile/V99__probe.sql` anlegen. Lokal: `./gradlew :app:check -x integrationTest`. Erwartet: `BUILD FAILED`; `production code and migrations respect table ownership` rot mit `WRITE_FOREIGN_TABLE` und `probe_agile`; `every migration folder …` rot wegen `V99__probe.sql`. Die drei Dateien löschen. Derselbe Befehl. Erwartet: `BUILD SUCCESSFUL`.

- [ ] **7. Commit.** `git add` für `app/src/test/resources/ownership-fixtures`, die beiden Testdateien und die Ist-Aufwand-Datei; Nachricht: `test(build): Tabellenbesitz aus dem Migrationsordner prüfen, mit Gegenprobe`.

---

### Aufgabe 6: `ci.sh` mit Unterbefehlen und Versionsprüfung (`tools/version-report.sh`, `pnpm outdated`) (S0-1)

**Dateien:**

- Anlegen: `ci.sh` (ausführbar), `tools/version-report.sh` (ausführbar), `tools/tests/run-all.sh`, `tools/tests/ci.test.sh`, `tools/tests/version-report.test.sh`, `tools/tests/fixtures/libs.versions.toml`, `tools/tests/fixtures/resolved.txt`, `tools/tests/fixtures/metadata/…/maven-metadata.xml` (drei Dateien, siehe Schritt 1)
- Ändern: `README.md`

**Schnittstellen:**

- Verbraucht: Gradle-Tasks `test`, `integrationTest`, `check`, `ktlintCheck` (Aufgaben 1 und 2); später `web/package.json` mit dem Skript `ci` (Aufgabe 32) und `perf/scripts/perf-smoke.sh` (Aufgabe 13).
- Liefert:
  - `./ci.sh [fast|versions|perf-smoke]`. Unbekanntes Argument: `usage: ci.sh [fast|versions|perf-smoke]` auf stderr, Exit-Code 2. Mit `PROTRACK_CI_DRY_RUN=1` gibt `ci.sh` jeden Befehl mit dem Präfix `+ ` aus und führt nichts aus.
  - Befehlsfolgen (Teile in eckigen Klammern nur, wenn `web/package.json` existiert):

    | Unterbefehl | Befehle in dieser Reihenfolge |
    |---|---|
    | (keiner) | `./gradlew check`; `bash tools/tests/run-all.sh`; [`pnpm --dir web install --frozen-lockfile`; `pnpm --dir web exec playwright install chromium`; `pnpm --dir web run ci`] |
    | `fast` | `./gradlew test ktlintCheck`; `bash tools/tests/run-all.sh`; [`pnpm --dir web install --frozen-lockfile`; `pnpm --dir web run lint`; `pnpm --dir web run typecheck`; `pnpm --dir web run test`] |
    | `versions` | `tools/version-report.sh --catalog gradle/libs.versions.toml --out build/reports/versions/gradle.md`; [`pnpm --dir web outdated --format json > build/reports/versions/web.json`] |
    | `perf-smoke` | `bash perf/scripts/perf-smoke.sh` |

    Der erste fehlschlagende Befehl beendet `ci.sh` mit dessen Exit-Code. Ausnahme: `versions` endet immer mit 0. Fehlt `perf/scripts/perf-smoke.sh`, endet `perf-smoke` mit `perf/scripts/perf-smoke.sh missing` und Exit-Code 1.
  - `tools/version-report.sh --catalog <toml> --out <md> [--metadata-dir <dir>] [--resolved <datei>]`. Exit-Code 0, auch wenn etwas veraltet oder nicht abrufbar ist; 2 bei falschem Aufruf.
    - **Neueste Version:** Ohne `--metadata-dir` fragt das Skript `https://repo1.maven.org/maven2/<gruppe als pfad>/<artefakt>/maven-metadata.xml` ab, für Einträge unter `[plugins]` `https://plugins.gradle.org/m2/<id als pfad>/<id>.gradle.plugin/maven-metadata.xml`. Mit `--metadata-dir` liest es dieselben Pfade unterhalb von `<dir>` (Test ohne Netz). „Neueste stabile" ist die höchste Version nach `sort -V` aus `<versions>`, die nicht auf `(?i)(alpha|beta|rc|cr|snapshot|dev|[-.]m[0-9]+)` passt.
    - **Einträge ohne Katalogversion (BOM):** Ohne `--resolved` führt das Skript `./gradlew -q :app:dependencies --configuration runtimeClasspath` und dasselbe mit `testRuntimeClasspath` aus, ebenso für `:perf`, sobald `perf/build.gradle.kts` existiert (Aufgabe 11; `jackson-kotlin` hängt nur dort), und liest alle Ausgaben; mit `--resolved` liest es stattdessen die Datei. Die aufgelöste Version einer Koordinate `<g>:<a>` ist die letzte Versionsangabe der ersten Zeile, die `<g>:<a>` enthält: der Text hinter `-> `, sonst der Text hinter dem zweiten Doppelpunkt, jeweils ohne die Anhänge ` (*)`, ` (c)`, ` (n)`.
  - Form des Berichts: Überschrift `# Versionsbericht <jjjj-mm-tt>`, dann eine Tabelle `| Eintrag | Koordinate | Verwendet | Neueste stabile | Stand |`. „Verwendet" ist die Katalogversion oder `<aufgelöste Version> (BOM)`. `Stand` ist `aktuell`, `veraltet`, `nicht abrufbar` (keine Metadaten) oder `nicht aufgelöst` (BOM-Eintrag in keiner der gelesenen Konfigurationen). Katalogwerte ohne Bibliothek oder Plugin (`jdk`, `ktlint`, `postgres-image`) stehen unter der Tabelle in der Liste `## Von Hand zu prüfen`.

**Schritte:**

- [ ] **1. Fehlschlagende Tests schreiben.** Die Testskripte sind reines Bash mit `set -euo pipefail`; jedes endet mit `echo "ok <name>"` oder mit Exit-Code 1 und der Zeile `FAIL: <was>`. Die Versionsnummern der Fixture sind Testdaten und keine Abhängigkeiten.
  - `tools/tests/fixtures/libs.versions.toml`:
    ```toml
    [versions]
    jdk = "25"
    kotlin = "2.4.21"
    archunit = "1.5.1"
    ktlint-plugin = "14.2.0"

    [libraries]
    kotlin-stdlib = { module = "org.jetbrains.kotlin:kotlin-stdlib", version.ref = "kotlin" }
    archunit = { module = "com.tngtech.archunit:archunit", version.ref = "archunit" }
    postgresql = { module = "org.postgresql:postgresql" }
    jackson-kotlin = { module = "tools.jackson.module:jackson-module-kotlin" }

    [plugins]
    ktlint = { id = "org.jlleitschuh.gradle.ktlint", version.ref = "ktlint-plugin" }
    ```
  - Metadaten unter `tools/tests/fixtures/metadata/`: `org/jetbrains/kotlin/kotlin-stdlib/maven-metadata.xml` mit `2.4.21`, `2.5.0`; `com/tngtech/archunit/archunit/maven-metadata.xml` mit `1.5.1`, `1.6.0-RC1`; `org/postgresql/postgresql/maven-metadata.xml` mit `42.7.14`, `42.7.15`. Für das Plugin und für `jackson-module-kotlin` keine Datei.
  - `tools/tests/fixtures/resolved.txt` im Format von `gradle dependencies`, mit einem BOM-Eintrag hinter der neuesten Version:
    ```text
    runtimeClasspath - Runtime classpath of source set 'main'.
    +--- org.springframework.boot:spring-boot-dependencies:4.2.0
    |    \--- org.postgresql:postgresql:42.7.14 (c)
    \--- org.postgresql:postgresql -> 42.7.14
    ```
  - `tools/tests/version-report.test.sh` ruft das Skript mit `--catalog`, `--out "$TMP/r.md"`, `--metadata-dir` und `--resolved` auf die Fixtures auf und prüft mit `grep -F`:
    ```text
    | kotlin-stdlib | org.jetbrains.kotlin:kotlin-stdlib | 2.4.21 | 2.5.0 | veraltet |
    | archunit | com.tngtech.archunit:archunit | 1.5.1 | 1.5.1 | aktuell |
    | postgresql | org.postgresql:postgresql | 42.7.14 (BOM) | 42.7.15 | veraltet |
    | jackson-kotlin | tools.jackson.module:jackson-module-kotlin | – | – | nicht aufgelöst |
    | ktlint | org.jlleitschuh.gradle.ktlint | 14.2.0 | – | nicht abrufbar |
    - jdk = 25
    ```
    Dazu: Exit-Code 0; Aufruf ohne `--out` ergibt Exit-Code 2.
  - `tools/tests/ci.test.sh` setzt `PROTRACK_CI_DRY_RUN=1` und vergleicht die Ausgabe von `./ci.sh`, `./ci.sh fast`, `./ci.sh versions`, `./ci.sh perf-smoke` zeilengenau mit der Tabelle aus „Liefert" (die Teile in eckigen Klammern genau dann, wenn `web/package.json` existiert). Dazu: `./ci.sh bogus` ergibt Exit-Code 2 und `usage:` auf stderr.
  - `tools/tests/run-all.sh`: führt jede Datei `tools/tests/*.test.sh` aus und endet mit 1, sobald eine fehlschlägt.

- [ ] **2. Tests ausführen, Fehlschlag sehen.** Lokal: `bash tools/tests/run-all.sh`. Erwartet: `ci.sh: No such file or directory` beziehungsweise `tools/version-report.sh: No such file or directory`, Exit-Code 1.

- [ ] **3. Kleinste Umsetzung.** `ci.sh` und `tools/version-report.sh` nach „Liefert". `ci.sh` wechselt zuerst in sein eigenes Verzeichnis. `version-report.sh` nutzt nur `bash`, `awk`, `sed`, `sort`, `curl`; `curl` mit `-fsS --max-time 20`.

- [ ] **4. Tests ausführen, grün.** Lokal: `bash tools/tests/run-all.sh`. Erwartet: `ok ci`, `ok version-report`, Exit-Code 0.

- [ ] **5. Echte Läufe.**
  - Lokal: `./ci.sh fast`. Erwartet: Exit-Code 0.
  - Lokal: `./ci.sh versions`. Erwartet: Exit-Code 0; `build/reports/versions/gradle.md` enthält je eine Zeile für jeden Eintrag unter `[libraries]` und `[plugins]`, keine davon `nicht abrufbar`. `nicht aufgelöst` ist nur für Einträge zulässig, die noch kein Modul benutzt (`jackson-kotlin` bis Aufgabe 11, `spring-modulith-*` bis Aufgabe 4).
  - Abgleich: Jede Zeile mit `veraltet` muss in der Abweichungstabelle von ADR 0001 stehen. Jede weitere ist ein Befund an den Auftraggeber; der Bericht bricht den Build nicht.
  - testbox: `./ci.sh`. Erwartet: Exit-Code 0, darin `integrationTest` mit den Tests aus den Aufgaben 2 und 3.

- [ ] **6. `README.md` ergänzen.** Die vier Aufrufe von `ci.sh` mit je einem Halbsatz und die Regel „vor jeder Stufe und bei jedem Abhängigkeits-Update `./ci.sh versions` ausführen und den Bericht mit der Abweichungstabelle in ADR 0001 abgleichen".

- [ ] **7. Commit.** `git add ci.sh tools README.md docs/nachweise/stufe-0-ist-aufwand.md`; Nachricht: `build(build): ci.sh mit Unterbefehlen und Versionsbericht gegen die Registries`.

---

### Aufgabe 7: Tabellen von `identity` und `project`: Benutzer, Gruppen, Rollen, Berechtigungen, Sichtbarkeitsstufen (S0-2)

**Vorbedingung:** ADR 0001 ist angenommen (Aufgabe 3, Schritt 14; E6).

**Dateien:**

- Anlegen: `app/src/main/resources/db/migration/identity/V0002__identity_users_and_groups.sql`, `app/src/main/resources/db/migration/project/V0003__project_roles_and_security_levels.sql`, `app/src/test/kotlin/org/protrack/testsupport/TestData.kt`, `app/src/test/kotlin/org/protrack/testsupport/SqlAssertions.kt`
- Ändern: `app/src/test/kotlin/org/protrack/testsupport/PostgresTestBase.kt`
- Test: `app/src/test/kotlin/org/protrack/testsupport/CleanDatabaseIT.kt`, `app/src/test/kotlin/org/protrack/identity/IdentitySchemaIT.kt`, `app/src/test/kotlin/org/protrack/project/ProjectSchemaIT.kt`

**Schnittstellen:**

- Verbraucht: `PostgresTestBase` (Aufgabe 2), `UuidV7` (Aufgabe 4), `TableOwnershipTest` (Aufgabe 5), getragene Versionskombination (Aufgabe 3).
- Liefert:
  - Tabellen `app_user`, `user_group`, `group_member` (Besitzer `identity`) und `project`, `security_level`, `project_role`, `role_permission`, `role_member` (Besitzer `project`); Spalten im Kopf, Abschnitt „Tabellen".
  - Festlegungen über die Spaltenliste hinaus:
    - Löschregeln innerhalb eines Moduls: `group_member` → `user_group` und → `app_user`, `role_permission` → `project_role`, `role_member` → `project_role` mit `ON DELETE CASCADE`; `security_level` → `project` und `project_role` → `project` mit `ON DELETE RESTRICT`.
    - Über die Modulgrenze: `role_member.group_id REFERENCES user_group (id) ON DELETE RESTRICT`.
    - `role_permission.action` mit `CHECK` auf die 13 Werte des Kopfes; Name der Bedingung `role_permission_action_check`.
    - `security_level.rank` und `project_role.clearance_rank` mit `CHECK (… >= 0)`.
    - Zwei Indizes für die Rechteprüfung: `group_member_user_idx` auf `group_member (user_id)`, `role_member_group_idx` auf `role_member (group_id)`.
  - Testhilfen:
    ```kotlin
    package org.protrack.testsupport

    /** Führt [block] aus und erwartet eine SQLException mit diesem SQLSTATE in der Ursachenkette. */
    fun assertSqlState(expected: String, block: () -> Unit)

    class TestData(private val jdbc: JdbcClient) {
        fun user(login: String): UUID
        fun group(key: String): UUID
        fun groupMember(groupId: UUID, userId: UUID)
        fun project(key: String, timeZone: String = "Europe/Berlin"): UUID
        fun securityLevel(projectId: UUID, key: String, rank: Int): UUID
        fun role(projectId: UUID, key: String, clearanceRank: Int = 0, actions: Set<String> = setOf("view")): UUID
        fun roleMember(roleId: UUID, groupId: UUID)
    }

    // in PostgresTestBase:
    protected val data: TestData          // lazy aus jdbc
    /** Leert vor jedem Test alle Tabellen in public außer act_*, flw_* und flyway_schema_history (TRUNCATE … CASCADE). */
    @BeforeEach fun cleanDatabase()
    ```
    `TestData` erzeugt jede ID mit `UuidV7.generate()` und setzt `display_name` und `name` gleich dem Schlüssel.

**Schritte:**

- [ ] **1. Fehlschlagende Tests schreiben.** Alle drei Klassen erben von `PostgresTestBase`.
  `IdentitySchemaIT.kt`:

  | Test | Handlung | Erwartung |
  |---|---|---|
  | `login is unique` | `data.user("ada")` zweimal | zweiter Aufruf `23505` |
  | `group key is unique` | `data.group("dev")` zweimal | zweiter Aufruf `23505` |
  | `membership needs an existing user and group and is unique per pair` | `g = data.group("dev")`, `u = data.user("ada")`, `data.groupMember(g, u)`; dann dasselbe Paar erneut; dann `groupMember(g, UuidV7.generate())`; dann `groupMember(UuidV7.generate(), u)` | `23505`, `23503`, `23503` |
  | `deleting a user removes the memberships` | Mitgliedschaft anlegen, `DELETE FROM app_user WHERE id = :id` | `count(*)` von `group_member` ist 0 |

  `ProjectSchemaIT.kt`. `allActions` sind die 13 Schlüssel des Kopfes als `Set<String>`:

  | Test | Handlung | Erwartung |
  |---|---|---|
  | `project key is unique and time zone is mandatory` | `data.project("PT")` zweimal; `INSERT INTO project (id, key, name) VALUES (:id, 'X', 'x')` | `23505`; `23502` |
  | `security level key and rank are unique per project and rank is not negative` | Projekte `p`, `q`; `securityLevel(p, "public", 0)` und `securityLevel(q, "public", 0)` gelingen; dann `(p, "public", 1)`, `(p, "other", 0)`, `(p, "negative", -1)` | `23505`, `23505`, `23514` |
  | `role key is unique per project and clearance defaults to 0` | `INSERT INTO project_role (id, project_id, key) VALUES (:id, :p, 'viewer')`; danach `data.role(p, "viewer")` | `clearance_rank` der Zeile ist 0; `23505` |
  | `all 13 actions of the concept are accepted and nothing else` | `data.role(p, "admin", actions = allActions)`; dann `actions = setOf("delete")`; dann `setOf("VIEW")` | `count(*)` von `role_permission` ist 13; `23514`; `23514` |
  | `a group that is member of a role cannot be deleted` | `data.roleMember(data.role(p, "viewer"), g)`; `DELETE FROM user_group WHERE id = :id` | `23001` (`ON DELETE RESTRICT`; PostgreSQL 18.7 meldet `restrict_violation`) |
  | `a project with levels or roles cannot be deleted` | `data.securityLevel(p, "public", 0)`; `DELETE FROM project WHERE id = :id` | `23001` |

  `CleanDatabaseIT.kt`:
  ```kotlin
  @TestMethodOrder(MethodOrderer.MethodName::class)
  class CleanDatabaseIT : PostgresTestBase() {
      @Test fun `a first test inserts a user`() { data.user("same") }
      @Test fun `b second test starts with empty tables`() {
          assertThat(jdbc.sql("SELECT count(*) FROM app_user").query(Long::class.java).single()).isZero()
          data.user("same")
      }
      @Test fun `c engine tables and flyway history survive cleaning`() {
          assertThat(jdbc.sql("SELECT count(*) FROM flyway_schema_history").query(Long::class.java).single()).isPositive()
          assertThat(jdbc.sql("SELECT count(*) FROM act_ge_property").query(Long::class.java).single()).isPositive()
      }
  }
  ```

- [ ] **2. Tests ausführen, Fehlschlag sehen.** Lokal: `./gradlew :app:compileTestKotlin`. Erwartet: `Unresolved reference 'data'`, `'assertSqlState'`.

- [ ] **3. Testhilfen umsetzen.** `SqlAssertions.kt`, `TestData.kt` und die Ergänzung von `PostgresTestBase` nach „Liefert".

- [ ] **4. Tests ausführen, zweiter Fehlschlag.** testbox: `./gradlew :app:integrationTest --tests "org.protrack.identity.*" --tests "org.protrack.project.*" --tests "org.protrack.testsupport.CleanDatabaseIT"`. Erwartet: alle Tests außer `c engine tables and flyway history survive cleaning` rot mit `relation "app_user" does not exist` beziehungsweise `relation "project" does not exist`.

- [ ] **5. Migrationen schreiben.** `V0002` und `V0003` nach der Tabelle im Kopf und den Festlegungen in „Liefert". Jede Fremdschlüssel-Klausel über die Modulgrenze steht wörtlich als `REFERENCES <tabelle> (<spalte>) ON DELETE RESTRICT`.

- [ ] **6. Tests ausführen, grün.** testbox: derselbe Befehl wie in Schritt 4. Erwartet: 13 Tests grün. Lokal: `./gradlew :app:test --tests "org.protrack.architecture.TableOwnershipTest"`. Erwartet: grün.

- [ ] **7. Commit.** `git add` für alle Pfade unter „Dateien" und die Ist-Aufwand-Datei; Nachricht: `feat(project): Tabellen für Benutzer, Gruppen, Rollen, Berechtigungen und Sichtbarkeitsstufen`.

---

### Aufgabe 8: Die vier Arbeitspaket-Tabellen mit Hilfstabellen, Revision je Teiltabelle und Datenbank-Invarianten (S0-2)

**Dateien:**

- Anlegen:
  - `app/src/main/resources/db/migration/project/V0004__project_view_security_level_v1.sql`
  - `app/src/main/resources/db/migration/workitem/V0005__workitem_types_counter_and_items.sql`
  - `app/src/main/resources/db/migration/workitem/V0006__workitem_security_inheritance.sql`
  - `app/src/main/resources/db/migration/workflow/V0007__workflow_definitions_and_item_state.sql`
  - `app/src/main/resources/db/migration/planning/V0008__planning_schedule_and_dependency.sql`
  - `app/src/main/resources/db/migration/agile/V0009__agile_item.sql`
  - `app/src/main/kotlin/org/protrack/workitem/WorkItemNumbers.kt`, `app/src/main/kotlin/org/protrack/workitem/internal/JdbcWorkItemNumbers.kt`
- Ändern: `app/src/test/kotlin/org/protrack/testsupport/TestData.kt`, `docs/nachweise/sicherheitspruefungen.md` (besteht seit Aufgabe 27, Commit `8bc0f3f`)
- Test: `app/src/test/kotlin/org/protrack/workitem/WorkItemNumbersIT.kt`, `…/workitem/WorkItemSchemaIT.kt`, `…/workitem/SecurityInheritanceIT.kt`, `…/workflow/WorkflowSchemaIT.kt`, `…/planning/PlanningSchemaIT.kt`, `…/agile/AgileSchemaIT.kt`, `…/architecture/RevisionPerPartIT.kt`

**Schnittstellen:**

- Verbraucht: Tabellen und `TestData` aus Aufgabe 7, `assertSqlState`, `UuidV7`.
- Liefert:
  - Tabellen `work_item_type`, `work_item_number_seq`, `work_item` (`workitem`); `workflow_definition`, `workflow_definition_version`, `workflow_status`, `work_item_workflow` (`workflow`); `work_item_schedule`, `dependency` (`planning`); `work_item_agile` (`agile`); Spalten im Kopf, Abschnitt „Tabellen".
  - View `v_project_security_level_v1` (`id`, `project_id`, `key`, `rank`). Sie entsteht hier und nicht in Aufgabe 9, weil der Trigger sie liest.
  - Festlegungen über die Spaltenliste hinaus:
    - Jeder Fremdschlüssel auf eine Tabelle eines anderen Moduls: `ON DELETE RESTRICT`. Das gilt auch für `work_item_workflow`, `work_item_schedule` und `work_item_agile` → `work_item`.
    - Innerhalb von `planning`: `dependency` → `work_item_schedule` mit `ON DELETE CASCADE`. Innerhalb von `workflow`: alle mit `ON DELETE RESTRICT`.
    - `work_item_type.capabilities` mit `CHECK (capabilities <@ ARRAY['schedulable','milestone','container','estimable','sprintable','subitem'])`.
    - `work_item_schedule.task_type` mit `CHECK (task_type IN ('fixed_duration','fixed_units','fixed_work'))`; `duration_min`, `remaining_duration_min`, `estimate_min`, `remaining_min` mit `CHECK (… >= 0)`.
    - Indexnamen: `work_item_path_gist`, `work_item_custom_gin`, `work_item_workflow_status_idx`, `dependency_project_idx`, `work_item_agile_rank_idx`.
  - Trigger `work_item_security_inheritance` auf `work_item`, `BEFORE INSERT OR UPDATE OF security_level_id, parent_id, project_id`, je Zeile. Er lehnt mit `RAISE EXCEPTION … USING ERRCODE = '23514', CONSTRAINT = 'work_item_security_inheritance'` ab, wenn
    1. die Stufe der Zeile zu einem anderen Projekt gehört als die Zeile,
    2. die Zeile ein Elternteil hat und ihr Rang größer ist als der Rang des Elternteils,
    3. die Zeile Kinder hat und ihr neuer Rang kleiner ist als der Rang eines direkten Kindes.

    Der Trigger liest Ränge nur über `v_project_security_level_v1` und sperrt die Elternzeile mit `SELECT … FOR SHARE`, damit ein gleichzeitiges Senken der Elternstufe wartet.
  - Zähler:
    ```kotlin
    package org.protrack.workitem

    interface WorkItemNumbers {
        /** Nächste Nummer im Projekt, beginnend bei 1. Atomar, lückenlos innerhalb festgeschriebener Transaktionen. */
        fun next(projectId: UUID): Long
    }
    ```
    Umsetzung `org.protrack.workitem.internal.JdbcWorkItemNumbers` (`@Repository`) mit genau dieser Anweisung:
    ```sql
    INSERT INTO work_item_number_seq (project_id, next_number) VALUES (:projectId, 2)
    ON CONFLICT (project_id) DO UPDATE SET next_number = work_item_number_seq.next_number + 1
    RETURNING next_number - 1
    ```
  - `TestData`, ergänzt:
    ```kotlin
    fun type(key: String, capabilities: Set<String> = emptySet()): UUID
    /** Legt nur die Zeile in work_item an. number aus work_item_number_seq, path aus dem Pfad des Elternteils plus number. */
    fun workItem(projectId: UUID, typeId: UUID, securityLevelId: UUID, parentId: UUID? = null, title: String = "item"): UUID
    fun workflowStatus(definitionKey: String = "default", statusKey: String = "open", category: String = "open", isEnd: Boolean = false): Pair<UUID, UUID>   // (statusId, definitionVersionId)
    fun workflowRow(workItemId: UUID, statusId: UUID, definitionVersionId: UUID)
    fun scheduleRow(workItemId: UUID)
    fun agileRow(workItemId: UUID, rank: String)
    ```

**Schritte:**

Die Aufgabe läuft in drei Testzyklen. Jeder Zyklus endet mit einem Commit.

*Zyklus A: `workitem`-Tabellen und Zähler*

- [ ] **1. Fehlschlagende Tests schreiben.**
  `WorkItemNumbersIT.kt`:
  ```kotlin
  class WorkItemNumbersIT : PostgresTestBase() {
      @Autowired lateinit var numbers: WorkItemNumbers

      @Test
      fun `numbers start at 1 per project and count independently`() {
          val p = data.project("PT"); val q = data.project("QQ")
          assertThat(listOf(numbers.next(p), numbers.next(p), numbers.next(q), numbers.next(p))).containsExactly(1L, 2L, 1L, 3L)
      }

      @Test
      fun `8 threads drawing 50 numbers each get 1 to 400 without duplicate or gap`() {
          val p = data.project("PT")
          val pool = Executors.newFixedThreadPool(8)
          val drawn = (1..8).map { pool.submit<List<Long>> { (1..50).map { numbers.next(p) } } }.flatMap { it.get(60, TimeUnit.SECONDS) }
          pool.shutdown()
          assertThat(drawn.sorted()).isEqualTo((1L..400L).toList())
      }
  }
  ```
  `WorkItemSchemaIT.kt`. Jeder Test beginnt mit `p = data.project("PT")`, `t = data.type("task")`, `s = data.securityLevel(p, "public", 0)`:

  | Test | Handlung | Erwartung |
  |---|---|---|
  | `revision starts at 1 and custom defaults to an empty object` | `data.workItem(p, t, s)` | Zeile hat `revision` 1, `custom::text` gleich `{}`, `number` 1, `path::text` gleich `1` |
  | `number is unique per project` | nach einem `data.workItem(p, t, s)` ein direktes `INSERT INTO work_item (id, project_id, number, type_id, title, path, security_level_id)` mit `number` 1 und `path` `'1'` | `23505` |
  | `parent must be in the same project` | Elternteil in Projekt `QQ` mit eigener Stufe; `data.workItem(p, t, s, parentId = foreignParent)` | `23503` |
  | `path holds the numbers of the ancestors and answers subtree queries` | Wurzel, Kind der Wurzel, Enkel, dazu eine zweite Wurzel | `SELECT path::text FROM work_item WHERE path <@ '1' ORDER BY number` liefert genau `1`, `1.2`, `1.2.3` |
  | `capabilities accept only the six values of the concept` | `data.type("all", <alle sechs Werte>)` gelingt; `data.type("bad", setOf("flying"))` | `23514` |
  | `level and type referenced by a work item cannot be deleted` | nach `data.workItem(p, t, s)`: `DELETE FROM security_level WHERE id = :id`; `DELETE FROM work_item_type WHERE id = :id` | `23001` für die Stufe (`ON DELETE RESTRICT`), `23503` für den Typ (keine Löschregel) |

- [ ] **2. Tests ausführen, Fehlschlag sehen.** Lokal: `./gradlew :app:compileTestKotlin`. Erwartet: `Unresolved reference 'WorkItemNumbers'`, `'type'`, `'workItem'`.

- [ ] **3. Signaturen anlegen.** `WorkItemNumbers.kt`, `JdbcWorkItemNumbers.kt` (mit der Anweisung aus „Liefert") und die Ergänzungen in `TestData`. Noch keine Migration.

- [ ] **4. Tests ausführen, zweiter Fehlschlag.** testbox: `./gradlew :app:integrationTest --tests "org.protrack.workitem.WorkItem*"`. Erwartet: rot mit `relation "work_item_number_seq" does not exist` und `relation "work_item_type" does not exist`.

- [ ] **5. Migrationen schreiben.** `V0004` (`CREATE VIEW v_project_security_level_v1 AS SELECT id, project_id, key, rank FROM security_level;`) und `V0005`.

- [ ] **6. Tests ausführen, grün.** testbox: derselbe Befehl wie in Schritt 4. Erwartet: 8 Tests grün.

- [ ] **7. Commit.** `git add` für `V0004`, `V0005`, `app/src/main/kotlin/org/protrack/workitem`, `WorkItemNumbersIT.kt`, `WorkItemSchemaIT.kt`, `TestData.kt`; Nachricht: `feat(workitem): Tabelle work_item mit Typen, atomarem Nummernzähler und Elternbindung im Projekt`.

*Zyklus B: Vererbung der Sichtbarkeit (Prüfschwerpunkt 1, sicherheitskritisch)*

- [ ] **8. Fehlschlagenden Test schreiben.** `SecurityInheritanceIT.kt`:
  ```kotlin
  class SecurityInheritanceIT : PostgresTestBase() {
      private lateinit var p: UUID; private lateinit var t: UUID
      private lateinit var public: UUID; private lateinit var internal: UUID; private lateinit var secret: UUID

      @BeforeEach
      fun levels() {
          p = data.project("PT"); t = data.type("task")
          public = data.securityLevel(p, "public", 0); internal = data.securityLevel(p, "internal", 1); secret = data.securityLevel(p, "secret", 2)
      }

      private fun setLevel(item: UUID, level: UUID) =
          jdbc.sql("UPDATE work_item SET security_level_id = :l WHERE id = :id").param("l", level).param("id", item).update()

      private fun assertRejected(block: () -> Unit) {
          assertThatThrownBy { block() }.hasStackTraceContaining("work_item_security_inheritance")
          assertSqlState("23514", block)
      }

      @Test fun `a root item may carry any level`() { data.workItem(p, t, secret) }

      @Test fun `a child may be as restrictive as its parent or more open`() {
          val parent = data.workItem(p, t, internal)
          data.workItem(p, t, internal, parentId = parent)
          data.workItem(p, t, public, parentId = parent)
      }

      @Test fun `a child more restrictive than its parent is rejected on insert`() {
          val parent = data.workItem(p, t, internal)
          assertRejected { data.workItem(p, t, secret, parentId = parent) }
      }

      @Test fun `raising the level of a child above its parent is rejected on update`() {
          val parent = data.workItem(p, t, internal); val child = data.workItem(p, t, public, parentId = parent)
          assertRejected { setLevel(child, secret) }
      }

      @Test fun `lowering the level of a parent below a child is rejected`() {
          val parent = data.workItem(p, t, secret); data.workItem(p, t, internal, parentId = parent)
          assertRejected { setLevel(parent, public) }
          setLevel(parent, internal)                         // gleich dem Kind: erlaubt
      }

      @Test fun `moving a child under a more open parent is rejected`() {
          val open = data.workItem(p, t, public); val child = data.workItem(p, t, internal)
          assertRejected { jdbc.sql("UPDATE work_item SET parent_id = :n WHERE id = :id").param("n", open).param("id", child).update() }
      }

      @Test fun `a level of another project is rejected`() {
          val q = data.project("QQ"); val foreign = data.securityLevel(q, "public", 0)
          assertRejected { data.workItem(p, t, foreign) }
      }

      @Test fun `changing only the title does not run into the check`() {
          val parent = data.workItem(p, t, internal); val child = data.workItem(p, t, public, parentId = parent)
          assertThat(jdbc.sql("UPDATE work_item SET title = 'new' WHERE id = :id").param("id", child).update()).isEqualTo(1)
      }

      @Test fun `a child insert waits for an uncommitted change of the parent level`() {
          val parent = data.workItem(p, t, secret)
          dataSource.connection.use { c1 ->
              c1.autoCommit = false
              c1.prepareStatement("UPDATE work_item SET security_level_id = ? WHERE id = ?").use { it.setObject(1, public); it.setObject(2, parent); it.executeUpdate() }
              dataSource.connection.use { c2 ->
                  c2.createStatement().use { it.execute("SET lock_timeout = '500ms'") }
                  val ex = catchThrowableOfType(SQLException::class.java) {
                      c2.prepareStatement(
                          "INSERT INTO work_item (id, project_id, number, type_id, title, path, security_level_id, parent_id) VALUES (?, ?, 99, ?, 'x', '1.99', ?, ?)",
                      ).use { it.setObject(1, UuidV7.generate()); it.setObject(2, p); it.setObject(3, t); it.setObject(4, secret); it.setObject(5, parent); it.executeUpdate() }
                  }
                  assertThat(ex.sqlState).isEqualTo("55P03")       // lock_not_available
              }
              c1.rollback()
          }
      }
  }
  ```

- [ ] **9. Test ausführen, Fehlschlag sehen.** testbox: `./gradlew :app:integrationTest --tests "org.protrack.workitem.SecurityInheritanceIT"`. Erwartet: die fünf Ablehnungstests rot mit `Expecting code to raise a throwable`, der Sperrtest rot (`ex` ist `null`); die drei Erlaubnistests grün.

- [ ] **10. Kleinste Umsetzung.** `V0006__workitem_security_inheritance.sql`: Funktion `work_item_security_inheritance()` in `plpgsql` und der Trigger nach „Liefert".

- [ ] **11. Test ausführen, grün.** testbox: derselbe Befehl. Erwartet: 9 Tests grün. Lokal: `./gradlew :app:test --tests "org.protrack.architecture.TableOwnershipTest"`. Erwartet: grün; der Lesezugriff von `workitem` auf `v_project_security_level_v1` ist die benannte Ausnahme.

- [ ] **12. Menschliche Prüfung und Commit.** Der Prüfer liest `V0006` und `SecurityInheritanceIT` und bestätigt die drei Ablehnungsregeln. Sein Name steht als Trailer im Commit und in einer Zeile für „Vererbung der Sichtbarkeit (Trigger)" in `docs/nachweise/sicherheitspruefungen.md`. Die Datei besteht seit Commit `8bc0f3f` (Aufgabe 27); hier kommt nur die Zeile dazu, die Kopfzeile und die Zeile „Ausdrucksprüfer" bleiben unverändert.
  ```bash
  git add docs/nachweise/sicherheitspruefungen.md app/src/main/resources/db/migration/workitem/V0006__workitem_security_inheritance.sql \
    app/src/test/kotlin/org/protrack/workitem/SecurityInheritanceIT.kt
  git commit -m "feat(workitem): Kind nie restriktiver als Elternteil per Trigger erzwingen" -m "Reviewed-by: <Name des Prüfers>"
  ```

*Zyklus C: Teiltabellen von `workflow`, `planning`, `agile` und Gesamtlauf*

- [ ] **13. Fehlschlagende Tests schreiben.** Jede Klasse erbt von `PostgresTestBase` und legt in `@BeforeEach` ein Projekt `p`, einen Typ, eine Stufe mit Rang 0 und zwei Arbeitspakete `a` und `b` an.
  `WorkflowSchemaIT.kt`. `(status, version)` ist das Ergebnis von `data.workflowStatus()`:

  | Test | Handlung | Erwartung |
  |---|---|---|
  | `state row starts with revision 1 and without instance` | `data.workflowRow(a, status, version)` | `revision` 1, `process_instance_id` ist `NULL` |
  | `one state row per work item` | dieselbe Zeile ein zweites Mal | `23505` |
  | `status category accepts open in_progress done only` | `data.workflowStatus(statusKey = "x", category = "closed")` | `23514` |
  | `status key is unique per definition and version number per definition` | nach `data.workflowStatus(definitionKey = "d", statusKey = "open")`: zweiter Status `open` in Definition `d`; zweite Zeile in `workflow_definition_version` mit `version` 1 in `d` | je `23505` |
  | `a work item with a state row cannot be deleted and a used status neither` | nach `workflowRow`: `DELETE FROM work_item WHERE id = :a`; `DELETE FROM workflow_status WHERE id = :status` | je `23001` (`ON DELETE RESTRICT`) |

  `PlanningSchemaIT.kt`. `dep(pred, succ, type = "FS")` schreibt `INSERT INTO dependency (id, project_id, predecessor_id, successor_id, type)`; `set(column, value)` ist `UPDATE work_item_schedule SET <column> = :v WHERE work_item_id = :a`:

  | Test | Handlung | Erwartung |
  |---|---|---|
  | `schedule row has the defaults of the concept` | `data.scheduleRow(a)` | `schedule_mode` `auto`, `task_type` `fixed_duration`, `effort_driven` false, `constraint_type` `asap`, `dates_derived` false, `revision` 1 |
  | `mode constraint type and percent are checked` | nach `scheduleRow(a)`: `set("schedule_mode", "maybe")`, `set("constraint_type", "alap")`, `set("percent_done", 101)`, `set("duration_min", -1)`; zuletzt `set("percent_done", 100)` | viermal `23514`; der letzte Aufruf ändert 1 Zeile |
  | `dependency is unique per pair has a known type and no self reference` | Planzeilen für `a` und `b`; `dep(a, b)`; dann `dep(a, b, "SS")`, `dep(b, a, "XX")`, `dep(a, a)`; zuletzt `dep(b, a)` | `23505`, `23514`, `23514`; `dep(b, a)` gelingt (anderes Paar; Zyklen prüft der Rechenkern) |
  | `dependency needs schedule rows and lag defaults to 0` | nur `scheduleRow(a)`, dann `dep(a, b)`; danach `scheduleRow(b)` und `dep(a, b)` | `23503`; danach ist `lag_min` 0 |

  `AgileSchemaIT.kt`:

  | Test | Handlung | Erwartung |
  |---|---|---|
  | `rank sorts bytewise` | `data.agileRow(a, "a")`, `data.agileRow(b, "B")` | `SELECT rank FROM work_item_agile ORDER BY rank` liefert `B`, `a` |
  | `rank is mandatory and sprint and release are free in stage 0` | `INSERT INTO work_item_agile (work_item_id) VALUES (:a)`; dann ein `INSERT` mit `rank = 'm'` und zwei frei erzeugten UUIDs für `sprint_id` und `release_id` | `23502`; das zweite `INSERT` gelingt |

  `RevisionPerPartIT.kt` (Revision je Teiltabelle, 3.2 und 3.3):
  ```kotlin
  class RevisionPerPartIT : PostgresTestBase() {
      private val parts = mapOf(
          "work_item" to "id", "work_item_workflow" to "work_item_id",
          "work_item_schedule" to "work_item_id", "work_item_agile" to "work_item_id",
      )
      private val touch = mapOf(
          "work_item" to "title = 'changed'", "work_item_workflow" to "process_instance_id = 'p1'",
          "work_item_schedule" to "duration_min = 60", "work_item_agile" to "rank = 'z'",
      )
      private lateinit var item: UUID

      @BeforeEach fun item() { /* Projekt, Typ, Stufe, ein Arbeitspaket mit allen vier Zeilen */ }

      private fun revision(table: String) =
          jdbc.sql("SELECT revision FROM $table WHERE ${parts.getValue(table)} = :id").param("id", item).query(Long::class.java).single()

      private fun write(table: String, expected: Long) =
          jdbc.sql("UPDATE $table SET ${touch.getValue(table)}, revision = revision + 1 WHERE ${parts.getValue(table)} = :id AND revision = :expected")
              .param("id", item).param("expected", expected).update()

      @ParameterizedTest @ValueSource(strings = ["work_item", "work_item_workflow", "work_item_schedule", "work_item_agile"])
      fun `write with the right revision raises only the revision of that part`(table: String) {
          assertThat(write(table, 1)).isEqualTo(1)
          parts.keys.forEach { assertThat(revision(it)).`as`(it).isEqualTo(if (it == table) 2L else 1L) }
      }

      @ParameterizedTest @ValueSource(strings = ["work_item", "work_item_workflow", "work_item_schedule", "work_item_agile"])
      fun `write with a stale revision changes no row`(table: String) {
          write(table, 1)
          assertThat(write(table, 1)).isZero()
          assertThat(revision(table)).isEqualTo(2L)
      }

      @Test fun `a schedule write holds no lock that blocks a workflow write on the same work item`() {
          dataSource.connection.use { c1 ->
              c1.autoCommit = false
              c1.createStatement().use { it.executeUpdate("UPDATE work_item_schedule SET duration_min = 5, revision = revision + 1 WHERE work_item_id = '$item'") }
              dataSource.connection.use { c2 ->
                  c2.createStatement().use { it.execute("SET lock_timeout = '500ms'") }
                  val changed = c2.createStatement().use { it.executeUpdate("UPDATE work_item_workflow SET process_instance_id = 'p2', revision = revision + 1 WHERE work_item_id = '$item'") }
                  assertThat(changed).isEqualTo(1)
              }
              c1.rollback()
          }
      }
  }
  ```

- [ ] **14. Tests ausführen, Fehlschlag sehen.** Lokal: `./gradlew :app:compileTestKotlin`. Erwartet: `Unresolved reference 'workflowStatus'`, `'workflowRow'`, `'scheduleRow'`, `'agileRow'`. Nach dem Ergänzen von `TestData`, testbox: `./gradlew :app:integrationTest --tests "org.protrack.workflow.WorkflowSchemaIT" --tests "org.protrack.planning.*" --tests "org.protrack.agile.*" --tests "org.protrack.architecture.RevisionPerPartIT"`. Erwartet: rot mit `relation "workflow_definition" does not exist`, `relation "work_item_schedule" does not exist`, `relation "work_item_agile" does not exist`.

- [ ] **15. Migrationen schreiben.** `V0007`, `V0008`, `V0009` nach dem Kopf und nach „Liefert".

- [ ] **16. Tests ausführen, grün.** testbox: derselbe Befehl wie in Schritt 14. Erwartet: 20 Tests grün (5 + 4 + 2 + 9). Lokal: `./gradlew :app:test --tests "org.protrack.architecture.TableOwnershipTest"`. Erwartet: grün.

- [ ] **17. Ganze Suite.** testbox: `./ci.sh`. Erwartet: Exit-Code 0. `RestartOnExistingDatabaseIT` aus Aufgabe 3 belegt dabei, dass der zweite Start mit den Migrationen `V0001` bis `V0009` nichts ändert.

- [ ] **18. Commit.** `git add` für `V0007`, `V0008`, `V0009`, die vier Testklassen aus Schritt 13, `TestData.kt` und die Ist-Aufwand-Datei; Nachricht: `feat(workitem): Teiltabellen für Ablauf, Plan und Rang mit eigener Revision und Invarianten`.

---

### Aufgabe 9: Leseviews `_v1` je Modul und `ViewContractTest` (S0-2)

**Dateien:**

- Anlegen:
  - `app/src/main/resources/db/migration/identity/V0010__identity_views_v1.sql`
  - `app/src/main/resources/db/migration/project/V0011__project_views_v1.sql`
  - `app/src/main/resources/db/migration/workitem/V0012__workitem_views_v1.sql`
  - `app/src/main/resources/db/migration/workflow/V0013__workflow_views_v1.sql`
  - `app/src/main/resources/db/migration/planning/V0014__planning_views_v1.sql`
  - `app/src/main/resources/db/migration/agile/V0015__agile_views_v1.sql`
  - elf Vertragsdateien `app/src/test/resources/view-contracts/<view>.txt`
- Test: `app/src/test/kotlin/org/protrack/architecture/ViewContractTest.kt`, `app/src/test/kotlin/org/protrack/architecture/ViewContentIT.kt`

**Schnittstellen:**

- Verbraucht: Tabellen aus den Aufgaben 7 und 8, `v_project_security_level_v1` (Aufgabe 8), `OwnershipScanner` (Aufgabe 5).
- Liefert: die elf Views aus dem Kopf, Abschnitt „Leseviews", mit genau den dort genannten Spalten in dieser Reihenfolge. Jede View nennt ihre Spalten ausdrücklich, kein `SELECT *`. Festlegungen dazu:
  - `v_project_role_grant_v1`: `SELECT pr.project_id, rm.group_id, rp.action, pr.clearance_rank FROM project_role pr JOIN role_permission rp ON rp.role_id = pr.id JOIN role_member rm ON rm.role_id = pr.id`.
  - `v_workflow_item_v1`: `work_item_workflow` verbunden mit `workflow_status`; `status_key` ist `workflow_status.key`, `status_category` ist `workflow_status.category`.
  - Form der Vertragsdatei: je Zeile `<spalte> <udt_name>` in der Reihenfolge von `ordinal_position`, Zeilenende `\n`. Zuordnung der Typen: `uuid` → `uuid`, `text` → `text`, `bigint` → `int8`, `int` → `int4`, `smallint` → `int2`, `boolean` → `bool`, `timestamptz` → `timestamptz`, `jsonb` → `jsonb`, `ltree` → `ltree`, `text[]` → `_text`, `numeric(6,1)` → `numeric`.

**Schritte:**

- [ ] **1. Verträge schreiben (sie sind die Erwartung).** Elf Dateien. Zwei Beispiele wörtlich:
  `v_project_role_grant_v1.txt`:
  ```text
  project_id uuid
  group_id uuid
  action text
  clearance_rank int2
  ```
  `v_workflow_item_v1.txt`:
  ```text
  work_item_id uuid
  status_id uuid
  status_key text
  status_category text
  definition_version_id uuid
  revision int8
  ```
  `v_workitem_item_v1.txt` hat 15 Zeilen und `v_planning_schedule_v1.txt` 18 Zeilen, jeweils in der Spaltenfolge der Tabelle im Kopf. Die übrigen sieben folgen der Tabelle „Leseviews" und der Typzuordnung.

- [ ] **2. Fehlschlagende Tests schreiben.**
  `ViewContractTest : PostgresTestBase()`. `contracts()` liest je Datei in `app/src/test/resources/view-contracts` die nicht leeren Zeilen, Schlüssel ist der Dateiname ohne `.txt`. `viewsInDatabase()` ist `SELECT table_name FROM information_schema.views WHERE table_schema = 'public'`.

  | Test | Zusicherung |
  |---|---|
  | `the eleven views of stage 0 exist and nothing else` | `viewsInDatabase()` ist `containsExactlyInAnyOrder` die elf Namen aus dem Kopf |
  | `every view has a contract and every contract a view` | `contracts().keys` ist `containsExactlyInAnyOrderElementsOf(viewsInDatabase())` |
  | `columns and types of every view equal its contract` | je Vertrag: `SELECT column_name \|\| ' ' \|\| udt_name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = :v ORDER BY ordinal_position` ist `containsExactlyElementsOf` der Vertragszeilen; der Viewname steht in der Fehlermeldung |
  | `view names follow the scheme and the module prefix equals the owning folder` | jeder Name passt auf `^v_(identity\|project\|workitem\|workflow\|planning\|agile)_[a-z_]+_v[1-9][0-9]*$`; Gruppe 1 gleicht `OwnershipScanner(…).owners()[view]` über den echten Code |
  | `no migration replaces or drops a published view` | keine `.sql`-Datei unter `db/migration` enthält (ohne Beachtung der Groß- und Kleinschreibung) `OR REPLACE VIEW`, `DROP VIEW`, `ALTER VIEW`; keine passt auf `(?i)CREATE\s+VIEW[\s\S]*?SELECT\s+\*` |

  `ViewContentIT.kt` (erbt von `PostgresTestBase`):

  | Test | Datenlage | Zusicherung |
  |---|---|---|
  | `role grant view yields one row per role, action and member group` | Projekt `p`; Gruppen `g1`, `g2`; Rolle `editor` mit `clearanceRank = 1` und den Aktionen `view`, `edit`, beide Gruppen als Mitglied; Rolle `empty` mit `view` ohne Mitglied | `v_project_role_grant_v1` hat 4 Zeilen; die Menge der `action` ist `view`, `edit`; jede Zeile hat `project_id = p` und `clearance_rank = 1` |
  | `workflow item view carries key and category of the current status` | ein Arbeitspaket mit Zeile auf einem Status `in_review` der Kategorie `in_progress` | Zeile in `v_workflow_item_v1`: `status_key` `in_review`, `status_category` `in_progress`, `revision` 1 |
  | `rank keeps bytewise order through the agile view` | zwei Arbeitspakete mit Rang `a` und `B` | `SELECT rank FROM v_agile_item_v1 ORDER BY rank` liefert `B`, `a` |

- [ ] **3. Tests ausführen, Fehlschlag sehen.** testbox: `./gradlew :app:integrationTest --tests "org.protrack.architecture.View*"`. Erwartet: `the eleven views …` rot (nur `v_project_security_level_v1` vorhanden), `every view has a contract …` rot, `columns and types …` rot mit leerer Ist-Liste für zehn Views, `ViewContentIT` rot mit `relation "v_project_role_grant_v1" does not exist`. Die Fälle `view names follow the scheme …` und `no migration replaces or drops …` sind hier grün; sie entstehen vor den Migrationen, die sie bewachen, und werden in Schritt 6 einmal rot gezeigt.

- [ ] **4. Kleinste Umsetzung.** Die sechs Migrationen `V0010` bis `V0015` mit je `CREATE VIEW <name> AS SELECT <spalten> FROM …`.

- [ ] **5. Tests ausführen, grün.** testbox: derselbe Befehl. Erwartet: 8 Tests grün. Lokal: `./gradlew :app:test --tests "org.protrack.architecture.TableOwnershipTest"`. Erwartet: grün (jede View liest nur Tabellen ihres Moduls).

- [ ] **6. Gegenprobe „veröffentlichte View wird nie geändert", mit Rücknahme.** Zwei vorübergehende Änderungen: in `v_agile_item_v1.txt` die Zeile `revision int8` löschen; `app/src/main/resources/db/migration/agile/V0098__agile_probe.sql` mit `CREATE OR REPLACE VIEW v_agile_item_v1 AS SELECT work_item_id, rank, sprint_id, release_id, revision FROM work_item_agile;` anlegen. testbox: `./gradlew :app:integrationTest --tests "org.protrack.architecture.ViewContractTest"`. Erwartet: `columns and types of every view equal its contract` rot mit `[v_agile_item_v1]`; `no migration replaces or drops a published view` rot mit `V0098__agile_probe.sql`. Beides zurücknehmen (`git checkout -- app/src/test/resources/view-contracts`, Probedatei löschen); `git status` ist sauber.

- [ ] **7. Commit.** `git add` für alle Pfade unter „Dateien" und die Ist-Aufwand-Datei; Nachricht: `feat(query): versionierte Leseviews _v1 je Modul mit Spaltenvertrag`.

---

### Aufgabe 10: Rechteprüfung in SQL: `AccessPredicate`, `WorkItemQueries.list` und `count`, Angriffstests (S0-2)

**Dateien:**

- Anlegen: `app/src/main/kotlin/org/protrack/project/PermissionAction.kt`, `app/src/main/kotlin/org/protrack/query/AccessPredicate.kt`, `app/src/main/kotlin/org/protrack/query/WorkItemQueries.kt`, `app/src/main/kotlin/org/protrack/query/internal/AccessPredicateSql.kt`, `app/src/main/kotlin/org/protrack/query/internal/JdbcWorkItemQueries.kt`, `app/src/main/kotlin/org/protrack/query/internal/KeysetCursor.kt`
- Test: `app/src/test/kotlin/org/protrack/project/PermissionActionTest.kt`, `app/src/test/kotlin/org/protrack/project/PermissionActionIT.kt`, `app/src/test/kotlin/org/protrack/query/AccessPredicateTest.kt`, `app/src/test/kotlin/org/protrack/query/KeysetPageTest.kt`, `app/src/test/kotlin/org/protrack/query/WorkItemQueriesAccessIT.kt`, `app/src/test/kotlin/org/protrack/query/WorkItemQueriesPagingIT.kt`, `app/src/test/kotlin/org/protrack/query/QueryAccessRuleTest.kt`

**Schnittstellen:**

- Verbraucht: Views aus Aufgabe 9, `SqlFragment` (Aufgabe 4), `TestData`, `role_permission_action_check` (Aufgabe 7).
- Liefert: `PermissionAction`, `AccessPredicate`, `WorkItemFilter`, `WorkItemSort`, `KeysetPage`, `WorkItemRow`, `WorkItemPage`, `WorkItemQueries`. Signaturen, Wortlaut der Bedingung und Muster des Alias: Kopf, Abschnitt „Rechteprüfung in SQL". Nachtrag 2026-12-11: Ein neuer Wortlaut bei gleicher Signatur ist dort als Vorschlag zu E-G3-4 eingetragen; umgesetzt wird er in Aufgabe 45 (Gruppe E), nicht hier. Darüber hinaus:
  - `org.protrack.query.internal.AccessPredicateSql` ist ein `internal object` mit `fun workItem(itemAlias: String): String`. `AccessPredicate` prüft den Alias und baut das `SqlFragment` mit `params = mapOf("userId" to userId, "action" to action.key)`.
  - `KeysetPage`: `size` außerhalb von 1 bis 200 führt im `init` zu `IllegalArgumentException`.
  - `JdbcWorkItemQueries` (`@Repository`, Konstruktor `(jdbc: JdbcClient)`) liest `v_workitem_item_v1 w` mit `JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id`. `list` und `count` fragen immer mit `PermissionAction.VIEW`.
  - `WorkItemSort.NUMBER_ASC`: `LEFT JOIN v_agile_item_v1 a`, Ordnung `w.number, w.id`, Fortsetzung `(w.number, w.id) > (:afterNumber, :afterId)`.
  - `WorkItemSort.RANK_ASC`: `JOIN v_agile_item_v1 a` (nur Arbeitspakete mit Rang), Ordnung `a.rank, w.id`, Fortsetzung `(a.rank, w.id) > (:afterRank, :afterId)`.
  - `list` holt `size + 1` Zeilen; gibt es die zusätzliche Zeile, ist `next` der Cursor der letzten gelieferten Zeile, sonst `null`.
  - Cursor (`KeysetCursor`): Base64-URL ohne Füllzeichen über den UTF-8-Text `N|<number>|<id>` beziehungsweise `R|<rank>|<id>`. Ein nicht lesbarer Cursor oder einer der anderen Sortierung führt zu `IllegalArgumentException`. Der Cursor trägt keine Rechte; die Bedingung aus `AccessPredicate` gilt bei jeder Seite neu.
  - Filter: `projectId` → `w.project_id = :projectId`, `ownerId` → `w.owner_id = :ownerId`, `statusCategory` → `wf.status_category = :statusCategory`.

**Schritte:**

*Zyklus A: `PermissionAction` und `AccessPredicate`*

- [ ] **1. Fehlschlagende Tests schreiben.**
  `PermissionActionTest.kt`:
  ```kotlin
  @Test
  fun `keys are the 13 actions of the concept`() {
      assertThat(PermissionAction.entries.map { it.key }).containsExactly(
          "view", "create", "edit", "transition", "approve", "plan", "set_baseline", "close_version",
          "publish_release", "deploy_workflow", "start_migration", "approve_plugin", "administer",
      )
  }
  ```
  `PermissionActionIT.kt` (Enum und `CHECK` der Datenbank stimmen überein):
  ```kotlin
  class PermissionActionIT : PostgresTestBase() {
      @Test
      fun `database accepts every key of the enum`() {
          val p = data.project("PT")
          data.role(p, "all", actions = PermissionAction.entries.map { it.key }.toSet())
          assertThat(jdbc.sql("SELECT count(*) FROM role_permission").query(Long::class.java).single()).isEqualTo(13)
      }

      @Test
      fun `database rejects a key outside the enum`() {
          val p = data.project("PT")
          assertThat(PermissionAction.entries.map { it.key }).doesNotContain("delete")
          assertSqlState("23514") { data.role(p, "bad", actions = setOf("delete")) }
      }
  }
  ```
  `AccessPredicateTest.kt`:
  ```kotlin
  class AccessPredicateTest {
      private val user = UUID.fromString("018f3a2e-0000-7000-8000-000000000001")
      private fun String.squash() = trim().replace(Regex("""\s+"""), " ")

      @Test
      fun `fragment for alias w has the wording of the plan`() {
          val fragment = AccessPredicate.workItem("w", user)
          assertThat(fragment.sql.squash()).isEqualTo(
              """
              EXISTS ( SELECT 1 FROM v_identity_group_member_v1 gm
              JOIN v_project_role_grant_v1 rg ON rg.group_id = gm.group_id
              JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id
              WHERE gm.user_id = :userId AND rg.project_id = w.project_id AND rg.action = :action
              AND sl.rank <= rg.clearance_rank )
              """.squash(),
          )
          assertThat(fragment.params).isEqualTo(mapOf("userId" to user, "action" to "view"))
      }

      @Test
      fun `action and alias are taken from the arguments`() {
          val fragment = AccessPredicate.workItem("wi_2", user, PermissionAction.EDIT)
          assertThat(fragment.sql).contains("wi_2.security_level_id", "wi_2.project_id").doesNotContain("w.security_level_id")
          assertThat(fragment.params["action"]).isEqualTo("edit")
      }

      @ParameterizedTest
      @ValueSource(strings = ["", "W", "1w", "w w", "w;--", "w)", "w.x", "abcdefghijklmnopq", "wä"])
      fun `alias outside the pattern is rejected`(alias: String) {
          assertThatThrownBy { AccessPredicate.workItem(alias, user) }.isInstanceOf(IllegalArgumentException::class.java)
      }

      @Test
      fun `alias with 16 characters is accepted`() {
          AccessPredicate.workItem("abcdefghijklmnop", user)
      }
  }
  ```
  `KeysetPageTest.kt`: `size outside 1 to 200 is rejected` (`@ValueSource(ints = [0, -1, 201])`, `KeysetPage(size)` wirft `IllegalArgumentException`) und `sizes 1 and 200 are accepted`.

- [ ] **2. Tests ausführen, Fehlschlag sehen.** Lokal: `./gradlew :app:compileTestKotlin`. Erwartet: `Unresolved reference 'PermissionAction'`, `'AccessPredicate'`, `'KeysetPage'`. Der Fehler gilt auch `PermissionActionIT`.

- [ ] **3. Kleinste Umsetzung.** `PermissionAction.kt`, `AccessPredicate.kt`, `AccessPredicateSql.kt` und in `WorkItemQueries.kt` die fünf Datentypen und das Interface nach dem Kopf.

- [ ] **4. Tests ausführen, grün; Gegenprobe mit Rücknahme.**
  - Lokal: `./gradlew :app:test --tests "org.protrack.project.PermissionActionTest" --tests "org.protrack.query.*Test"`. Erwartet: 17 Tests grün. Lokal: `./gradlew :app:test --tests "org.protrack.architecture.*Test"`. Erwartet: grün (`query` liest nur Views, SQL nur in `internal`, `query` hängt nur an `project` und `common`).
  - testbox: `./gradlew :app:integrationTest --tests "org.protrack.project.PermissionActionIT"`. Erwartet: 2 Tests grün.
  - Gegenprobe: vorübergehend `VIEW("views")` im Enum setzen. testbox: derselbe Befehl. Erwartet: `database accepts every key of the enum` rot mit SQLSTATE `23514` und `role_permission_action_check`. Zurücknehmen; derselbe Befehl ist wieder grün.

- [ ] **5. Commit.** `git add` für `PermissionAction.kt`, `app/src/main/kotlin/org/protrack/query`, `PermissionActionTest.kt`, `PermissionActionIT.kt`, `app/src/test/kotlin/org/protrack/query`; Nachricht: `feat(query): AccessPredicate als SQL-Bedingung für Sichtbarkeit und Berechtigung`.

*Zyklus B: `WorkItemQueries` mit Angriffstests (Prüfschwerpunkt 1, sicherheitskritisch)*

- [ ] **6. Fehlschlagende Tests schreiben.**
  `WorkItemQueriesAccessIT.kt`. Datenlage in `@BeforeEach`:
  - Projekt `PT` mit den Stufen `public` (Rang 0), `internal` (1), `secret` (2). 30 Arbeitspakete mit den Nummern 1 bis 30, je mit Zeile in `work_item_workflow` (Status `open`, Kategorie `open`; die Nummern 1 bis 6 auf Status `done`, Kategorie `done`) und in `work_item_agile` (Rang gleich der zweistelligen Nummer, `"01"` bis `"30"`). Stufe nach `number % 3`: Rest 1 → `public`, Rest 2 → `internal`, Rest 0 → `secret`. Also 10 Arbeitspakete je Stufe.
  - Projekt `QQ` mit Stufe `public` und 5 Arbeitspaketen.
  - Rollen in `PT`: `r0` (`clearance_rank` 0, `view`), `r1` (1, `view`), `r2` (2, `view`), `editOnly` (2, nur `edit`). Rolle in `QQ`: `q0` (0, `view`).
  - Benutzer und ihre Gruppen: `low` → `r0`; `mid` → `r1`; `high` → `r2`; `twoRoles` → über zwei Gruppen in `r0` und `r2`; `sameRoleTwice` → über zwei Gruppen beide in `r2`; `editOnly` → `editOnly`; `foreign` → `q0`; `nobody` → in keiner Gruppe; `unknown` → eine UUID ohne Zeile in `app_user`.
  ```kotlin
  class WorkItemQueriesAccessIT : PostgresTestBase() {
      @Autowired lateinit var queries: WorkItemQueries
      private val inPt get() = WorkItemFilter(projectId = pt)
      private fun numbers(user: UUID, filter: WorkItemFilter = inPt) =
          queries.list(user, filter, WorkItemSort.NUMBER_ASC, KeysetPage(200)).rows.map { it.number }

      @Test
      fun `count reveals only what the clearance allows`() {
          assertThat(queries.count(low, inPt)).isEqualTo(10)
          assertThat(queries.count(mid, inPt)).isEqualTo(20)
          assertThat(queries.count(high, inPt)).isEqualTo(30)
      }

      @Test
      fun `user without group, unknown user, user without view and user of another project see nothing`() {
          listOf(nobody, unknown, editOnly, foreign).forEach { user ->
              assertThat(queries.count(user, inPt)).isZero()
              assertThat(numbers(user)).isEmpty()
          }
      }

      @Test
      fun `list contains exactly the visible numbers`() {
          assertThat(numbers(low)).containsExactly(1, 4, 7, 10, 13, 16, 19, 22, 25, 28)
          assertThat(numbers(mid)).hasSize(20).noneMatch { it % 3 == 0L }
          assertThat(numbers(high)).isEqualTo((1L..30L).toList())
      }

      @Test
      fun `a user with two roles sees every row once and with the higher clearance`() {
          assertThat(numbers(twoRoles)).isEqualTo((1L..30L).toList())
          assertThat(queries.count(twoRoles, inPt)).isEqualTo(30)
          assertThat(numbers(sameRoleTwice)).isEqualTo((1L..30L).toList())
          assertThat(queries.count(sameRoleTwice, inPt)).isEqualTo(30)
      }

      @Test
      fun `pages of a restricted user are full and show no gap for hidden rows`() {
          val first = queries.list(low, inPt, WorkItemSort.NUMBER_ASC, KeysetPage(4))
          val second = queries.list(low, inPt, WorkItemSort.NUMBER_ASC, KeysetPage(4, first.next))
          val third = queries.list(low, inPt, WorkItemSort.NUMBER_ASC, KeysetPage(4, second.next))
          assertThat(first.rows.map { it.number }).containsExactly(1, 4, 7, 10)
          assertThat(second.rows.map { it.number }).containsExactly(13, 16, 19, 22)
          assertThat(third.rows.map { it.number }).containsExactly(25, 28)
          assertThat(first.next).isNotNull(); assertThat(second.next).isNotNull(); assertThat(third.next).isNull()
      }

      @Test
      fun `count equals the number of listed rows for every user and filter`() {
          val filters = listOf(inPt, WorkItemFilter(), WorkItemFilter(projectId = pt, statusCategory = "done"), WorkItemFilter(statusCategory = "open"))
          listOf(low, mid, high, twoRoles, editOnly, foreign, nobody).forEach { user ->
              filters.forEach { f -> assertThat(queries.count(user, f)).`as`("$user $f").isEqualTo(numbers(user, f).size.toLong()) }
          }
      }

      @Test
      fun `filter and access are combined before counting`() {
          // Nummern 1 bis 6 sind done; davon sieht low nur 1 und 4
          assertThat(queries.count(low, WorkItemFilter(projectId = pt, statusCategory = "done"))).isEqualTo(2)
          assertThat(numbers(low, WorkItemFilter(projectId = pt, statusCategory = "done"))).containsExactly(1, 4)
      }

      @Test
      fun `without project filter a user sees only projects where a role grants view`() {
          assertThat(queries.count(foreign, WorkItemFilter())).isEqualTo(5)
          assertThat(queries.count(low, WorkItemFilter())).isEqualTo(10)
      }

      @Test
      fun `a cursor pointing at a hidden row does not reveal it`() {
          val hidden = queries.list(high, inPt, WorkItemSort.NUMBER_ASC, KeysetPage(1)).next        // Cursor hinter Nummer 1
          val afterHidden = queries.list(high, inPt, WorkItemSort.NUMBER_ASC, KeysetPage(1, hidden)).next   // Cursor hinter Nummer 2 (internal)
          val page = queries.list(low, inPt, WorkItemSort.NUMBER_ASC, KeysetPage(3, afterHidden))
          assertThat(page.rows.map { it.number }).containsExactly(4, 7, 10)
      }

      @Test
      fun `rank order applies the same access rule`() {
          val page = queries.list(low, inPt, WorkItemSort.RANK_ASC, KeysetPage(200))
          assertThat(page.rows.map { it.rank }).containsExactly("01", "04", "07", "10", "13", "16", "19", "22", "25", "28")
      }

      @Test
      fun `revoking the membership takes effect on the next call`() {
          assertThat(queries.count(high, inPt)).isEqualTo(30)
          jdbc.sql("DELETE FROM group_member WHERE user_id = :u").param("u", high).update()
          assertThat(queries.count(high, inPt)).isZero()
      }
  }
  ```
  `WorkItemQueriesPagingIT.kt` (gleiche Datenlage, Benutzer `high`, Filter `inPt`, Sortierung `NUMBER_ASC`, wo nichts anderes steht):

  | Test | Handlung | Erwartung |
  |---|---|---|
  | `walking all pages of size 7 yields every row once in order` | Seiten mit `KeysetPage(7, cursor)` holen, bis `next` `null` ist | die Nummern sind genau 1 bis 30 in dieser Folge |
  | `a page that ends exactly at the last row has no next cursor` | `KeysetPage(30)` | `next` ist `null` |
  | `row carries id project number title status key and rank` | `KeysetPage(1)`, einzige Zeile | `projectId` ist `pt`, `number` 1, `statusKey` `done`, `rank` `01` |
  | `number order lists items without rank and rank order omits them` | `DELETE FROM work_item_agile WHERE rank = '30'` | `NUMBER_ASC` liefert 30 Zeilen, die letzte mit `rank == null`; `RANK_ASC` liefert 29 |
  | `an unreadable cursor is rejected` | `@ValueSource(strings = ["", "not-base64!", "Tnw5OTk", "eA"])`, `KeysetPage(5, cursor)` | `IllegalArgumentException` |
  | `a cursor of the other sort order is rejected` | `next` einer Seite mit `RANK_ASC` an `NUMBER_ASC` übergeben | `IllegalArgumentException` |

  `QueryAccessRuleTest.kt` (Unit-Test, liest Quelltext):
  ```kotlin
  class QueryAccessRuleTest {
      @Test
      fun `every file in query internal that reads work items uses AccessPredicate`() {
          val dir = Path.of(System.getProperty("protrack.rootDir"), "app/src/main/kotlin/org/protrack/query/internal")
          val readers = Files.list(dir).use { s -> s.toList() }.filter { "v_workitem_item_v1" in Files.readString(it) }
          assertThat(readers).isNotEmpty()
          readers.forEach { assertThat(Files.readString(it)).`as`(it.toString()).contains("AccessPredicate.workItem(") }
      }

      @Test
      fun `query code contains no filtering of rows in kotlin`() {
          val text = Files.readString(Path.of(System.getProperty("protrack.rootDir"), "app/src/main/kotlin/org/protrack/query/internal/JdbcWorkItemQueries.kt"))
          assertThat(text).doesNotContain(".filter {", ".filter(", ".filterNot", ".distinct")
      }
  }
  ```

- [ ] **7. Tests ausführen, Fehlschlag sehen.** testbox: `./gradlew :app:integrationTest --tests "org.protrack.query.*"`. Erwartet: Kontextstart scheitert mit `No qualifying bean of type 'org.protrack.query.WorkItemQueries'`. Lokal: `./gradlew :app:test --tests "org.protrack.query.QueryAccessRuleTest"`. Erwartet: rot mit `Expecting actual not to be empty` beziehungsweise `NoSuchFileException`.

- [ ] **8. Kleinste Umsetzung.** `KeysetCursor.kt` und `JdbcWorkItemQueries.kt` nach „Liefert". Die Bedingung aus `AccessPredicate.workItem("w", userId)` steht in der `WHERE`-Klausel derselben Anweisung wie `ORDER BY` und `LIMIT` beziehungsweise `count(*)`. Keine Unterabfrage, die zuerst begrenzt; keine Nachbearbeitung der Zeilen in Kotlin.

- [ ] **9. Tests ausführen, grün.** testbox: `./gradlew :app:integrationTest --tests "org.protrack.query.*"`. Erwartet: `WorkItemQueriesAccessIT` 11 und `WorkItemQueriesPagingIT` 9 Tests grün (darin die vier Cursor-Fälle). Lokal: `./gradlew :app:test --tests "org.protrack.query.QueryAccessRuleTest" --tests "org.protrack.architecture.*Test"`. Erwartet: grün.

- [ ] **10. Gegenprobe „Rechte vor der Paginierung", mit Rücknahme.** Vor dem Commit: vorübergehend in `JdbcWorkItemQueries` die Bedingung aus der `WHERE`-Klausel von `list` entfernen. testbox: `./gradlew :app:integrationTest --tests "org.protrack.query.WorkItemQueriesAccessIT"`. Erwartet: mindestens `list contains exactly the visible numbers`, `pages of a restricted user are full and show no gap for hidden rows` und `count equals the number of listed rows for every user and filter` rot. Bedingung wieder einsetzen und Schritt 9 wiederholen. Erwartet: grün.

- [ ] **11. Ganze Suite.** testbox: `./ci.sh`. Erwartet: Exit-Code 0.

- [ ] **12. Menschliche Prüfung und Commit.** Der Prüfer liest `AccessPredicateSql.kt`, `JdbcWorkItemQueries.kt` und `WorkItemQueriesAccessIT.kt` und bestätigt, dass keine Leseabfrage ohne die Bedingung auskommt. Sein Name steht als Trailer im Commit und in einer Zeile für „Rechteprüfung in SQL" in `docs/nachweise/sicherheitspruefungen.md`.
  `git add` für `docs/nachweise/sicherheitspruefungen.md`, die Ist-Aufwand-Datei, `app/src/main/kotlin/org/protrack/query/internal` und `app/src/test/kotlin/org/protrack/query`; Nachricht: `feat(query): WorkItemQueries mit Rechteprüfung in SQL vor Sortierung, Paginierung und Zählung`, Trailer `Reviewed-by: <Name des Prüfers>`.
## Gruppe B: Lastprofil, Budgets, Vergleichsmessung (Aufgaben 11 bis 17)

Gemeinsame Festlegungen dieser Gruppe:

- **Signaturen.** Was im Kopf unter „Schnittstellen zwischen den Aufgaben" steht, wiederholt diese Gruppe nicht. „Liefert" nennt nur, was dort fehlt.
- **Testtabellen.** Jede Zeile ist eine Testmethode mit dem genannten Namen; die Zusicherung wird mit genau diesen Werten umgesetzt. `→` trennt Eingabe und Erwartung.
- **Messprogramm.** `org.protrack.perf.PerfMain` startet den Spring-Kontext von `ProTrackApplication` im selben Prozess, ohne HTTP, und setzt Datenbank und Eigenschaften nach dem Kopf, Abschnitt „Konfiguration und Start des Kontexts".
- **`<db-env>`** steht in Befehlen für `PROTRACK_DB_URL=jdbc:postgresql://127.0.0.1:55432/protrack PROTRACK_DB_USER=protrack PROTRACK_DB_PASSWORD=protrack`.
- **„Ohne Engine"** heißt in der Basismessung: Die Engine startet mit dem Kontext, aber kein Ticket hat eine Instanz, und kein Aufruf geht an `WorkflowRuntime`. Die Zeilen in `work_item_workflow` schreibt der Generator direkt. Beleg: `engine.tables.rows` unter 1 000.
- **Engine-Tabellen** sind alle Tabellen im Schema `public`, deren Name mit `act_` oder `flw_` beginnt.
- **Wertung.** Gewertet werden die warmen Läufe; der Wert einer Operation ist das Maximum über die drei warmen Läufe. Kalte Läufe stehen nur im Bericht. `errors > 0` in einer Operation ist für sie eine Verletzung. Die Regel steht in ADR 0002.
- **`PerfPostgres`** (Aufgabe 12) ersetzt in `perf` die für `perf` unsichtbare `PostgresTestBase`: dasselbe Image aus `protrack.postgres.image`, Flyway-Skripte von `app`.
- **Ist-Aufwand.** Der letzte Commit jeder Aufgabe trägt die Zeile `| <Nr.> | <Paket> | <Personentage> | <Datum> |` in `docs/nachweise/stufe-0-ist-aufwand.md` ein. Paket: S0-4 (Aufgaben 11 bis 14), S0-5 (15), S0-6b (16 und 17).

### Aufgabe 11: Modul `perf` und Messdatei-Format (S0-4)

**Dateien:**

- Anlegen: `perf/build.gradle.kts`
- Ändern: `settings.gradle.kts` (Zeile `include("perf")`, falls Aufgabe 1 sie nicht schon enthält)
- Anlegen: `perf/results/.gitkeep`
- Anlegen: `perf/src/main/kotlin/org/protrack/perf/result/MeasurementResult.kt`, `LatencyRecorder.kt`, `ResultJson.kt`, `ResultWriter.kt`, `FileHash.kt` (alle im selben Ordner)
- Test: `perf/src/test/kotlin/org/protrack/perf/result/LatencyRecorderTest.kt`, `FileHashTest.kt`, `ResultWriterTest.kt`, `ResultFilesTest.kt`
- Ändern: `docs/nachweise/stufe-0-ist-aufwand.md`

**Schnittstellen:**

- Verbraucht: Versionskatalog (Aufgabe 1); Tasks `test` und `integrationTest` (Aufgabe 2); Gradle-Modul `app`.
- Liefert: `MeasurementResult`, `OperationStats`, `Gauge`, `LatencyRecorder`, `ResultWriter`, `FileHash` mit Signatur und Feldtabelle im Kopf, Abschnitt „Messdateien". Ein JSON-Schema gibt es nicht; maßgeblich ist `MeasurementResult.violations()`. Nicht im Kopf stehen:

```kotlin
package org.protrack.perf.result

data class Dataset(val name: String, val seed: Long, val openWorkItems: Int, val networkTasks: Int? = null)   // Typ des Feldes `dataset`

// LatencyRecorder: threadsicher; stats() wirft IllegalStateException bei null Stichproben. Zusätzliche Methode:
fun recordError()                               // zählt `errors`, ohne Stichprobe

object ResultJson {
    /** Jackson 3 (`tools.jackson`), Kotlin-Modul, FAIL_ON_UNKNOWN_PROPERTIES eingeschaltet, Instant als ISO-8601-Text. */
    val mapper: tools.jackson.databind.json.JsonMapper
    fun read(path: java.nio.file.Path): MeasurementResult     // ruft violations() und wirft IllegalArgumentException
}

// ResultWriter, zusätzliche Methode:
fun currentGitCommit(repoRoot: java.nio.file.Path): String    // `git rev-parse HEAD`
```

Die Konstruktorparameter von `MeasurementResult` folgen der Feldtabelle in ihrer Reihenfolge: `schemaVersion: Int = 1`, `startedAt: java.time.Instant`, `dataset: Dataset`, `environment: Map<String, String>`. `ResultWriter.write` schreibt nach `root/<jjjj-mm-tt von startedAt in UTC>/<suite>-<profil>-<zustand>-<lauf>.json`. Für die Suite `rechenkern` übergibt der Aufrufer `root = perf/results/netzlimit-<N>`.

`perf/build.gradle.kts` nutzt nur den Katalog: Plugin `kotlin-jvm`; `implementation(platform(libs.spring.boot.bom))`, `implementation(platform(libs.spring.modulith.bom))`, `implementation(platform(libs.flowable.bom))`, `implementation(project(":app"))`, `implementation(libs.spring.boot.starter.jdbc)`, `implementation(libs.postgresql)`, `implementation(libs.jackson.kotlin)`; im Test `libs.spring.boot.starter.test`, `libs.junit.platform.launcher`, `libs.spring.boot.starter.flyway`, `libs.flyway.postgresql`, `libs.testcontainers.postgresql`, `libs.testcontainers.junit.jupiter`. `project(":app")` liefert das einfache Jar; der `jar`-Task von `app` bleibt eingeschaltet. Die Test-Tasks erhalten die Systemeigenschaften `protrack.perf.root` (Verzeichnis `perf/`) und `protrack.repo.root` (Wurzelverzeichnis).

- [ ] **Schritt 1: Modul anlegen und fehlschlagenden Perzentiltest schreiben.** `perf/build.gradle.kts`, `include("perf")` und `LatencyRecorderTest.kt`. Zeiten werden als Nanosekunden übergeben (`ms(v) = v * 1_000_000`).

| Test | Zusicherung |
|---|---|
| `nearest rank over 1 to 100 ms` | 1 bis 100 ms in gemischter Reihenfolge (`shuffled(java.util.Random(1))`) an `LatencyRecorder("workitem.get")`: `name = "workitem.get"`, `unit = "ms"`, `samples = 100`, `errors = 0`; `min, p50, p95, p99, max` sind genau `1.0, 50.0, 95.0, 99.0, 100.0` |
| `three samples round up to the next rank` | 10, 20, 30 ms: `p50, p95, p99` sind `20.0, 30.0, 30.0` |
| `single sample fills every percentile and keeps sub-millisecond precision` | `record(1_500_000)`: alle fünf Werte sind `1.5` |
| `errors are counted without a sample` | ein `record`, zwei `recordError`: `samples = 1`, `errors = 2` |
| `no samples is an error` | `stats()` ohne Stichprobe wirft `IllegalStateException` |
| `concurrent recording loses nothing` | 8 Threads mit je 10 000 Aufrufen: `samples = 80_000` |

- [ ] **Schritt 2: Test ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.result.LatencyRecorderTest"`. Erwartet: Kompilierfehler `Unresolved reference 'LatencyRecorder'`.
- [ ] **Schritt 3: Kleinste Umsetzung.** `MeasurementResult.kt` (zunächst nur `OperationStats`) und `LatencyRecorder.kt`. Perzentil q über n sortierte Stichproben: Element mit Index `ceil(q × n) − 1`. Werte in Millisekunden als `nanos / 1_000_000.0`.
- [ ] **Schritt 4: Test ausführen.** Derselbe Befehl, erwartet grün.
- [ ] **Schritt 5: Commit.** `git add settings.gradle.kts perf/build.gradle.kts perf/src/main/kotlin/org/protrack/perf/result/MeasurementResult.kt perf/src/main/kotlin/org/protrack/perf/result/LatencyRecorder.kt perf/src/test/kotlin/org/protrack/perf/result/LatencyRecorderTest.kt` und `git commit -m "feat(perf): lege Modul perf mit Perzentilrechnung an"`.

- [ ] **Schritt 6: Fehlschlagende Tests für Hash, Schreiben, Lesen und Überschreibschutz.** `FileHashTest.kt` mit zwei Dateien in einem `@TempDir`: `a` mit dem Inhalt `abc`, `b` mit dem Inhalt `def`.

| Test | Zusicherung |
|---|---|
| `hash of one file is the SHA-256 of its bytes` | `FileHash.sha256(a)` ist `ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad` |
| `several files are hashed as one stream in the given order` | `sha256(a, b)` ist `bef57ec7f53a6d40beb640a780a639c83bc29ac8a9816f1fc6c5c6dcd93c4721`; `sha256(b, a)` ist `2e52528c8e9ff9c4e3a08e48974d3b3eb424212ff15e11e88567f72098fd2b13` |
| `missing file and empty argument list are errors` | fehlende Datei: `java.nio.file.NoSuchFileException`; `sha256()` ohne Argument: `IllegalArgumentException` |

`ResultWriterTest.kt` mit `@TempDir lateinit var root: Path` und dieser Vorlage:

```kotlin
private fun sample(run: Int = 1) = MeasurementResult(
    suite = "baseline", task = "S0-4", gitCommit = "0123456789abcdef0123456789abcdef01234567",
    startedAt = Instant.parse("2026-12-18T23:30:00Z"), durationSec = 300.0,
    hardwareProfile = "S", state = "cold", run = run,
    dataset = Dataset("arch-1m", 1, 1_000_000),
    environment = mapOf("host" to "testbox", "cpuLimit" to "pg=1;jvm=1", "memoryLimit" to "pg=2g;jvm=1536m"),
    operations = listOf(OperationStats("workitem.get", "ms", 100, 0, 1.0, 50.0, 95.0, 99.0, 100.0)),
    gauges = listOf(Gauge("db.total.bytes", "bytes", 1.0)),
)
private val h = "a".repeat(64)
private fun of(suite: String, task: String, env: Map<String, String> = emptyMap()) = sample().copy(suite = suite, task = task, environment = sample().environment + env)
```

| Test | Zusicherung |
|---|---|
| `file name and folder follow the convention, date in UTC` | `root.relativize(ResultWriter.write(sample(), root))` ist `2026-12-18/baseline-S-cold-1.json` |
| `written file reads back equal` | `ResultJson.read(path)` gleicht `sample()`; der Dateitext enthält `"startedAt" : "2026-12-18T23:30:00Z"` und nicht `networkTasks` |
| `existing file is never overwritten` | zweiter Aufruf von `write(sample(), root)` wirft `java.nio.file.FileAlreadyExistsException` |
| `invalid result is not written` | `sample().copy(suite = "smoke")`: `IllegalArgumentException`, Meldung enthält `suite`; `root` bleibt leer |
| `unknown field is rejected on read` | Kopie der Datei mit zusätzlichem Feld `"note" : "edited"` auf oberster Ebene: `ResultJson.read` wirft, Meldung enthält `note` |
| `violations name each broken rule` | `sample().copy(gitCommit = "abc", run = 0, state = "hot", hardwareProfile = "L", environment = mapOf("host" to "x"), operations = listOf(sample().operations[0].copy(samples = 0)), gauges = listOf(Gauge("db.total.bytes", "MB", 1.0)), dataset = Dataset("big", 1, -1))`: die Meldungen enthalten `gitCommit`, `run`, `state`, `hardwareProfile`, `environment.cpuLimit`, `environment.memoryLimit`, `operations[0].samples`, `gauges[0].unit`, `dataset.name`, `dataset.openWorkItems`; `sample().violations()` ist leer |
| `hash keys are required per suite` | `of("runtime-a", "S0-6b")`: Meldungen enthalten `environment.budgetsSha256` und `environment.ruleSha256`; mit `mapOf("budgetsSha256" to h, "ruleSha256" to h)` leer. `of("rechenkern", "S0-8")`: `environment.budgetsSha256`; mit `budgetsSha256` leer, `ruleSha256` wird nicht verlangt. `of("gantt", "S0-9")`: `environment.thresholdsSha256`; mit dem Schlüssel leer. `sample()` (Suite `baseline`) verlangt keinen Hash |
| `a hash is 64 lowercase hex characters` | `of("rechenkern", "S0-8", mapOf("budgetsSha256" to "A".repeat(64)))` und derselbe Aufruf mit `"a".repeat(63)`: je eine Meldung mit `environment.budgetsSha256` |

- [ ] **Schritt 7: Tests ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.result.FileHashTest" --tests "org.protrack.perf.result.ResultWriterTest"`. Erwartet: Kompilierfehler `Unresolved reference 'FileHash'`.
- [ ] **Schritt 8: Kleinste Umsetzung.** `FileHash.kt`, `MeasurementResult.kt` vollständig, `ResultJson.kt`, `ResultWriter.kt`. `violations()` prüft die Feldtabelle des Kopfes: Wertemengen, `gitCommit` nach `^[0-9a-f]{40}$`, `run >= 1`, `durationSec >= 0`, `samples >= 1`, `errors >= 0`, `unit` der Operation gleich `ms`, Einheit der Messgröße, Pflichtschlüssel `host`, `cpuLimit`, `memoryLimit` und je Suite die Hash-Schlüssel der Tabelle „Hash der geltenden Schwellen" nach `^[0-9a-f]{64}$`. Je Verstoß entsteht ein englischer Satz mit Feldname und Wert. `ResultWriter.write` ruft `violations()` vor dem Schreiben und öffnet die Datei mit `StandardOpenOption.CREATE_NEW`. Die Ausgabe ist eingerückt; `null`-Felder werden ausgelassen. Nur Pakete `tools.jackson.*`.
- [ ] **Schritt 9: Tests ausführen.** Derselbe Befehl, erwartet grün.
- [ ] **Schritt 10: Commit.** `git add perf/src/main/kotlin/org/protrack/perf/result/ perf/src/test/kotlin/org/protrack/perf/result/FileHashTest.kt perf/src/test/kotlin/org/protrack/perf/result/ResultWriterTest.kt` und `git commit -m "feat(perf): schreibe Messdateien ohne Überschreiben und lies sie streng"`.

- [ ] **Schritt 11: Fehlschlagenden Test für abgelegte Dateien schreiben.** `ResultFilesTest.kt`:

```kotlin
class ResultFilesTest {
    private val results = Path.of(System.getProperty("protrack.perf.root"), "results")

    @Test
    fun `every stored result reads strictly and sits under its own name`() {
        Files.walk(results).filter { it.toString().endsWith(".json") }.forEach { file ->
            val r = ResultJson.read(file)
            val series = if (r.suite == "rechenkern") "netzlimit-${r.dataset.networkTasks}/" else ""      // einzige Messreihe mit Unterordner
            val expected = "$series${r.startedAt.atZone(ZoneOffset.UTC).toLocalDate()}/${r.suite}-${r.hardwareProfile}-${r.state}-${r.run}.json"
            assertThat(results.relativize(file).toString()).describedAs(file.toString()).isEqualTo(expected)
        }
    }

    @Test
    fun `results folder holds only json files, logs folders and gitkeep`() {
        Files.walk(results).filter(Files::isRegularFile).forEach {
            val rel = results.relativize(it).toString()
            assertThat(rel.endsWith(".json") || rel == ".gitkeep" || rel.matches(Regex("""\d{4}-\d{2}-\d{2}/logs/.+\.txt""")))
                .describedAs(rel).isTrue()
        }
    }
}
```

- [ ] **Schritt 12: Test ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.result.ResultFilesTest"`. Erwartet: `NoSuchFileException` für `results`.
- [ ] **Schritt 13: Kleinste Umsetzung.** `perf/results/.gitkeep` anlegen.
- [ ] **Schritt 14: Test ausführen.** `./gradlew :perf:test`, erwartet grün.
- [ ] **Schritt 15: Commit.** Zeile zum Ist-Aufwand eintragen. `git add perf/results/.gitkeep perf/src/test/kotlin/org/protrack/perf/result/ResultFilesTest.kt docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "test(perf): prüfe jede abgelegte Messdatei auf Form und Namen"`.

### Aufgabe 12: Datengenerator (S0-4)

**Dateien:**

- Anlegen: `perf/src/main/kotlin/org/protrack/perf/data/DatasetProfile.kt`, `DeterministicIds.kt`, `PerfWorkflowCatalog.kt`, `DatasetLayout.kt`, `OpenWorkflowWriter.kt`, `CopyDataGenerator.kt` (alle im selben Ordner)
- Anlegen: `perf/src/test/kotlin/org/protrack/perf/testsupport/PerfPostgres.kt`
- Test: `perf/src/test/kotlin/org/protrack/perf/data/DatasetLayoutTest.kt`
- Test: `perf/src/test/kotlin/org/protrack/perf/data/CopyDataGeneratorTest.kt` (`@Tag("integration")`)
- Ändern: `docs/nachweise/stufe-0-ist-aufwand.md`

**Schnittstellen:**

- Verbraucht: Tabellen und Views aus den Aufgaben 7 bis 9; `AccessPredicate.workItem` und `PermissionAction` (Aufgabe 10); Flyway-Skripte `classpath:db/migration` aus `app`.
- Liefert: `DatasetProfile` und `DataGenerator` mit Signatur im Kopf, Abschnitt „Datensätze". Nicht im Kopf stehen:

```kotlin
package org.protrack.perf.data

/** UUID in der Form von Version 7 mit festem Zeitanteil 2026-01-01T00:00:00Z plus Zähler; Zufallsanteil aus dem Seed. */
class DeterministicIds(seed: Long) { fun next(): UUID }

object PerfWorkflowCatalog {
    const val SIMPLE_KEY = "perf_simple"
    val STATUSES: List<Triple<String, String, Boolean>>   // key, category, isEnd
    //   ("open","open",false), ("in_progress","in_progress",false), ("in_review","in_progress",false), ("done","done",true)
    val EXTRA_STATUS_V2 = Triple("blocked", "in_progress", false)
    fun migrationKey(group: Int): String                   // "perf_mig_01" … "perf_mig_40"
}

/** Reine Rechnung der Mengen und Verteilungen, ohne Datenbank. */
class DatasetLayout(val profile: DatasetProfile) {
    val totalWorkItems: Int                       // openWorkItems + closedWorkItems
    val migrationGroups: Int                      // min(40, (openWorkItems − hotProjectWorkItems) / 2000)
    val migrationGroupSize: Int                   // 500
    fun openItemsOfProject(projectIndex: Int): Int    // Projekt 0 ist das heiße Projekt
    fun closedItemsOfProject(projectIndex: Int): Int  // heißes Projekt: 0
    fun projectsOfUser(userIndex: Int): List<Pair<Int, String>>   // Projektindex, Rollenschlüssel viewer|member|lead
}

data class OpenWorkflowItem(val workItemId: UUID, val definitionKey: String, val statusKey: String)

fun interface OpenWorkflowWriter {
    fun write(items: Sequence<OpenWorkflowItem>, dataSource: javax.sql.DataSource)
}

/** Schreibt work_item_workflow per COPY mit dem gezogenen Status und process_instance_id = NULL. */
object CopyOpenWorkflowWriter : OpenWorkflowWriter

class CopyDataGenerator(private val openWorkflow: OpenWorkflowWriter = CopyOpenWorkflowWriter) : DataGenerator
```

```kotlin
package org.protrack.perf.testsupport

object PerfPostgres {
    /** Ein Container je Testlauf (Image aus protrack.postgres.image). CREATE DATABASE <name>, dann Flyway `classpath:db/migration`. */
    fun freshDatabase(name: String): javax.sql.DataSource
}
```

Festlegungen des Generators (Entscheidungen dieses Plans). Alle Zufallszüge kommen in fester Reihenfolge aus einem `java.util.SplittableRandom(profile.seed)`.

- **Benutzer:** `login = "user%05d"`, `display_name = "User %05d"`.
- **Projekte:** `key = "P%03d"`, `time_zone = "Europe/Berlin"`. Projekt 0 ist das heiße Projekt.
- **Sichtbarkeitsstufen je Projekt:** `public` Rang 0, `internal` Rang 1, `confidential` Rang 2.
- **Rollen je Projekt**, jede an genau eine Gruppe `p%03d-<rolle>` gebunden: `viewer` (`clearance_rank` 0, Aktion `view`), `member` (1; `view`, `create`, `edit`, `transition`, `plan`), `lead` (2; alle 13 Aktionen).
- **Mitgliedschaft:** Benutzer i gehört zu den Projekten `1 + (i mod (P−1))`, `1 + ((7i + 1) mod (P−1))`, `1 + ((13i + 2) mod (P−1))` (doppelte entfallen), mit Rolle `lead` für `i mod 10 = 0`, `viewer` für `i mod 10 >= 7`, sonst `member`. Die Benutzer 0 bis `hotProjectEditors − 1` sind zusätzlich `member` im heißen Projekt, Benutzer `hotProjectEditors` ist dort `viewer`, Benutzer `hotProjectEditors + 1` ist dort `lead`. Der letzte Benutzer gehört zu keiner Gruppe.
- **Typen:** `epic` (`container`), `story` (`schedulable`, `estimable`, `sprintable`), `task` (`schedulable`, `estimable`, `subitem`), `milestone` (`schedulable`, `milestone`).
- **Arbeitspakete:** Das heiße Projekt erhält `hotProjectWorkItems` offene. Die übrigen offenen und alle geschlossenen verteilen sich gleichmäßig auf die Projekte 1 bis P−1 (Rest an die ersten Projekte). Je Projekt fortlaufende `number` ab 1; `work_item_number_seq.next_number` ist Anzahl + 1. 5 Prozent sind `epic` ohne Elternteil, 3 Prozent `milestone`, der Rest je zur Hälfte `story` und `task`. 60 Prozent der Nicht-Epics haben ein Epic desselben Projekts mit kleinerer Nummer als Elternteil. `path` ist `<nummer>` oder `<epicnummer>.<nummer>`. Eltern werden vor Kindern geschrieben.
- **Sichtbarkeit:** gezogen 70 Prozent Rang 0, 25 Prozent Rang 1, 5 Prozent Rang 2; ein Kind erhält `min(gezogen, Rang des Elternteils)`.
- **Titel:** `"Item <projektkey>-<nummer>"`; `custom = {"k": <nummer mod 10>}`; `owner_id` und `reporter_id` je ein Mitglied des Projekts; `priority` 1 bis 5.
- **Workflow:** Definition `perf_simple` mit Version 1 (`needs_engine = false`, `bpmn_xml = ''`) und den vier Status. Offene Arbeitspakete: 50 Prozent `open`, 35 Prozent `in_progress`, 15 Prozent `in_review`; geschlossene: `done`. Dazu `migrationGroups` Definitionen `perf_mig_NN` mit Version 1 (vier Status) und Version 2 (zusätzlich `blocked`); je Gruppe genau 500 offene Arbeitspakete aus den Projekten 1 bis P−1, an Version 1 gebunden. Offene Zeilen gehen an den `OpenWorkflowWriter`, geschlossene schreibt der Generator immer direkt.
- **Plan:** Jedes Arbeitspaket hat eine Zeile in `work_item_schedule`. Die ersten `hotProjectNetworkTasks` offenen Nicht-Epics des heißen Projekts tragen `duration_min` zwischen 60 und 2 400, `start_at` und `end_at`. `hotProjectDependencies` Abhängigkeiten vom Typ `FS` mit `lag_min = 0` verbinden sie; der Vorgänger hat immer die kleinere Nummer, jedes Paar kommt einmal vor.
- **Rang:** Jedes Arbeitspaket hat eine Zeile in `work_item_agile`; `rank` ist die laufende Nummer im Projekt zur Basis 36, mit Nullen auf acht Stellen aufgefüllt.
- **Technik:** `COPY <tabelle> (<spalten>) FROM STDIN WITH (FORMAT csv)` über `org.postgresql.copy.CopyManager` (`connection.unwrap(org.postgresql.PGConnection::class.java).copyAPI`), je Tabelle ein Strom, Reihenfolge nach Fremdschlüsseln. Die Zeilen entstehen als Sequenz und werden nie als Liste im Speicher gehalten; der Lauf mit `arch-1m` muss mit `-Xmx1536m` auskommen. Der Generator verlangt eine leere Tabelle `work_item` und bricht sonst mit `IllegalStateException("database is not empty")` ab.
- **Reihenfolge und Commit:** Vor dem Aufruf von `openWorkflow.write` sind Benutzer, Projekte, Rollen, Typen, Definitionen, Versionen, Status, alle Zeilen von `work_item` und die Workflow-Zeilen der geschlossenen Arbeitspakete geschrieben und committet. Der Writer arbeitet auf eigenen Verbindungen der `DataSource`. `work_item_schedule`, `work_item_agile`, `dependency` und `ANALYZE` dürfen danach folgen.

- [ ] **Schritt 1: Fehlschlagenden Test für die Mengenrechnung schreiben.** `DatasetLayoutTest.kt`:

| Test | Zusicherung |
|---|---|
| `profiles carry the numbers of the plan` | `DatasetProfile.CI_SMALL` und `ARCH_1M` gleichen den beiden Konstruktoraufrufen im Kopf, im Test als Literale ausgeschrieben |
| `ci-small distributes open and closed items` | `totalWorkItems = 11_000`; `openItemsOfProject(0) = 2_000`; Projekte 1 bis 4 je `2_000` offene und `250` geschlossene; `closedItemsOfProject(0) = 0`; `migrationGroups = 4`; `migrationGroupSize = 500` |
| `arch-1m keeps one million open items and forty migration groups` | Summe der offenen über die Projekte 0 bis 499 ist `1_000_000`, der geschlossenen `100_000`; `openItemsOfProject(1) = 1_964` (980 000 / 499, Rest 463 an die ersten Projekte); `openItemsOfProject(499) = 1_963`; `migrationGroups = 40` |
| `hot project has editors, one viewer, one lead, and the last user has no group` | mit `CI_SMALL`: Benutzer 0 bis 9 sind in Projekt 0 `member`; `projectsOfUser(10)` enthält `0 to "viewer"`; `projectsOfUser(11)` enthält `0 to "lead"`; `projectsOfUser(49)` ist leer |
| `ids repeat for the same seed and differ for another` | 1 000 IDs aus `DeterministicIds(1)` gleichen denen einer zweiten Instanz mit Seed 1, sind ohne Duplikat und aufsteigend sortiert, unterscheiden sich von Seed 2; `version()` der ersten ist `7` |

- [ ] **Schritt 2: Test ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.data.DatasetLayoutTest"`. Erwartet: Kompilierfehler `Unresolved reference 'DatasetProfile'`.
- [ ] **Schritt 3: Kleinste Umsetzung.** `DatasetProfile.kt` (mit `DataGenerator`), `DeterministicIds.kt`, `PerfWorkflowCatalog.kt`, `DatasetLayout.kt`.
- [ ] **Schritt 4: Test ausführen.** Derselbe Befehl, erwartet grün.
- [ ] **Schritt 5: Commit.** `git add perf/src/main/kotlin/org/protrack/perf/data/DatasetProfile.kt perf/src/main/kotlin/org/protrack/perf/data/DeterministicIds.kt perf/src/main/kotlin/org/protrack/perf/data/PerfWorkflowCatalog.kt perf/src/main/kotlin/org/protrack/perf/data/DatasetLayout.kt perf/src/test/kotlin/org/protrack/perf/data/DatasetLayoutTest.kt` und `git commit -m "feat(perf): lege Datensatzprofile und Mengenrechnung fest"`.

- [ ] **Schritt 6: Testhilfe und fehlschlagenden Integrationstest schreiben.** `PerfPostgres.kt` und `CopyDataGeneratorTest.kt`. Der Test erzeugt einmal (`@BeforeAll`) `ci-small` mit `CopyDataGenerator()` in `PerfPostgres.freshDatabase("gen_a")`; `jdbc` ist ein `JdbcClient` darauf.

| Test | Zusicherung |
|---|---|
| `row counts match the profile` | `count(*)`: `app_user` 50, `project` 5, `security_level` 15, `project_role` 15, `work_item` 11 000, `work_item_workflow` 11 000, `work_item_schedule` 11 000, `work_item_agile` 11 000, `dependency` 750; `v_workflow_item_v1` mit `status_category <> 'done'` 10 000 |
| `hot project holds 2000 open items and a network of 500 tasks` | Projekt `P000`: 2 000 Zeilen in `work_item`; 500 Planzeilen mit `start_at IS NOT NULL`; keine Zeile in `dependency` mit anderem `project_id` |
| `dependencies point from the smaller to the larger number, so the network has no cycle` | keine Abhängigkeit, bei der die `number` des Vorgängers größer oder gleich der des Nachfolgers ist |
| `number counter continues after the highest number` | kein Projekt, dessen `next_number` von `max(number) + 1` abweicht |
| `no child is more restrictive than its parent` | kein Kind, dessen Rang der Sichtbarkeitsstufe über dem des Elternteils liegt; mehr als 5 000 Zeilen mit `parent_id` |
| `migration groups hold exactly 500 open items on version 1` | Zeilen je Definition `perf_mig_%` an Version 1: genau `500, 500, 500, 500` |
| `same seed produces the same rows` | zweiter Lauf in `freshDatabase("gen_b")`: `md5(string_agg(w::text, ',' ORDER BY w.id))` über `work_item w` ist in beiden Datenbanken gleich |
| `generator refuses a filled database` | zweiter Aufruf auf `gen_a`: `IllegalStateException` mit der Meldung `database is not empty` |

Zwei Fälle stehen wörtlich:

```kotlin
    @Test
    fun `access predicate hides rows by clearance`() {
        val hot = jdbc.sql("SELECT id FROM project WHERE key = 'P000'").query(UUID::class.java).single()
        fun visible(login: String): Long {
            val user = jdbc.sql("SELECT id FROM app_user WHERE login = ?").param(login).query(UUID::class.java).single()
            val f = AccessPredicate.workItem("w", user)
            return jdbc.sql("SELECT count(*) FROM v_workitem_item_v1 w WHERE w.project_id = :p AND ${f.sql}")
                .params(f.params).param("p", hot).query(Long::class.java).single()
        }
        val viewer = visible("user00010"); val member = visible("user00000"); val lead = visible("user00011")
        assertThat(lead).isEqualTo(2_000)
        assertThat(viewer).isBetween(1_450L, 1_800L)          // rund 82 Prozent: Kinder erben höchstens den Rang des Elternteils
        assertThat(member).isGreaterThan(viewer).isLessThan(lead)
        assertThat(visible("user00049")).isEqualTo(0)
    }

    @Test
    fun `the open workflow writer sees committed definitions, statuses and work items`() {
        val db = PerfPostgres.freshDatabase("gen_c")
        val seen = mutableMapOf<String, Long>()
        val writer = OpenWorkflowWriter { items, dataSource ->
            dataSource.connection.use { c ->                    // neue Verbindung: sieht nur, was der Generator committet hat
                for (t in listOf("workflow_definition", "workflow_definition_version", "workflow_status", "work_item", "work_item_workflow"))
                    c.createStatement().use { s -> s.executeQuery("SELECT count(*) FROM $t").use { it.next(); seen[t] = it.getLong(1) } }
            }
            seen["items"] = items.count().toLong()
        }
        CopyDataGenerator(writer).generate(DatasetProfile.CI_SMALL, db)
        assertThat(seen).containsExactlyInAnyOrderEntriesOf(mapOf(
            "workflow_definition" to 5L,                        // perf_simple und vier Migrationsgruppen
            "workflow_definition_version" to 9L, "workflow_status" to 24L,
            "work_item" to 11_000L, "work_item_workflow" to 1_000L,   // nur die geschlossenen
            "items" to 10_000L))
    }
```

- [ ] **Schritt 7: Test ausführen.** `./gradlew :perf:integrationTest --tests "org.protrack.perf.data.CopyDataGeneratorTest"` (über `tb-run`). Erwartet: Kompilierfehler `Unresolved reference 'CopyDataGenerator'`.
- [ ] **Schritt 8: Kleinste Umsetzung.** `OpenWorkflowWriter.kt` und `CopyDataGenerator.kt` nach den Festlegungen.
- [ ] **Schritt 9: Test ausführen.** Derselbe Befehl, erwartet grün.
- [ ] **Schritt 10: Commit.** Zeile zum Ist-Aufwand eintragen. `git add perf/src/main/kotlin/org/protrack/perf/data/OpenWorkflowWriter.kt perf/src/main/kotlin/org/protrack/perf/data/CopyDataGenerator.kt perf/src/test/kotlin/org/protrack/perf/testsupport/PerfPostgres.kt perf/src/test/kotlin/org/protrack/perf/data/CopyDataGeneratorTest.kt docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "feat(perf): fülle Datensätze deterministisch per COPY"`.

### Aufgabe 13: Lasttreiber und Kernoperationen ohne Engine (S0-4)

**Dateien:**

- Anlegen: `perf/src/main/kotlin/org/protrack/perf/load/LoadProfile.kt`, `OperationPicker.kt`, `LoadDriver.kt`, `Workload.kt`, `KernelOperations.kt`, `LockWaitSampler.kt`, `DbGauges.kt` (alle im selben Ordner)
- Anlegen: `perf/src/main/kotlin/org/protrack/perf/BaselineRun.kt`
- Anlegen: `perf/scripts/perf-smoke.sh`
- Test: `perf/src/test/kotlin/org/protrack/perf/load/OperationPickerTest.kt`, `LoadDriverTest.kt`
- Test: `perf/src/test/kotlin/org/protrack/perf/load/KernelOperationsTest.kt`, `LockWaitSamplerTest.kt` (beide `@Tag("integration")`)
- Test: `perf/src/test/kotlin/org/protrack/perf/PerfSmokeTest.kt` (`@Tag("integration")`)
- Ändern: `docs/nachweise/stufe-0-ist-aufwand.md`

**Schnittstellen:**

- Verbraucht: `WorkItemQueries`, `WorkItemFilter`, `WorkItemSort`, `KeysetPage`, `AccessPredicate.workItem` (Aufgabe 10); Views aus Aufgabe 9; `LatencyRecorder`, `OperationStats`, `Gauge`, `ResultWriter` (Aufgabe 11); `CopyDataGenerator` (Aufgabe 12).
- Liefert (nicht im Kopf):

```kotlin
package org.protrack.perf.load

data class LoadProfile(
    val name: String, val virtualUsers: Int, val hotProjectShare: Double,
    val pacingMs: Long, val warmupSec: Int, val measureSec: Int, val mix: Map<String, Int>,
) {
    companion object {
        val BASELINE_MIX = mapOf(
            "workitem.get" to 30, "workitem.list" to 20, "workitem.count" to 5, "workitem.create" to 5,
            "workitem.update_title" to 15, "board.load" to 10, "agile.rerank" to 10, "gantt.load" to 5,
        )
        val S = LoadProfile("S", 25, 0.8, 1_000, 120, 300, BASELINE_MIX)
        val M = LoadProfile("M", 100, 0.8, 1_000, 120, 300, BASELINE_MIX)
    }
}

class OperationPicker(mix: Map<String, Int>, seed: Long) { fun next(): String }

/** Ein virtueller Benutzer: Identität, Projekt, eigener Zufall, Folgeseite der letzten Liste. */
class VirtualUser(val index: Int, val userId: UUID, val projectId: UUID, val random: java.util.SplittableRandom) {
    var listCursor: String? = null
}

interface Operation {
    val name: String
    /** Wirft bei einem unerwarteten Fehler. Ein Revisionskonflikt ist kein Fehler. */
    fun run(user: VirtualUser)
}

class LoadDriver(private val operations: List<Operation>, private val users: List<VirtualUser>, private val profile: LoadProfile, private val seed: Long) {
    /** warm = true: profile.warmupSec Vorlauf derselben Last, dessen Stichproben verworfen werden. */
    fun run(warm: Boolean): List<OperationStats>
}

/** Liest beim Start die Ziel-IDs und baut die virtuellen Benutzer. */
class Workload(dataSource: javax.sql.DataSource, profile: LoadProfile, seed: Long) {
    val hotProjectId: UUID
    val users: List<VirtualUser>
    fun randomItem(user: VirtualUser): UUID        // offenes Arbeitspaket aus dem Projekt des Benutzers, kein Mitglied einer Migrationsgruppe
}

class KernelOperations(jdbc: JdbcClient, queries: WorkItemQueries, tx: TransactionTemplate, workload: Workload) {
    fun all(): List<Operation>      // die acht Operationen aus BASELINE_MIX
    fun get(user: VirtualUser, id: UUID): Map<String, Any?>?
    fun list(user: VirtualUser): WorkItemPage
    fun count(user: VirtualUser): Long
    fun boardLoad(user: VirtualUser): List<Map<String, Any?>>                  // Spalten id, number, title, status_key, rank
    fun ganttLoad(user: VirtualUser): Pair<List<Map<String, Any?>>, List<Map<String, Any?>>>   // Planzeilen, Abhängigkeiten
    fun create(user: VirtualUser): UUID
    fun updateTitle(id: UUID, title: String, expectedRevision: Long): Boolean
    fun rerank(id: UUID, rank: String, expectedRevision: Long): Boolean
}

class LockWaitSampler(dataSource: javax.sql.DataSource, intervalMs: Long = 10) : AutoCloseable {
    fun start()
    fun stats(): OperationStats     // Name "db.lock_wait"
}

object DbGauges {
    fun read(jdbc: JdbcClient): List<Gauge>   // engine.tables.rows, engine.tables.bytes, engine.tables.dead_tuple_ratio, db.total.bytes
}
```

```kotlin
package org.protrack.perf

class BaselineRun(private val dataSource: javax.sql.DataSource, private val dataset: DatasetProfile, private val load: LoadProfile) {
    fun execute(state: String, run: Int, generate: Boolean, resultsRoot: Path, environment: Map<String, String>): Path
}
```

Festlegungen (Entscheidungen dieses Plans):

- **Lastform:** geschlossener Kreis. Jeder virtuelle Benutzer läuft in einem eigenen Thread und beginnt alle `pacingMs` eine Operation; dauert eine Operation länger, folgt die nächste sofort. Jeder Benutzer hat einen eigenen `OperationPicker` mit Seed `seed + index`. Gemessen wird mit `System.nanoTime()` um `Operation.run`. 80 Prozent der Benutzer arbeiten im heißen Projekt und sind dort `member` (Benutzer 0 bis n−1 des Datensatzes); die übrigen arbeiten im ersten Projekt ihrer Mitgliedschaft.
- **Nur Fehler:** Eine Operation, die nur Fehler und keine Stichprobe hat, kann keine Statistik liefern. `LoadDriver` lässt den Lauf zu Ende laufen und wirft dann `IllegalStateException("operation <name> has errors only")`, damit kein Lauf ohne diese Operation abgelegt wird.
- **Ziel-IDs:** `Workload` lädt beim Start alle offenen IDs des heißen Projekts und jedes weiteren benutzten Projekts. Mitglieder der Migrationsgruppen sind ausgenommen.
- **SQL der Operationen.** `<acc>` ist das Fragment `AccessPredicate.workItem("w", user.userId)`. Keine lesende Operation läuft ohne `<acc>`.
  - `workitem.get`: `SELECT w.*, wf.status_key, wf.revision AS workflow_revision, s.start_at, s.end_at, s.duration_min, s.revision AS schedule_revision, a.rank, a.revision AS agile_revision FROM v_workitem_item_v1 w JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id JOIN v_planning_schedule_v1 s ON s.work_item_id = w.id JOIN v_agile_item_v1 a ON a.work_item_id = w.id WHERE w.id = :id AND <acc>`.
  - `workitem.list`: `queries.list(user.userId, WorkItemFilter(projectId = user.projectId), WorkItemSort.NUMBER_ASC, KeysetPage(50, after))`. `after` ist in der Hälfte der Aufrufe `null`, sonst `user.listCursor`; danach wird `listCursor` auf `next` gesetzt.
  - `workitem.count`: `queries.count(user.userId, WorkItemFilter(projectId = user.projectId, statusCategory = "open"))`.
  - `workitem.create`: eine Transaktion. `UPDATE work_item_number_seq SET next_number = next_number + 1 WHERE project_id = :p RETURNING next_number - 1`; `INSERT INTO work_item` (Typ `task`, Stufe `public`, ohne Elternteil, `path = <nummer>`); `INSERT INTO work_item_workflow` (Definition `perf_simple` Version 1, Status `open`); `INSERT INTO work_item_schedule (work_item_id)`; `INSERT INTO work_item_agile (work_item_id, rank)`.
  - `workitem.update_title`: `UPDATE work_item SET title = :title, revision = revision + 1 WHERE id = :id AND revision = :expected`. Die erwartete Revision liest die Operation vorher außerhalb der Zeitmessung.
  - `board.load`: `SELECT w.id, w.number, w.title, wf.status_key, a.rank FROM v_workitem_item_v1 w JOIN v_workflow_item_v1 wf ON wf.work_item_id = w.id JOIN v_agile_item_v1 a ON a.work_item_id = w.id WHERE w.project_id = :hot AND wf.status_category <> 'done' AND <acc> ORDER BY wf.status_key, a.rank LIMIT 500`. Die Grenze von 500 Zeilen ist eine Festlegung dieses Plans; das Konzept nennt für das Zeilenbudget keine Zahl.
  - `agile.rerank`: `UPDATE work_item_agile SET rank = :rank, revision = revision + 1 WHERE work_item_id = :id AND revision = :expected`. Der neue Rang ist der Rang eines zweiten zufälligen Arbeitspakets plus ein zufälliges Zeichen aus `0-9a-z`.
  - `gantt.load`: zwei Abfragen in einer Messung. `SELECT s.* FROM v_planning_schedule_v1 s JOIN v_workitem_item_v1 w ON w.id = s.work_item_id WHERE w.project_id = :hot AND s.start_at IS NOT NULL AND <acc>` und `SELECT d.* FROM v_planning_dependency_v1 d JOIN v_workitem_item_v1 w ON w.id = d.predecessor_id JOIN v_workitem_item_v1 w2 ON w2.id = d.successor_id WHERE d.project_id = :hot AND <acc> AND <acc für w2>`. `<acc für w2>` ist `AccessPredicate.workItem("w2", user.userId)`; eine Abhängigkeit erscheint nur, wenn der Benutzer beide Enden sehen darf.
- **`db.lock_wait`:** `LockWaitSampler` fragt alle 10 ms auf einer eigenen Verbindung `SELECT pid, waitstart FROM pg_locks WHERE NOT granted AND waitstart IS NOT NULL` ab. Verschwindet ein Paar `(pid, waitstart)`, ist die Wartezeit `zuletzt gesehen − waitstart` und zählt als eine Stichprobe. Wartezeiten unter 10 ms bleiben unsichtbar. Wurde in einem Lauf keine Wartezeit gesehen, schreibt der Sampler genau eine Stichprobe mit 0 ms, weil `violations()` mindestens eine Stichprobe verlangt. Beides steht in ADR 0002.
- **Messgrößen**, gelesen am Ende des Laufs: `engine.tables.rows` als Summe von `count(*)` über alle Engine-Tabellen (Namen aus `pg_class`, Schema `public`, `relkind = 'r'`, Name `LIKE 'act\_%'` oder `LIKE 'flw\_%'`); `engine.tables.bytes` als Summe von `pg_total_relation_size`; `engine.tables.dead_tuple_ratio` als `sum(n_dead_tup) / greatest(sum(n_live_tup) + sum(n_dead_tup), 1)` aus `pg_stat_user_tables` für dieselben Tabellen; `db.total.bytes` als `pg_database_size(current_database())`.
- **`BaselineRun.execute`** erzeugt bei `generate = true` den Datensatz, startet `LockWaitSampler`, ruft `LoadDriver.run(warm = state == "warm")`, liest `DbGauges` und schreibt mit `ResultWriter`. `dataset.openWorkItems` in der Messdatei ist der gezählte Wert aus `v_workflow_item_v1` vor dem Lauf.

- [ ] **Schritt 1: Fehlschlagende Unit-Tests für Auswahl und Treiber schreiben.** `OperationPickerTest.kt`:

| Test | Zusicherung |
|---|---|
| `baseline mix adds up to 100 and names exactly the eight kernel operations` | Summe der Gewichte von `BASELINE_MIX` ist 100; die Schlüssel sind genau `workitem.get`, `workitem.list`, `workitem.count`, `workitem.create`, `workitem.update_title`, `board.load`, `agile.rerank`, `gantt.load` |
| `profiles S and M carry the numbers of the plan` | `LoadProfile.S` gleicht `LoadProfile("S", 25, 0.8, 1_000, 120, 300, BASELINE_MIX)`; `LoadProfile.M.virtualUsers = 100` |
| `same seed gives the same sequence and shares follow the weights` | zwei `OperationPicker(mapOf("x" to 90, "y" to 10), 7)` liefern dieselben 10 000 Züge; `y` kommt zwischen 900- und 1 100-mal vor |
| `empty mix and non-positive weight are rejected` | `OperationPicker(emptyMap(), 1)` und `OperationPicker(mapOf("x" to 0), 1)` werfen `IllegalArgumentException` |

`LoadDriverTest.kt` mit diesen Hilfen:

```kotlin
private class Counting(override val name: String, val fail: Boolean = false) : Operation {
    val calls = java.util.concurrent.atomic.AtomicLong()
    override fun run(user: VirtualUser) { calls.incrementAndGet(); if (fail) error("boom") }
}
private val users = List(4) { VirtualUser(it, UUID.randomUUID(), UUID.randomUUID(), java.util.SplittableRandom(it.toLong())) }
private fun profile(mix: Map<String, Int>) = LoadProfile("T", 4, 0.8, 10, 1, 1, mix)
private fun driver(ops: List<Operation>, mix: Map<String, Int>) = LoadDriver(ops, users, profile(mix), 1)
```

| Test | Zusicherung |
|---|---|
| `cold run measures from the first operation` | `a` und `b` je 50: `run(warm = false)` liefert genau die Namen `a` und `b`; die Summe der `samples` gleicht `a.calls + b.calls` |
| `warm run discards the warm-up samples` | nur `a`, `run(warm = true)`: `samples` ist kleiner als `a.calls` und größer als `a.calls / 4` |
| `pacing bounds the rate` | nur `a`, kalt: `a.calls` liegt zwischen 200 und 440 (4 Benutzer × 100 je Sekunde × 1 s, mit Toleranz) |
| `a failing operation counts as error and does not stop the run` | `a` und `Counting("bad", fail = true)` je 50: `run` wirft `IllegalStateException` mit der Meldung `operation bad has errors only`; `bad.calls > 10` und `a.calls > 10` |
| `an operation failing now and then keeps its samples and counts its errors` | Operation `flaky`, die bei jedem zehnten Aufruf wirft: `errors > 0`; `samples + errors` gleicht der Zahl der Aufrufe |
| `mix naming an unknown operation is rejected before the run` | `driver(listOf(Counting("a")), mapOf("zzz" to 1))` wirft schon im Konstruktor `IllegalArgumentException`, Meldung enthält `zzz` |

- [ ] **Schritt 2: Tests ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.load.*"`. Erwartet: Kompilierfehler `Unresolved reference 'LoadProfile'`.
- [ ] **Schritt 3: Kleinste Umsetzung.** `LoadProfile.kt`, `OperationPicker.kt`, `LoadDriver.kt` (mit `VirtualUser` und `Operation`).
- [ ] **Schritt 4: Tests ausführen.** Derselbe Befehl, erwartet grün.
- [ ] **Schritt 5: Commit.** `git add perf/src/main/kotlin/org/protrack/perf/load/LoadProfile.kt perf/src/main/kotlin/org/protrack/perf/load/OperationPicker.kt perf/src/main/kotlin/org/protrack/perf/load/LoadDriver.kt perf/src/test/kotlin/org/protrack/perf/load/OperationPickerTest.kt perf/src/test/kotlin/org/protrack/perf/load/LoadDriverTest.kt` und `git commit -m "feat(perf): baue Lasttreiber mit festem Takt und Operationsmischung"`.

- [ ] **Schritt 6: Fehlschlagende Integrationstests für die Kernoperationen schreiben.** `KernelOperationsTest.kt` erzeugt einmal `ci-small` in `PerfPostgres.freshDatabase("ops")`. Lässt sich die Implementierung von `WorkItemQueries` aus Aufgabe 10 nicht ohne Spring-Kontext erzeugen, baut der Test `KernelOperations` mit einer kleinen Testklasse `JdbcWorkItemQueriesForTest`, sonst mit der echten Klasse. Die Tests zur Rechteprüfung stehen wörtlich:

```kotlin
@Tag("integration")
class KernelOperationsTest {
    // setUp: ds, jdbc, workload = Workload(ds, LoadProfile("T", 4, 0.8, 10, 1, 1, LoadProfile.BASELINE_MIX), 1), ops = KernelOperations(...)
    private fun userByLogin(login: String): VirtualUser   // Benutzer mit hotProjectId
    private fun itemWithRank(rank: Int): UUID              // ein Arbeitspaket des heißen Projekts mit dieser Sichtbarkeitsstufe
    private fun revision(table: String, keyColumn: String, id: UUID): Long

    // Unabhängige Zählung direkt auf den Tabellen: Arbeitspakete des heißen Projekts bis zu einem Rang der Sichtbarkeitsstufe.
    private fun hotCount(maxRank: Int, extra: String = ""): Long = jdbc.sql("""SELECT count(*) FROM work_item w
        JOIN security_level sl ON sl.id = w.security_level_id JOIN work_item_workflow ww ON ww.work_item_id = w.id
        JOIN workflow_status s ON s.id = ww.status_id JOIN work_item_schedule p ON p.work_item_id = w.id
        WHERE w.project_id = ? AND sl.rank <= ? $extra""").params(workload.hotProjectId, maxRank).query(Long::class.java).single()
    private fun securityRank(id: Any?): Int =
        jdbc.sql("SELECT sl.rank FROM work_item w JOIN security_level sl ON sl.id = w.security_level_id WHERE w.id = ?").param(id).query(Int::class.java).single()

    @Test
    fun `get applies the access predicate`() {
        val member = userByLogin("user00000")                       // clearance 1
        assertThat(ops.get(member, itemWithRank(0))).isNotNull()
        assertThat(ops.get(member, itemWithRank(2))).isNull()
        assertThat(ops.get(userByLogin("user00049"), itemWithRank(0))).isNull()     // keine Gruppe
    }

    @Test
    fun `list returns a page of 50 in number order and nothing for a user without group`() {
        val page = ops.list(userByLogin("user00000"))
        assertThat(page.rows).hasSize(50)
        assertThat(page.rows.map { it.number }).isSorted()
        assertThat(page.rows).allMatch { it.projectId == workload.hotProjectId && securityRank(it.id) <= 1 }
        assertThat(ops.list(userByLogin("user00049")).rows).isEmpty()
    }

    @Test
    fun `count equals the visible open items and is zero for a user without group`() {
        assertThat(ops.count(userByLogin("user00000"))).isEqualTo(hotCount(1, "AND s.category = 'open'")).isGreaterThan(0)
        assertThat(ops.count(userByLogin("user00000"))).isLessThan(hotCount(2, "AND s.category = 'open'"))      // Rang 2 bleibt verborgen
        assertThat(ops.count(userByLogin("user00049"))).isEqualTo(0)
    }

    @Test
    fun `board holds at most 500 visible rows that are not done, ordered by status and rank`() {
        val rows = ops.boardLoad(userByLogin("user00000"))
        assertThat(rows).hasSize(minOf(500L, hotCount(1, "AND s.category <> 'done'")).toInt())
        assertThat(rows.map { it["status_key"] }).doesNotContain("done")
        assertThat(rows).allMatch { securityRank(it["id"]) <= 1 }
        assertThat(rows.map { "${it["status_key"]}|${it["rank"]}" }).isSorted()
        assertThat(ops.boardLoad(userByLogin("user00049"))).isEmpty()
    }

    @Test
    fun `gantt returns only visible plan rows with a start and only dependencies between them`() {
        val (plan, deps) = ops.ganttLoad(userByLogin("user00000"))
        assertThat(plan).hasSize(hotCount(1, "AND p.start_at IS NOT NULL").toInt()).isNotEmpty()
        assertThat(plan).allMatch { it["start_at"] != null }
        val visible = plan.map { it["work_item_id"] }.toSet()
        assertThat(deps).isNotEmpty().allMatch { it["predecessor_id"] in visible && it["successor_id"] in visible }
        assertThat(deps.size).isLessThan(DatasetProfile.CI_SMALL.hotProjectDependencies)                         // Abhängigkeiten an Rang 2 fehlen
        val nobody = ops.ganttLoad(userByLogin("user00049"))
        assertThat(nobody.first).isEmpty(); assertThat(nobody.second).isEmpty()
    }
}
```

Die übrigen Fälle derselben Klasse:

| Test | Zusicherung |
|---|---|
| `every operation of the mix runs once without error` | jede Operation aus `ops.all()` läuft für `workload.users.first()` ohne Ausnahme; die Namen sind genau die Schlüssel von `BASELINE_MIX` |
| `get returns all four parts` | Schlüssel des Ergebnisses für `user00011` enthalten `title`, `status_key`, `workflow_revision`, `schedule_revision`, `rank`, `agile_revision` |
| `create takes the next number and writes four rows` | `number` des neuen Arbeitspakets gleicht `next_number` vor dem Aufruf; danach ist `next_number` um 1 größer; `work_item_workflow`, `work_item_schedule` und `work_item_agile` haben je eine Zeile mit `revision = 1` |
| `update title with a stale revision changes nothing` | erster Aufruf mit der gelesenen Revision liefert `true`, zweiter mit derselben `false`; Titel ist `new`; Revision ist um genau 1 gestiegen |
| `rerank touches only the agile revision` | erster Aufruf `true`, zweiter mit alter Revision `false`; `work_item_agile.revision` um 1 gestiegen; `work_item.revision` unverändert; `work_item_schedule.revision = 1` (keine Operation der Mischung schreibt eine Planzeile) |
| `workload leaves out the migration groups and keeps users inside their project` | 2 000 Aufrufe von `randomItem(workload.users.last())` liefern kein Mitglied einer Definition `perf_mig_%`; genau 3 der 4 Benutzer arbeiten im heißen Projekt (80 Prozent, abgerundet) |
| `gauges report an idle engine` | Namen genau `engine.tables.rows`, `engine.tables.bytes`, `engine.tables.dead_tuple_ratio`, `db.total.bytes`; Einheit von `engine.tables.rows` ist `rows`, von `engine.tables.dead_tuple_ratio` `ratio`; `db.total.bytes` über 1 000 000 |

`LockWaitSamplerTest.kt`:

```kotlin
@Tag("integration")
class LockWaitSamplerTest {
    @Test
    fun `no contention yields one sample of zero`() {
        LockWaitSampler(ds).use { s -> s.start(); Thread.sleep(200)
            assertThat(s.stats()).extracting("name", "samples", "max").containsExactly("db.lock_wait", 1, 0.0) }
    }

    @Test
    fun `a blocked update is seen as one wait of about the blocking time`() {
        LockWaitSampler(ds).use { s ->
            s.start()
            ds.connection.use { holder ->
                holder.autoCommit = false
                holder.createStatement().execute("SELECT 1 FROM work_item WHERE id = '$id' FOR UPDATE")
                val blocked = Thread { ds.connection.use { it.createStatement().execute("UPDATE work_item SET title = title WHERE id = '$id'") } }
                blocked.start(); Thread.sleep(300); holder.commit(); blocked.join()
            }
            Thread.sleep(50)
            val st = s.stats()
            assertThat(st.samples).isEqualTo(1)
            assertThat(st.max).isBetween(200.0, 600.0)
        }
    }
}
```

- [ ] **Schritt 7: Tests ausführen.** `./gradlew :perf:integrationTest --tests "org.protrack.perf.load.*"`. Erwartet: Kompilierfehler `Unresolved reference 'KernelOperations'`.
- [ ] **Schritt 8: Kleinste Umsetzung.** `Workload.kt`, `KernelOperations.kt`, `LockWaitSampler.kt`, `DbGauges.kt` mit dem SQL aus den Festlegungen.
- [ ] **Schritt 9: Tests ausführen.** Derselbe Befehl, erwartet grün.
- [ ] **Schritt 10: Commit.** `git add perf/src/main/kotlin/org/protrack/perf/load/ perf/src/test/kotlin/org/protrack/perf/load/KernelOperationsTest.kt perf/src/test/kotlin/org/protrack/perf/load/LockWaitSamplerTest.kt` und `git commit -m "feat(perf): messe Kernoperationen mit Rechteprüfung und Sperrwartezeit"`.

- [ ] **Schritt 11: Fehlschlagenden Rauchtest der Messkette schreiben.** `PerfSmokeTest.kt`:

```kotlin
@Tag("integration")
class PerfSmokeTest {
    @TempDir lateinit var out: Path

    @Test
    fun `ci-small runs the whole chain and writes a valid result`() {
        val ds = PerfPostgres.freshDatabase("smoke")
        val path = BaselineRun(ds, DatasetProfile.CI_SMALL, LoadProfile("S", 4, 0.8, 20, 1, 3, LoadProfile.BASELINE_MIX))
            .execute(state = "cold", run = 1, generate = true, resultsRoot = out, environment = mapOf("host" to "test", "cpuLimit" to "none", "memoryLimit" to "none"))
        val r = ResultJson.read(path)
        assertThat(r.suite).isEqualTo("baseline"); assertThat(r.task).isEqualTo("S0-4")
        assertThat(r.dataset).isEqualTo(Dataset("ci-small", 1, 10_000))
        assertThat(r.operations.map { it.name }).containsExactlyInAnyOrder(*(LoadProfile.BASELINE_MIX.keys + "db.lock_wait").toTypedArray())
        assertThat(r.operations.sumOf { it.errors }).isEqualTo(0)
        assertThat(r.gauges.map { it.name }).contains("engine.tables.rows", "db.total.bytes")
        assertThat(r.durationSec).isGreaterThanOrEqualTo(3.0)
    }
}
```

- [ ] **Schritt 12: Test ausführen.** `./gradlew :perf:integrationTest --tests "org.protrack.perf.PerfSmokeTest"`. Erwartet: Kompilierfehler `Unresolved reference 'BaselineRun'`.
- [ ] **Schritt 13: Kleinste Umsetzung.** `BaselineRun.kt` nach der Festlegung.
- [ ] **Schritt 14: Test ausführen.** Derselbe Befehl, erwartet grün.
- [ ] **Schritt 15: Commit.** `git add perf/src/main/kotlin/org/protrack/perf/BaselineRun.kt perf/src/test/kotlin/org/protrack/perf/PerfSmokeTest.kt` und `git commit -m "feat(perf): verbinde Generator, Lasttreiber und Messdatei zum Basislauf"`.
- [ ] **Schritt 16: Einstieg für `./ci.sh perf-smoke` und Commit.** Zuerst rot sehen: `./ci.sh perf-smoke` endet mit `perf/scripts/perf-smoke.sh missing` und Exit-Code 1 (Vertrag aus Aufgabe 6). Dann `perf/scripts/perf-smoke.sh` anlegen (ausführbar, `set -euo pipefail`), einziger Befehl: `./gradlew :perf:integrationTest --tests "org.protrack.perf.PerfSmokeTest"`. `ci.sh` bleibt unverändert. Auf `testbox`: `./ci.sh perf-smoke`, erwartet Exit-Code 0. Zeile zum Ist-Aufwand eintragen. `git add perf/scripts/perf-smoke.sh docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "build(perf): hänge den Rauchtest der Messkette an ci.sh perf-smoke"`.

### Aufgabe 14: Hardwareprofile, Messskripte und Basismessung (S0-4)

**Dateien:**

- Anlegen: `perf/compose/docker-compose.s.yml`, `perf/compose/docker-compose.m.yml`
- Anlegen: `perf/scripts/db.sh`, `perf/scripts/measure.sh`
- Anlegen: `perf/src/main/kotlin/org/protrack/perf/HardwareProfile.kt`, `PerfArgs.kt`, `PerfMain.kt`
- Ändern: `perf/build.gradle.kts` (Aufgaben `generateData`, `measure`)
- Ändern: `perf/src/test/kotlin/org/protrack/perf/testsupport/PerfPostgres.kt` (`access`)
- Anlegen: `perf/results/<jjjj-mm-tt>/baseline-{S,M}-{cold,warm}-{1,2,3}.json` (12 Dateien, vom Messlauf)
- Anlegen: `perf/results/<jjjj-mm-tt>/logs/baseline-generate.txt`, `…/logs/baseline-measure-{S,M}.txt`
- Nachtrag 2026-12-07: `perf/results/2026-12-06/FEHLVERSUCH.md`; `perf/scripts/explain-baseline.sql`, `perf/scripts/explain-variants.sql` mit Protokollen `perf/results/2026-12-07/logs/explain-{baseline,variants}.txt`; `app/src/main/resources/db/migration/planning/V0016__planning_schedule_scheduled_idx.sql`; geändert `perf/src/main/kotlin/org/protrack/perf/load/LockWaitSampler.kt`, `perf/src/test/kotlin/org/protrack/perf/result/ResultFilesTest.kt`, `perf/src/test/kotlin/org/protrack/perf/load/KernelOperationsTest.kt`
- Test: `perf/src/test/kotlin/org/protrack/perf/DbScriptTest.kt`, `ComposeFilesTest.kt`, `MeasureScriptTest.kt`
- Test: `perf/src/test/kotlin/org/protrack/perf/HardwareProfileTest.kt`, `PerfArgsTest.kt`, `PerfMainTest.kt`
- Test: `perf/src/test/kotlin/org/protrack/perf/GenerateDataTaskTest.kt` (`@Tag("integration")`)
- Test: `perf/src/test/kotlin/org/protrack/perf/BaselineCompletenessTest.kt`
- Ändern: `docs/nachweise/stufe-0-ist-aufwand.md`

**Schnittstellen:**

- Verbraucht: `BaselineRun`, `CopyDataGenerator`, `LoadProfile.S`, `LoadProfile.M` (Aufgaben 12 und 13); Katalogwert `postgres-image` und Systemeigenschaft `protrack.postgres.image` (Kopf); `org.protrack.ProTrackApplication` (Aufgabe 1). Die Umgebungsvariable `PROTRACK_POSTGRES_IMAGE` gilt nur für Compose über `db.sh`; `PerfMain` liest sie nicht.
- Liefert (nicht im Kopf):

```kotlin
package org.protrack.perf

enum class HardwareProfile(val pgCpus: String, val pgMemory: String, val pgSharedBuffers: String, val jvmProcessors: Int, val jvmXmx: String,
                           val dbPoolSize: Int, val pgMaxConnections: Int) {       // die letzten beiden: Nachtrag 2026-12-07
    S("1", "2g", "512MB", 1, "1536m", 30, 100),
    M("2", "5g", "1280MB", 2, "3g", 105, 150);
    companion object { const val POOL_RESERVE = 5 }

    val jvmArgs: List<String>                      // "-XX:ActiveProcessorCount=<n>", "-Xmx<wert>"
    fun environment(host: String, postgresImage: String, virtualUsers: Int): Map<String, String>
    /** Wirft IllegalStateException, wenn die laufende JVM nicht mit jvmArgs gestartet wurde. maxHeapBytes darf bis zu 10 Prozent unter -Xmx liegen. */
    fun verifyJvm(availableProcessors: Int, maxHeapBytes: Long)
}

sealed interface PerfCommand {
    data class Generate(val suite: String, val dataset: DatasetProfile) : PerfCommand
    data class Measure(val suite: String, val dataset: DatasetProfile, val profile: HardwareProfile, val state: String, val run: Int) : PerfCommand
    data object Evaluate : PerfCommand                     // Ausführung folgt in Aufgabe 17
}

object PerfArgs { fun parse(args: List<String>): PerfCommand }     // Suiten baseline, runtime-a, runtime-b; IllegalArgumentException nennt das Argument

object PerfMain { fun run(args: List<String>, repoRoot: java.nio.file.Path) }   // testbarer Einstieg
fun main(args: Array<String>)                                       // ruft PerfMain.run(args.toList(), Path.of(System.getProperty("protrack.repo.root")))
```

```kotlin
// PerfPostgres, zusätzlich:
data class DbAccess(val url: String, val user: String, val password: String, val dataSource: javax.sql.DataSource)
fun access(name: String): DbAccess        // wie freshDatabase, dazu die Zugangsdaten für einen Kindprozess
```

Festlegungen:

- **Gradle-Aufgaben** in `perf/build.gradle.kts`, beide vom Typ `JavaExec` mit `mainClass = "org.protrack.perf.PerfMainKt"`, `workingDir = rootDir`, `systemProperty("protrack.repo.root", rootDir.absolutePath)` und `systemProperty("protrack.postgres.image", "postgres:" + rootProject.libs.versions.postgres.image.get())`.
  - `generateData`: `./gradlew :perf:generateData -Psuite=baseline -Pdataset=arch-1m`; `jvmArgs("-Xmx1536m")`.
  - `measure`: `./gradlew :perf:measure -Psuite=baseline -Pdataset=arch-1m -Pprofile=S -Pstate=cold -Prun=1`; `jvmArgs` aus dem Profil. Die Aufgabe ist nie `UP-TO-DATE`.
- **`PerfMain.run`**, in dieser Reihenfolge: `PerfArgs.parse`; Ablehnung der Suiten `runtime-a` und `runtime-b` mit `IllegalArgumentException("suite <suite> is not available before task 16")`; für `Generate` und `Measure` `val image = System.getProperty("protrack.postgres.image") ?: error("protrack.postgres.image is not set")` und die Ausgabezeile `perf: repo=<repoRoot> image=<image>`; bei `Measure` `profile.verifyJvm(Runtime.getRuntime().availableProcessors(), Runtime.getRuntime().maxMemory())`; dann der Spring-Kontext mit `SpringApplicationBuilder(ProTrackApplication::class.java).run("--protrack.workflow.runtime=b")`. `Measure` mit Suite `baseline` ruft `BaselineRun(...).execute(generate = false, resultsRoot = <repo>/perf/results, environment = profile.environment(hostname, image, load.virtualUsers))`. `Generate` mit Suite `baseline` ruft `CopyDataGenerator().generate(...)` und gibt am Ende die Zeile `generated <dataset>: <n> work items, <m> open, <sek> s, <rate> work items/s` aus (ganze Sekunden, mindestens 1; Rate abgerundet).
- **Compose-Dateien**, je ein Dienst `postgres`. `docker-compose.s.yml`: Projektname `protrack-perf-s`; `image: ${PROTRACK_POSTGRES_IMAGE:?set by perf/scripts/db.sh}`; `cpus: "1"`; `mem_limit: 2g`; Befehl `postgres -c shared_buffers=512MB`; `POSTGRES_DB`, `POSTGRES_USER` und `POSTGRES_PASSWORD` je `protrack`; Port `127.0.0.1:55432:5432`; Datenträger `data:/var/lib/postgresql`; Healthcheck `pg_isready -U protrack -d protrack` alle 2 Sekunden, 30 Versuche. Der Datenträger `data` ist `external: true` mit dem Namen `protrack-perf-${PERF_SUITE:?set by perf/scripts/db.sh}`. `docker-compose.m.yml` ist gleich bis auf `protrack-perf-m`, `cpus: "2"`, `mem_limit: 5g`, `shared_buffers=1280MB`. Beide Profile binden denselben Datenträger je Suite; es läuft immer nur eines. Alle anderen PostgreSQL-Einstellungen bleiben beim Standard, auch Autovacuum.
- **`perf/scripts/db.sh [--dry-run] <up|restart|down> <S|M> <suite>`:** liest `postgres-image` aus `gradle/libs.versions.toml`, setzt `PROTRACK_POSTGRES_IMAGE=postgres:<wert>` und `PERF_SUITE=<suite>`, legt den Datenträger mit `docker volume create protrack-perf-<suite>` an, falls er fehlt, ruft `docker compose -f perf/compose/docker-compose.<s|m>.yml <up -d --wait|restart|down>` und wartet nach `restart` auf `pg_isready`. `down` entfernt nie einen Datenträger. Mit `--dry-run` gibt das Skript je Zeile einen Befehl aus, mit den gesetzten Variablen davor, und führt nichts aus.
- **`perf/scripts/measure.sh [--dry-run] <suite> <S|M> <dataset>`:** prüft ohne `--dry-run` als Erstes `sudo -n true` und bricht sonst mit `passwordless sudo is required for drop_caches` ab. Danach einmal `./gradlew :perf:classes`. Für `lauf` in 1, 2, 3: `db.sh restart`; `sync && echo 3 | sudo -n tee /proc/sys/vm/drop_caches`; `./gradlew --no-daemon :perf:measure … -Pstate=cold -Prun=<lauf>`; danach ohne Neustart dasselbe mit `-Pstate=warm`. Das Skript exportiert `<db-env>`. Die gesamte Ausgabe geht zusätzlich nach `perf/results/<datum>/logs/<suite>-measure-<profil>.txt`. Mit `--dry-run` gibt es nur die Befehle aus, je Zeile einen. Es bricht beim ersten Fehler ab (`set -euo pipefail`).
- **Nachtrag 2026-12-07 (Entscheidung des Auftraggebers „Pool fixen, neu messen"):**
  - **Pool:** `maximum-pool-size` des Hikari-Pools im Messkontext ist `dbPoolSize` des Profils: virtuelle Benutzer plus `POOL_RESERVE` = 5 für die Job-Acquirer der eingebetteten Engine (sie läuft auch mit Laufzeit `b` im Kontext) und den Kontextstart, also S 30 und M 105. `PerfMain.springArgs` übergibt bei `Measure` `--spring.datasource.hikari.maximum-pool-size=<n>`; nach dem Start prüft `PerfMain` die Größe. `environment` jeder Messdatei enthält zusätzlich `dbPoolSize` und `pgMaxConnections`.
  - **`max_connections`:** Abweichend von „alle anderen Einstellungen beim Standard" setzen die Compose-Dateien `-c max_connections=<pgMaxConnections>`: S 100 (gleich dem Standard), M 150. Bedingung (`HardwareProfileTest`): `pgMaxConnections >= dbPoolSize + 1 (Sampler) + 3 (superuser_reserved_connections)`.
  - **Sampler:** `LockWaitSampler` öffnet seine Verbindung mit URL und Zugangsdaten des Hikari-Pools über `DriverManager`, außerhalb des Pools, mit `application_name` `protrack-perf-lock-wait`.
  - **Diagnose `board.load`, `gantt.load`, `workitem.count`:** `EXPLAIN (ANALYZE, BUFFERS)` auf `protrack-perf-baseline` (`perf/scripts/explain-baseline.sql`). Die Statistik war aktuell; `CopyDataGenerator` führt nach dem Laden schon `ANALYZE` aus, ein zusätzliches `ANALYZE` ist nicht nötig. Einzeln auf S: `board.load` 0,68 s, `gantt.load` 0,18 s plus 0,13 s, `workitem.count` 0,57 s. Den größten Teil kostet die Rechtebedingung je Zeile für die rund 21 000 Arbeitspakete des heißen Projekts; dazu kommt JIT mit bis zu 0,24 s. Das Minimum von 6,7 s unter Last entsteht, weil sich bis zu 10 Abfragen eine CPU teilen. Behoben ist nur der fehlende Index: `gantt.load` las alle 1,1 Mio. Planzeilen per Parallel Seq Scan; `V0016` legt den Teilindex `work_item_schedule_scheduled_idx` an (`work_item_id`, `WHERE start_at IS NOT NULL`), danach 58 ms statt 181 ms (`perf/scripts/explain-variants.sql`, Test in `KernelOperationsTest`). JIT bleibt beim Standard (siehe Rückmeldung an den Auftraggeber).
  - **Migration vor der Messung:** `V0016` läuft beim ersten Start eines Kontexts gegen `protrack-perf-baseline` und liest dabei `work_item_schedule`. Damit der erste kalte Lauf nicht vorgewärmt ist, wird sie vor `measure.sh` einmal angewendet: `perf/scripts/db.sh up S baseline`, dann `<db-env> ./gradlew --no-daemon :perf:generateData -Psuite=baseline -Pdataset=arch-1m` (Flyway migriert, danach bricht der Generator erwartet mit `database is not empty` ab), dann `perf/scripts/db.sh down S baseline`.
  - **Fehlversuch:** Ein Ergebnisordner mit `FEHLVERSUCH.md` (Zeile `Grund: …`) gehört nicht zur Basismessung. Die Messdateien darin bleiben unverändert und werden weiter von `ResultFilesTest` streng gelesen.

- [ ] **Schritt 1: Fehlschlagende Tests für Skripte und Compose-Dateien schreiben.** Alle drei Klassen starten Prozesse im Verzeichnis `protrack.repo.root`. `DbScriptTest.kt` ruft `bash perf/scripts/db.sh <argumente>` und liest Exit-Code und Ausgabezeilen; `image` ist `"postgres:"` plus der Wert, den der Test selbst aus der Zeile `postgres-image = "…"` in `gradle/libs.versions.toml` liest.

| Test | Zusicherung |
|---|---|
| `dry run of up prints image, suite, volume and compose call` | `--dry-run up S baseline`: Exit-Code 0; die Ausgabe enthält `PROTRACK_POSTGRES_IMAGE=$image`, `PERF_SUITE=baseline`, `docker volume create protrack-perf-baseline` und `-f perf/compose/docker-compose.s.yml up -d --wait` |
| `profile M selects the M file` | `--dry-run up M baseline`: enthält `docker-compose.m.yml` und nicht `docker-compose.s.yml` |
| `down never removes a volume` | `--dry-run down S baseline`: keine Zeile enthält ` -v` oder `volume rm` |
| `unknown profile and unknown subcommand fail` | `--dry-run up L baseline` und `--dry-run frobnicate S baseline`: Exit-Code ungleich 0 |

`ComposeFilesTest.kt`:

| Test | Zusicherung |
|---|---|
| `compose files carry the limits of measuring rule 2` | `docker-compose.s.yml` enthält `cpus: "1"`, `mem_limit: 2g`, `shared_buffers=512MB`, `${PROTRACK_POSTGRES_IMAGE`, `protrack-perf-${PERF_SUITE`; `docker-compose.m.yml` enthält `cpus: "2"`, `mem_limit: 5g`, `shared_buffers=1280MB` und dieselben beiden Variablen; keine Datei passt auf `postgres:\d` (keine feste Serverversion außerhalb des Katalogs) |
| `docker compose accepts both files` (`@Tag("integration")` an der Methode) | `docker compose -f <datei> config -q` mit `PROTRACK_POSTGRES_IMAGE=$image` und `PERF_SUITE=baseline` endet für beide Dateien mit Exit-Code 0 |

`MeasureScriptTest.kt`:

```kotlin
class MeasureScriptTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))
    private fun dryRun(vararg a: String): List<String> {
        val p = ProcessBuilder(listOf("bash", "perf/scripts/measure.sh", "--dry-run") + a).directory(repo.toFile()).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readLines()
        assertThat(p.waitFor()).describedAs(out.joinToString("\n")).isEqualTo(0)
        return out
    }

    @Test
    fun `three runs, each cold then warm, cold after restart and cache drop`() {
        val lines = dryRun("baseline", "S", "arch-1m")
        val measures = lines.filter { it.contains(":perf:measure") }
        assertThat(measures.map { Regex("-Pstate=(\\w+) -Prun=(\\d)").find(it)!!.destructured.toList() })
            .containsExactly(listOf("cold", "1"), listOf("warm", "1"), listOf("cold", "2"), listOf("warm", "2"), listOf("cold", "3"), listOf("warm", "3"))
        assertThat(measures).allMatch { it.contains("--no-daemon") && it.contains("-Psuite=baseline") && it.contains("-Pprofile=S") && it.contains("-Pdataset=arch-1m") }
        measures.filter { it.contains("-Pstate=cold") }.forEach { cold ->
            val i = lines.indexOf(cold)
            assertThat(lines[i - 2]).contains("db.sh restart S baseline")
            assertThat(lines[i - 1]).contains("sudo -n tee /proc/sys/vm/drop_caches")
        }
        measures.filter { it.contains("-Pstate=warm") }.forEach { warm ->
            assertThat(lines[lines.indexOf(warm) - 1]).contains("-Pstate=cold")
        }
    }
}
```

| Test | Zusicherung |
|---|---|
| `unknown profile fails` | `--dry-run baseline L arch-1m`: Exit-Code ungleich 0 |
| `without passwordless sudo the script stops before any other command` | Aufruf ohne `--dry-run` mit einem `PATH`, an dessen Anfang ein Verzeichnis mit zwei Attrappen liegt: `sudo` endet mit 1, `docker` legt eine Markierungsdatei an. Exit-Code ungleich 0; die Ausgabe enthält `passwordless sudo is required for drop_caches`; die Markierungsdatei fehlt |

- [ ] **Schritt 2: Tests ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.DbScriptTest" --tests "org.protrack.perf.ComposeFilesTest" --tests "org.protrack.perf.MeasureScriptTest"`. Erwartet rot: Exit-Code 127 statt 0, weil beide Skripte fehlen, und `NoSuchFileException` für `docker-compose.s.yml`.
- [ ] **Schritt 3: Kleinste Umsetzung.** Beide Compose-Dateien, `db.sh` und `measure.sh` (ausführbar, `chmod +x`) nach den Festlegungen.
- [ ] **Schritt 4: Tests ausführen.** Derselbe Befehl, erwartet grün. Auf `testbox`: `./gradlew :perf:integrationTest --tests "org.protrack.perf.ComposeFilesTest"`, erwartet grün.
- [ ] **Schritt 5: Commit.** `git add perf/compose/ perf/scripts/db.sh perf/scripts/measure.sh perf/src/test/kotlin/org/protrack/perf/DbScriptTest.kt perf/src/test/kotlin/org/protrack/perf/ComposeFilesTest.kt perf/src/test/kotlin/org/protrack/perf/MeasureScriptTest.kt` und `git commit -m "build(perf): lege Compose-Profile S und M und Messskripte kalt und warm an"`.

- [ ] **Schritt 6: Fehlschlagende Tests für Profil, Argumente und Einstieg schreiben.** `HardwareProfileTest.kt`:

| Test | Zusicherung |
|---|---|
| `profiles carry the limits of measuring rule 2` | `S.jvmArgs` ist genau `-XX:ActiveProcessorCount=1`, `-Xmx1536m`; `M.jvmArgs` genau `-XX:ActiveProcessorCount=2`, `-Xmx3g`. `S.environment("testbox", "postgres:x", 25)` enthält `host=testbox`, `cpuLimit=pg=1;jvm=1`, `memoryLimit=pg=2g;jvm=1536m`, `postgresImage=postgres:x`, `sharedBuffers=512MB`, `virtualUsers=25`. `M.environment("testbox", "postgres:x", 100)` enthält `cpuLimit=pg=2;jvm=2` und `memoryLimit=pg=5g;jvm=3g` |
| `a jvm started without the profile flags is refused` | `S.verifyJvm(1, 1536 MiB)` und `S.verifyJvm(1, 1400 MiB)` werfen nicht; `S.verifyJvm(6, 1536 MiB)` wirft `IllegalStateException` mit `ActiveProcessorCount`; `S.verifyJvm(1, 4 GiB)` und `S.verifyJvm(1, 1300 MiB)` werfen `IllegalStateException` mit `Xmx` |

`PerfArgsTest.kt`:

| Eingabe | Zusicherung |
|---|---|
| `measure --suite=baseline --dataset=arch-1m --profile=S --state=cold --run=2` | `PerfCommand.Measure("baseline", DatasetProfile.ARCH_1M, HardwareProfile.S, "cold", 2)` |
| `generate --suite=baseline --dataset=ci-small` | `PerfCommand.Generate("baseline", DatasetProfile.CI_SMALL)` |
| `evaluate` | `PerfCommand.Evaluate` |
| `measure` mit `--suite=smoke`, mit `--suite=rechenkern`, mit `--dataset=huge`, mit `--profile=L`, mit `--state=hot`, mit `--run=0` (sonst wie Zeile 1); `frobnicate` | je `IllegalArgumentException`; die Meldung enthält `suite`, `suite`, `dataset`, `profile`, `state`, `run` beziehungsweise `command` |

`PerfMainTest.kt`, `repo` ist `protrack.repo.root`:

| Test | Zusicherung |
|---|---|
| `comparison suites are refused before a JVM check or a Spring context` | für `runtime-a` und `runtime-b`: `measure --suite=<s> --dataset=ci-small --profile=S --state=cold --run=1` und `generate --suite=<s> --dataset=ci-small` werfen `IllegalArgumentException` mit der Meldung `suite <s> is not available before task 16` |
| `a missing image property stops the run before the JVM check` | `System.clearProperty("protrack.postgres.image")` (im `finally` zurücksetzen), dann `measure --suite=baseline --dataset=ci-small --profile=S --state=cold --run=1`: `IllegalStateException` mit der Meldung `protrack.postgres.image is not set` |

`GenerateDataTaskTest.kt` startet die Gradle-Aufgabe wirklich und deckt damit `protrack.repo.root`, `protrack.postgres.image` und `workingDir` der `JavaExec`-Aufgaben ab. Der eigene Projekt-Cache hält den inneren Lauf vom äußeren getrennt.

```kotlin
@Tag("integration")
class GenerateDataTaskTest {
    @Test
    fun `generateData runs through Gradle with repo root and image from the build`(@TempDir cache: Path) {
        val repo = Path.of(System.getProperty("protrack.repo.root"))
        val db = PerfPostgres.access("gradle_gen")
        val pb = ProcessBuilder("./gradlew", "--no-daemon", "--project-cache-dir", cache.toString(), ":perf:generateData", "-Psuite=baseline", "-Pdataset=ci-small")
            .directory(repo.toFile()).redirectErrorStream(true)
        pb.environment().putAll(mapOf("PROTRACK_DB_URL" to db.url, "PROTRACK_DB_USER" to db.user, "PROTRACK_DB_PASSWORD" to db.password))
        val p = pb.start(); val out = p.inputStream.bufferedReader().readText()
        assertThat(p.waitFor()).describedAs(out).isEqualTo(0)
        assertThat(out).contains("perf: repo=$repo image=${System.getProperty("protrack.postgres.image")}")
        assertThat(out).containsPattern("generated ci-small: 11000 work items, 10000 open, \\d+ s, \\d+ work items/s")
        assertThat(JdbcClient.create(db.dataSource).sql("SELECT count(*) FROM work_item").query(Long::class.java).single()).isEqualTo(11_000)
    }
}
```

- [ ] **Schritt 7: Tests ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.HardwareProfileTest" --tests "org.protrack.perf.PerfArgsTest" --tests "org.protrack.perf.PerfMainTest"`. Erwartet: Kompilierfehler `Unresolved reference 'HardwareProfile'`.
- [ ] **Schritt 8: Kleinste Umsetzung, zuerst ohne Gradle-Aufgaben.** `HardwareProfile.kt`, `PerfArgs.kt`, `PerfMain.kt`, `PerfPostgres.access`. Die drei Unit-Tests sind grün. Auf `testbox`: `./gradlew :perf:integrationTest --tests "org.protrack.perf.GenerateDataTaskTest"`, erwartet rot mit `Task 'generateData' not found in project ':perf'` in der beschriebenen Ausgabe. Danach die beiden Gradle-Aufgaben ergänzen.
- [ ] **Schritt 9: Tests ausführen.** Beide Befehle aus Schritt 7 und 8, erwartet grün.
- [ ] **Schritt 10: Commit.** `git add perf/build.gradle.kts perf/src/main/kotlin/org/protrack/perf/HardwareProfile.kt perf/src/main/kotlin/org/protrack/perf/PerfArgs.kt perf/src/main/kotlin/org/protrack/perf/PerfMain.kt perf/src/test/kotlin/org/protrack/perf/testsupport/PerfPostgres.kt perf/src/test/kotlin/org/protrack/perf/HardwareProfileTest.kt perf/src/test/kotlin/org/protrack/perf/PerfArgsTest.kt perf/src/test/kotlin/org/protrack/perf/PerfMainTest.kt perf/src/test/kotlin/org/protrack/perf/GenerateDataTaskTest.kt` und `git commit -m "feat(perf): starte Datenerzeugung und Messlauf mit Profil S oder M über Gradle"`.

- [ ] **Schritt 11: Erwartung an die Basismessung als fehlschlagenden Test schreiben.** `BaselineCompletenessTest.kt` liest alle Dateien unter `perf/results`, deren Name mit `baseline-` beginnt, mit `ResultJson.read`. Nachtrag 2026-12-07: nur aus Ordnern ohne `FEHLVERSUCH.md`; zusätzlich der Test `the baseline of 2026-12-06 is kept as a failed attempt with its reason` (Datei vorhanden, Zeile `Grund:`, 12 Messdateien im Ordner), und `all baseline runs come from one commit` verlangt auch genau einen Ordner. Nachtrag 2026-12-11 (Aufgabe 42): Ordner mit `ABGELOEST.md` zählen wie Ordner mit `FEHLVERSUCH.md` nicht mit; der Test nutzt den Filter von `PerfMain.readResults` (Ablöseregel, Abschnitt „Messdateien").

| Test | Zusicherung |
|---|---|
| `baseline holds three runs for every profile and state` | für jedes Profil aus `S`, `M`, jeden Zustand aus `cold`, `warm` und jeden Lauf 1 bis 3 gibt es eine Datei |
| `every baseline run measured one million open items without engine instances` | die Liste ist nicht leer; für jede Datei: `task = "S0-4"`; `dataset.name = "arch-1m"`; `dataset.openWorkItems >= 1_000_000`; `durationSec >= 300.0`; die Operationen enthalten alle Schlüssel von `BASELINE_MIX` und `db.lock_wait`, aber weder `workflow.transition` noch `workflow.start`; `engine.tables.rows < 1_000`; `environment["cpuLimit"]` ist `pg=1;jvm=1` auf S und `pg=2;jvm=2` auf M; `environment["virtualUsers"]` ist `25` auf S und `100` auf M |
| `all baseline runs come from one commit` | genau ein Wert von `gitCommit` |

- [ ] **Schritt 12: Test ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.BaselineCompletenessTest"`. Erwartet rot: `baseline-S-cold-1` fehlt.
- [ ] **Schritt 13: Dauer hochrechnen und Datensatz erzeugen.** Der Arbeitsbaum ist sauber und committet (`git status --porcelain` leer), damit `gitCommit` den gemessenen Stand nennt. Alle Befehle laufen auf `testbox`. Für die Datenerzeugung gilt die Betriebsgrenze aus dem Kopf.
  1. Rate ablesen: `perf/scripts/db.sh up M probe && <db-env> ./gradlew --no-daemon :perf:generateData -Psuite=baseline -Pdataset=ci-small`, danach `perf/scripts/db.sh down M probe && docker volume rm protrack-perf-probe`. Die Rate steht in der Zeile `generated ci-small: …`.
  2. Hochrechnung: 1 100 000 geteilt durch die Rate ergibt die Sekunden für `arch-1m`. Die Zeile `estimate: <sek> s from <rate> work items/s (ci-small)` ist die erste Zeile von `perf/results/$(date -u +%F)/logs/baseline-generate.txt` (`mkdir -p` für den Ordner). Liegt der Wert über 43 200 Sekunden, startet der Lauf nicht; der Befund geht mit Rate und Hochrechnung an den Auftraggeber.
  3. Erzeugen: `set -o pipefail; perf/scripts/db.sh up M baseline && <db-env> timeout 12h ./gradlew --no-daemon :perf:generateData -Psuite=baseline -Pdataset=arch-1m 2>&1 | tee -a perf/results/$(date -u +%F)/logs/baseline-generate.txt`. Erwartet am Ende die Zeile `generated arch-1m: 1100000 work items, 1000000 open, …`. Danach `perf/scripts/db.sh down M baseline`. Endet der Befehl mit Exit-Code 124, hat die Grenze gegriffen: Der Datenträger `protrack-perf-baseline` bleibt, niemand hilft nach, der Befund geht an den Auftraggeber.
- [ ] **Schritt 14: Basismessung ausführen.** Zwei Befehle nacheinander auf `testbox`, jeder in einem eigenen `tb-run`: `perf/scripts/measure.sh baseline S arch-1m`, danach `perf/scripts/measure.sh baseline M arch-1m`. Je Profil 3 Läufe kalt und 3 warm, je Lauf 300 Sekunden Messung, warm mit 120 Sekunden Vorlauf. Es entstehen 12 Dateien. Bricht ein Lauf ab, bleibt jede schon geschriebene Datei liegen; der fehlende Lauf wird mit `<db-env> ./gradlew --no-daemon :perf:measure …` einzeln nachgeholt. Keine Datei wird gelöscht oder bearbeitet.
- [ ] **Schritt 15: Ergebnisse zurückholen und Tests ausführen.** `rsync -a testbox:work/protrack/perf/results/ perf/results/`, dann `./gradlew :perf:test --tests "org.protrack.perf.BaselineCompletenessTest" --tests "org.protrack.perf.result.ResultFilesTest"`. Erwartet grün.
- [ ] **Schritt 16: Commit.** Zeile zum Ist-Aufwand eintragen. `git add perf/results/ perf/src/test/kotlin/org/protrack/perf/BaselineCompletenessTest.kt docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "perf(perf): lege Basismessung arch-1m auf S und M ab"`. Der Datenträger `protrack-perf-baseline` bleibt bis zum Abschluss von Aufgabe 17 bestehen.

### Aufgabe 15: ADR 0002 und `perf/budgets.json`; Einfrieren über Hash (S0-5)

Vorbedingung sind die Antworten des Auftraggebers zu E2, E3 und E4 (Kopf, Abschnitt „Entscheidungen des Auftraggebers vor Beginn"). Die Schritte 1 bis 11 dürfen ohne sie laufen; Schritt 12 nicht. Bei Antwort (c) zu E2 ruht die Aufgabe, bis die neue Konzeptfassung vorliegt.

**Dateien:**

- Anlegen: `docs/adr/0002-schwellen-und-lastbudgets.md`
- Anlegen: `perf/budgets.json`
- Anlegen: `perf/src/main/kotlin/org/protrack/perf/eval/Budgets.kt`, `BudgetCheck.kt`, `BudgetFreeze.kt`
- Test: `perf/src/test/kotlin/org/protrack/perf/eval/BudgetsTest.kt`, `BudgetCheckTest.kt`, `BudgetFreezeTest.kt`, `ThresholdHashesTest.kt`, `BudgetsFrozenTest.kt`
- Ändern: `docs/nachweise/stufe-0-ist-aufwand.md`

**Schnittstellen:**

- Verbraucht: `MeasurementResult`, `ResultJson`, `FileHash` (Aufgabe 11); die 12 Dateien der Basismessung (Aufgabe 14); ADR-Kopf, Form von `perf/budgets.json`, Absatz „Grenzen der Messung" und Zählregel zu Bedingung (3) aus dem Kopf; `docs/vorlagen/g1-bedingung-3.md` mit der Antwort zu E2 (Aufgabe 1).
- Liefert: `AdrHead`, `RunStamp` und `BudgetFreeze.violations` mit Signatur und den Regeln (a) bis (d) im Kopf, Abschnitt „Budgets". Nicht im Kopf stehen:

```kotlin
package org.protrack.perf.eval

data class OperationBudget(val p95Ms: Double, val p99Ms: Double)
data class GaugeBudget(val max: Double)
data class ProfileBudgets(val operations: Map<String, OperationBudget>, val gauges: Map<String, GaugeBudget>)
data class Budgets(val schemaVersion: Int, val adr: String, val decidedAt: java.time.LocalDate, val profiles: Map<String, ProfileBudgets>) {
    companion object {
        val OPERATIONS: Set<String>      // die 13 Operationen ohne gantt.initial_render, gantt.scroll_frame, gantt.drag_frame, gantt.drag_drop
        val GAUGES: Set<String>          // die 5 Messgrößen
        fun load(path: java.nio.file.Path): Budgets    // streng; IllegalArgumentException bei fehlendem oder überzähligem Eintrag
    }
}

enum class Verdict { HELD, VIOLATED, NOT_MEASURED }

data class BudgetLine(
    val profile: String, val name: String, val kind: String,     // kind: p95 | p99 | gauge
    val budget: Double, val measured: Double?, val verdict: Verdict, val source: List<String>,   // Dateinamen der gewerteten Läufe
)

object BudgetCheck {
    /** Wertet nur warme Läufe der genannten Suiten. measured = Maximum über die Läufe. errors > 0 ergibt VIOLATED. */
    fun check(budgets: Budgets, results: List<MeasurementResult>, suites: Set<String>, profile: String): List<BudgetLine>
}

/** Liest Status, Datum und „Geprüft von" aus dem Kopf eines ADR. IllegalArgumentException, wenn eine der drei Zeilen fehlt. */
fun readAdrHead(path: java.nio.file.Path): AdrHead                 // BudgetFreeze.kt

object ThresholdHashes {                                           // BudgetFreeze.kt
    const val BUDGETS_FILE = "perf/budgets.json"
    const val RULE_FILE = "perf/src/main/kotlin/org/protrack/perf/eval/RuntimeRule.kt"     // entsteht in Aufgabe 16
    const val ERROR_CASES_FILE = "perf/migration-error-cases.json"                          // entsteht in Aufgabe 16
    /** Hash-Schlüssel für `environment`: baseline und gantt leer; rechenkern budgetsSha256; runtime-a und runtime-b
     *  budgetsSha256 und ruleSha256 = FileHash.sha256(RULE_FILE, ERROR_CASES_FILE). NoSuchFileException, wenn eine Datei fehlt. */
    fun forSuite(suite: String, repoRoot: java.nio.file.Path): Map<String, String>
}
```

`BudgetFreeze` arbeitet ohne Git-Historie. Ein Prüfer fehlt nach Regel (a), wenn `reviewer` leer ist oder mit `(` beginnt (Vorlagentext). Jede Meldung ist ein englischer Satz mit Dateiname.

Vorschlag der Zahlen (Entscheidung dieses Plans; der Auftraggeber bestätigt sie mit E4 oder ändert sie mit einem Satz Begründung je Änderung). Die Zahlen sind Serverzeiten ohne Netz und Darstellung und folgen aus drei Bedienklassen: direkte Eingabe (Antwort unter 100 ms spürbar sofort), Wechsel einer Ansicht (unter 300 bis 500 ms flüssig), Hintergrundarbeit. Sie gelten für S und M gleich, weil die Bedienung auf beiden gleich annehmbar sein muss. Sie werden nicht aus der Basismessung abgeschrieben (Messregel 4).

| Operation | 95. Perzentil (ms) | 99. Perzentil (ms) | Bedienklasse |
|---|---|---|---|
| `workitem.get` | 50 | 150 | direkte Eingabe |
| `workitem.list` | 150 | 400 | Ansicht |
| `workitem.count` | 200 | 500 | Ansicht |
| `workitem.create` | 100 | 300 | direkte Eingabe |
| `workitem.update_title` | 75 | 200 | direkte Eingabe |
| `board.load` | 300 | 800 | Ansicht |
| `agile.rerank` | 75 | 200 | direkte Eingabe |
| `gantt.load` | 500 | 1 200 | Ansicht |
| `db.lock_wait` | 50 | 250 | Anteil an direkter Eingabe |
| `workflow.transition` | 100 | 300 | direkte Eingabe |
| `workflow.start` | 100 | 300 | direkte Eingabe |
| `workflow.migrate_batch` | 5 000 | 10 000 | Hintergrund, Stapel von 500 |
| `planning.recalculate` | 1 000 | 2 000 | synchrone Planänderung (6.2) |

| Messgröße | Höchstwert | Begründung |
|---|---|---|
| `engine.tables.rows` | 3 500 000 | drei Zeilen je offenem Ticket bei 1 Mio. (Instanz, Execution, Task) plus Reserve |
| `engine.tables.bytes` | 2 147 483 648 | 2 GiB; die Engine-Tabellen sollen in den Arbeitsspeicher der Stufe S passen |
| `engine.tables.dead_tuple_ratio` | 0,2 | Standardgrenze von Autovacuum; darüber wäre ein Wartungsschritt nötig |
| `db.total.bytes` | 21 474 836 480 | 20 GiB bei 1,1 Mio. Tickets |
| `outbox.backlog.max` | 1 000 | gemessen ab Stufe 1 |

Inhalt von ADR 0002. Abschnitt „Kontext": 5.5, 11.2, Messregeln 1 und 4. Abschnitt „Entscheidung": beide Tabellen und diese Punkte.

- Bedingung (1) aus 5.5: `workflow.transition` der Suite `runtime-a` hält das 95. Perzentil auf S und auf M.
- Bedingung (2) aus 5.5: `engine.tables.rows` und `engine.tables.bytes` der Suite `runtime-a` halten den Höchstwert auf S. „Ohne zusätzliche Wartungsschritte" heißt: PostgreSQL mit Standardwerten für Autovacuum, kein `VACUUM`, `REINDEX` oder Aufräumen von Hand während und zwischen den drei warmen Läufen auf S. Das ist erfüllt, wenn `engine.tables.dead_tuple_ratio` in jedem dieser Läufe den Höchstwert hält und `engine.tables.bytes` im dritten Lauf höchstens das 1,10-Fache des ersten beträgt.
- Bedingung (3) aus 5.5: die Zählregel wörtlich aus dem Kopf, Abschnitt „Workflow-Modell und Laufzeit", Punkt „Zählregel zu Bedingung (3)". Erfüllt, wenn A nicht mehr Fälle hat als B. Die Zuordnung steht in `perf/migration-error-cases.json`. Dazu wörtlich: „Diese Bedingung hängt nicht an einer Messung; die Messung von A findet trotzdem statt." Darunter die Zeile `Antwort des Auftraggebers zu E2: (a)` oder `Antwort des Auftraggebers zu E2: (b)` mit Datum und Name aus `docs/vorlagen/g1-bedingung-3.md`. Bei Antwort (b) nennt das ADR statt der Zählregel die Zählung nach Ergebnisarten aus der Vorlage.
- Wertungsregel: nur warme Läufe, Maximum über drei Läufe, `errors > 0` ist Verletzung. Für G3 entscheidet Profil S; M steht im Bericht. `planning.recalculate` wird für G3 am Netz des heißen Projekts geprüft (5 000 Aufgaben, 7 500 Abhängigkeiten). `db.total.bytes` zählt für G3 in der Suite `baseline` und in der Suite der gewählten Variante.
- Messweise von `db.lock_wait` (10 ms Abtastung, eine Stichprobe 0 ms bei keinem Fund).
- Lastform: 25 Benutzer auf S, 100 auf M, eine Operation je Sekunde und Benutzer, 80 Prozent im heißen Projekt, Mischung aus `LoadProfile`.
- Einfrieren: Jede Messdatei der Suiten `runtime-a`, `runtime-b` und `rechenkern` trägt den Hash von `perf/budgets.json`, jede der Suiten `runtime-a` und `runtime-b` zusätzlich den Hash über `RuntimeRule.kt` und `perf/migration-error-cases.json`. Wer Budget oder Regel nach einer Messung ändert, macht jede abhängige Messdatei ungültig. `BudgetsFrozenTest` prüft das.

Abschnitt „Belege": Tabelle aus `BudgetCheck` über die Basismessung (Schritt 13). Abschnitt „Folgen": der Absatz „Grenzen der Messung" wörtlich aus dem Kopf, Abschnitt „ADR"; die Datenträgerart stammt aus `ssh testbox lsblk -d -o NAME,ROTA,MODEL` und steht hinter `Datenträger:`.

- [ ] **Schritt 1: Fehlschlagende Tests für Form und Prüfung der Budgets schreiben.** `BudgetsTest.kt` (`path` ist `perf/budgets.json`):

| Test | Zusicherung |
|---|---|
| `operation and gauge names are those of the plan` | `Budgets.OPERATIONS` ist genau: `workitem.get`, `workitem.list`, `workitem.count`, `workitem.create`, `workitem.update_title`, `board.load`, `agile.rerank`, `gantt.load`, `db.lock_wait`, `workflow.transition`, `workflow.start`, `workflow.migrate_batch`, `planning.recalculate`. `Budgets.GAUGES` ist genau: `engine.tables.rows`, `engine.tables.bytes`, `engine.tables.dead_tuple_ratio`, `db.total.bytes`, `outbox.backlog.max` |
| `budgets file is complete for S and M and holds no placeholder` | `schemaVersion = 1`; `adr = "0002"`; Profile genau `S` und `M`; je Profil gleichen die Schlüssel `OPERATIONS` und `GAUGES`; je Operation `0 < p95Ms <= p99Ms`; je Messgröße `max > 0` |
| `missing entry, surplus entry and unknown field are rejected` | Kopie mit `"workitem.fetch"` statt des ersten `"workitem.get"`: `IllegalArgumentException`, Meldung enthält `workitem.get`; Kopie mit `"p90Ms"` statt des ersten `"p95Ms"`: Ausnahme |
| `baseline covers every kernel budget on S and M` | für `S` und `M`: `BudgetCheck.check(Budgets.load(path), <alle Dateien unter perf/results ohne Ordner mit FEHLVERSUCH.md (Nachtrag 2026-12-07)>, setOf("baseline"), profil)` gibt je Zeile `<profil> <name> <kind> budget=<…> measured=<…> <verdict>` aus; keine Zeile der acht Kernoperationen und von `db.lock_wait` ist `NOT_MEASURED`. Der Test verlangt nicht `HELD` |

`BudgetCheckTest.kt` mit diesen Hilfen:

```kotlin
private val budgets = Budgets(1, "0002", LocalDate.parse("2026-12-20"), listOf("S", "M").associateWith {
    ProfileBudgets(Budgets.OPERATIONS.associateWith { OperationBudget(100.0, 300.0) }, Budgets.GAUGES.associateWith { GaugeBudget(1000.0) })
})
private fun result(run: Int, p95: Double, p99: Double = 200.0, state: String = "warm", errors: Int = 0, suite: String = "baseline", profile: String = "S", gauge: Double = 10.0) =
    MeasurementResult(suite = suite, task = "S0-4", gitCommit = "0".repeat(40), startedAt = Instant.parse("2026-12-18T10:00:00Z"),
        durationSec = 300.0, hardwareProfile = profile, state = state, run = run, dataset = Dataset("arch-1m", 1, 1_000_000),
        environment = mapOf("host" to "h", "cpuLimit" to "c", "memoryLimit" to "m"),
        operations = listOf(OperationStats("workitem.get", "ms", 1000, errors, 1.0, 10.0, p95, p99, 400.0)),
        gauges = listOf(Gauge("db.total.bytes", "bytes", gauge)))
private fun check(vararg r: MeasurementResult) = BudgetCheck.check(budgets, r.toList(), setOf("baseline"), "S")
private fun line(lines: List<BudgetLine>, name: String, kind: String) = lines.single { it.name == name && it.kind == kind }
```

| Test | Zusicherung |
|---|---|
| `value at the budget holds, just above violates, the worst warm run counts` | Läufe 1 bis 3 mit p95 `80.0, 100.0, 90.0`: Zeile `workitem.get`/`p95` hat `measured = 100.0`, `HELD`. Mit `80.0, 100.1, 90.0`: `VIOLATED`, `source` ist genau `baseline-S-warm-1.json`, `baseline-S-warm-2.json`, `baseline-S-warm-3.json` |
| `p99 is checked on its own` | `result(1, 50.0, p99 = 301.0)`: `p95` ist `HELD`, `p99` ist `VIOLATED` |
| `cold runs, other profiles and other suites are ignored` | `result(1, 50.0)` neben `result(1, 999.0, state = "cold")`, `result(2, 999.0, profile = "M")`, `result(3, 999.0, suite = "runtime-a")`: `measured = 50.0`, `HELD` |
| `an error in any warm run violates the operation` | `result(1, 50.0)` und `result(2, 50.0, errors = 1)`: `p95` ist `VIOLATED` |
| `unmeasured operations and gauges are reported, not passed` | `result(1, 50.0)`: `workflow.transition`/`p95` hat `measured = null`, `NOT_MEASURED`; `outbox.backlog.max`/`gauge` ist `NOT_MEASURED`; `db.total.bytes`/`gauge` ist `HELD`; die Liste hat `13 * 2 + 5` Zeilen |
| `gauge above its maximum violates` | `result(1, 50.0, gauge = 1000.5)`: `db.total.bytes`/`gauge` ist `VIOLATED` |

- [ ] **Schritt 2: Tests ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.eval.BudgetsTest" --tests "org.protrack.perf.eval.BudgetCheckTest"`. Erwartet: Kompilierfehler `Unresolved reference 'Budgets'`.
- [ ] **Schritt 3: Kleinste Umsetzung, noch ohne Datei.** `Budgets.kt` und `BudgetCheck.kt`.
- [ ] **Schritt 4: Tests ausführen.** Derselbe Befehl. Erwartet: `BudgetCheckTest` grün; `BudgetsTest` rot mit `NoSuchFileException: …/perf/budgets.json` in drei Fällen. `BudgetsTest.kt` bleibt bis Schritt 15 außerhalb der Commits.
- [ ] **Schritt 5: Commit.** `git add perf/src/main/kotlin/org/protrack/perf/eval/Budgets.kt perf/src/main/kotlin/org/protrack/perf/eval/BudgetCheck.kt perf/src/test/kotlin/org/protrack/perf/eval/BudgetCheckTest.kt` und `git commit -m "feat(perf): prüfe Messwerte gegen Budgets nach fester Wertungsregel"`.

- [ ] **Schritt 6: Fehlschlagende Tests für das Einfrieren schreiben, vor ADR und Budgetdatei.** `BudgetFreezeTest.kt` (reine Regeln, sechs Fälle):

```kotlin
private val day = LocalDate.parse("2026-12-20")
private val B = "1".repeat(64); private val R = "2".repeat(64); private val OTHER = "3".repeat(64)
private val accepted = AdrHead("angenommen", day, "A. Prüfer")
private fun run(suite: String, at: String, budgets: String? = B, rule: String? = R) = RunStamp("$suite-S-warm-1.json", suite, Instant.parse(at), budgets, rule)
private fun check(adr: AdrHead = accepted, decidedAt: LocalDate = day, rule: String? = R, vararg runs: RunStamp) = BudgetFreeze.violations(adr, decidedAt, B, rule, runs.toList())
```

| Test | Zusicherung |
|---|---|
| `accepted ADR with runs under today's hashes is fine` | `check()` ist leer. Ebenso leer mit drei Läufen: `run("baseline", "2026-12-18T10:00:00Z", null, null)`, `run("runtime-a", "2026-12-20T00:00:00Z")`, `run("rechenkern", "2026-12-21T10:00:00Z", B, null)` |
| `ADR must be accepted and name a reviewer` | Status `vorgeschlagen`: eine Meldung enthält `Status`. `reviewer = ""` und `reviewer = "(Name des menschlichen Prüfers)"`: je eine Meldung enthält `Geprüft von` |
| `ADR date must equal decidedAt` | `accepted.copy(date = LocalDate.parse("2026-12-21"))`: eine Meldung enthält `decidedAt` |
| `a dependent run dated before decidedAt breaks` | `run("runtime-b", "2026-12-19T23:59:59Z")`: eine Meldung enthält `runtime-b-S-warm-1.json` und `before decidedAt`; dasselbe für `rechenkern` |
| `a run under another or no budgets hash breaks` | `run("runtime-a", "2026-12-20T12:00:00Z", budgets = OTHER)`: eine Meldung enthält `runtime-a-S-warm-1.json` und `budgetsSha256`; `run("rechenkern", "2026-12-20T12:00:00Z", budgets = null, rule = null)`: eine Meldung enthält `budgetsSha256` |
| `the rule hash binds runtime runs only` | `run("runtime-a", "2026-12-20T12:00:00Z", rule = OTHER)` und `run("runtime-b", "2026-12-20T12:00:00Z", rule = null)`: je eine Meldung enthält `ruleSha256`. `check(rule = null, runs = run("runtime-a", "2026-12-20T12:00:00Z"))`: eine Meldung enthält `RuntimeRule`. `check(rule = null, runs = run("rechenkern", "2026-12-20T12:00:00Z", B, null))` ist leer |

`ThresholdHashesTest.kt` legt in einem `@TempDir` die drei Dateien aus `ThresholdHashes` mit beliebigem Inhalt an:

| Test | Zusicherung |
|---|---|
| `baseline and gantt carry no hash` | `forSuite("baseline", repo)` und `forSuite("gantt", repo)` sind leer |
| `rechenkern carries the budgets hash only` | genau `budgetsSha256 = FileHash.sha256(<budgets>)` |
| `runtime suites carry budgets and rule hash, rule file first` | für `runtime-a` und `runtime-b`: `budgetsSha256` wie oben; `ruleSha256 = FileHash.sha256(<RuntimeRule.kt>, <migration-error-cases.json>)` und ungleich dem Hash in umgekehrter Reihenfolge |
| `a missing rule file stops a runtime suite` | ohne `migration-error-cases.json`: `forSuite("runtime-a", repo)` wirft `java.nio.file.NoSuchFileException`; `forSuite("rechenkern", repo)` wirft nicht |

`BudgetsFrozenTest.kt` (liest das Repository):

```kotlin
class BudgetsFrozenTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))
    private val adrFile = repo.resolve("docs/adr/0002-schwellen-und-lastbudgets.md")

    @Test
    fun `budgets and rule are frozen by hash for every dependent run`() {
        val adr = readAdrHead(adrFile)
        val budgets = repo.resolve(ThresholdHashes.BUDGETS_FILE)
        val rule = listOf(ThresholdHashes.RULE_FILE, ThresholdHashes.ERROR_CASES_FILE).map(repo::resolve)
        val runs = Files.walk(repo.resolve("perf/results")).filter { it.toString().endsWith(".json") }.map { f ->
            ResultJson.read(f).let { RunStamp(f.fileName.toString(), it.suite, it.startedAt, it.environment["budgetsSha256"], it.environment["ruleSha256"]) } }.toList()
        assertThat(BudgetFreeze.violations(adr, Budgets.load(budgets).decidedAt, FileHash.sha256(budgets),
            if (rule.all(Files::exists)) FileHash.sha256(*rule.toTypedArray()) else null, runs)).isEmpty()
    }

    @Test
    fun `ADR 0002 carries the counting rule, the answer to E2 and the limits of the measurement`() {
        assertThat(Files.readString(adrFile)).contains("Bedingung (3)",
            "Diese Bedingung hängt nicht an einer Messung; die Messung von A findet trotzdem statt",
            "Alle Messungen stammen von einem einzigen Rechner", "Datenträger:")
            .containsPattern("Antwort des Auftraggebers zu E2: \\((a|b)\\)")
    }
}
```

- [ ] **Schritt 7: Tests ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.eval.BudgetFreezeTest" --tests "org.protrack.perf.eval.ThresholdHashesTest" --tests "org.protrack.perf.eval.BudgetsFrozenTest"`. Erwartet: Kompilierfehler `Unresolved reference 'BudgetFreeze'`.
- [ ] **Schritt 8: Kleinste Umsetzung.** `BudgetFreeze.kt` mit `AdrHead`, `RunStamp`, `BudgetFreeze`, `readAdrHead` und `ThresholdHashes`. Kein Aufruf von `git`.
- [ ] **Schritt 9: Tests ausführen.** Derselbe Befehl. Erwartet: `BudgetFreezeTest` und `ThresholdHashesTest` grün; `BudgetsFrozenTest` rot mit `NoSuchFileException: …/0002-schwellen-und-lastbudgets.md`. `BudgetsFrozenTest.kt` bleibt bis Schritt 15 außerhalb der Commits.
- [ ] **Schritt 10: Commit.** `git add perf/src/main/kotlin/org/protrack/perf/eval/BudgetFreeze.kt perf/src/test/kotlin/org/protrack/perf/eval/BudgetFreezeTest.kt perf/src/test/kotlin/org/protrack/perf/eval/ThresholdHashesTest.kt` und `git commit -m "feat(perf): binde Messdateien über Hashes an Budgets und Regel"`.

- [ ] **Schritt 11: ADR 0002 und `perf/budgets.json` als Vorschlag schreiben.** ADR mit dem Kopf aus dem Kopf-Abschnitt „ADR", `Aufgabe: S0-5`, `Status: vorgeschlagen`, `Datum:` der Tag des Schreibens, Inhalt wie oben, noch ohne Antwortzeile zu E2. `perf/budgets.json` in der Form des Kopfes mit `"adr": "0002"`, `"decidedAt"` gleich dem Datum des ADR und allen 13 Operationen und 5 Messgrößen in `S` und `M`. Tests: `BudgetsTest` ist grün. `BudgetsFrozenTest` ist rot, im ersten Fall mit einer Meldung, die `Status` enthält, im zweiten mit der fehlenden Antwortzeile.
- [ ] **Schritt 12: Annahme durch den Auftraggeber.** ADR 0002 nimmt der Auftraggeber an oder die Person, die er in E1 dafür benannt hat; ein KI-Agent nimmt es nicht an. Ohne seine Antworten zu E2, E3 und E4 wird es nicht angenommen. Er liest die Zahlen und ändert sie bei Bedarf im ADR und in `perf/budgets.json` gleich. Die Antwort zu E2 wird als Zeile `Antwort des Auftraggebers zu E2: (…)` ins ADR übernommen. Er trägt seinen Namen bei „Geprüft von" ein und setzt den Status auf `angenommen`. `Datum` und `decidedAt` werden auf den Tag der Annahme gesetzt. Bei Antwort (c) endet die Arbeit hier, bis die neue Konzeptfassung vorliegt.
- [ ] **Schritt 13: Basismessung gegen die Budgets stellen.** Die Ausgabe des Tests `baseline covers every kernel budget on S and M` kommt wörtlich in den Abschnitt „Belege". Steht dort `VIOLATED`, bleibt das Budget unverändert; der Befund steht unter „Folgen" als offener Punkt für G3 (Messregel 4).
- [ ] **Schritt 14: Tests ausführen.** `./gradlew :perf:test`, erwartet grün, darunter `BudgetsTest` und beide Fälle von `BudgetsFrozenTest`.
- [ ] **Schritt 15: Commit.** Zeile zum Ist-Aufwand eintragen. `git add docs/adr/0002-schwellen-und-lastbudgets.md perf/budgets.json perf/src/test/kotlin/org/protrack/perf/eval/BudgetsTest.kt perf/src/test/kotlin/org/protrack/perf/eval/BudgetsFrozenTest.kt docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "docs(adr): schreibe Schwellen zu 5.5 und Lastbudgets als ADR 0002 fest"`.

### Aufgabe 16: Vergleichsmessung A gegen B bei 1 Mio. offenen Tickets (S0-6b)

Die Vergleichsmessung läuft in jedem Fall vollständig für A und B (24 Dateien, Roadmap S0-6b), gleich wie Bedingung (3) steht.

**Dateien:**

- Anlegen: `perf/src/main/kotlin/org/protrack/perf/data/PerfWorkflowModels.kt`, `RuntimeOpenWorkflowWriter.kt`
- Anlegen: `perf/src/main/kotlin/org/protrack/perf/load/WorkflowOperations.kt`, `MigrationBatchRunner.kt`
- Anlegen: `perf/src/main/kotlin/org/protrack/perf/RuntimeRun.kt`
- Ändern: `perf/src/main/kotlin/org/protrack/perf/load/LoadProfile.kt` (`RUNTIME_MIX`, `S_RUNTIME`, `M_RUNTIME`)
- Ändern: `perf/src/main/kotlin/org/protrack/perf/load/KernelOperations.kt` (`create` mit `withWorkflowRow`)
- Ändern: `perf/src/test/kotlin/org/protrack/perf/testsupport/PerfPostgres.kt` (`emptyDatabase`)
- Ändern: `perf/src/main/kotlin/org/protrack/perf/PerfMain.kt` (Suiten `runtime-a`, `runtime-b`, `MeasureGuard`, `PerfContext`)
- Ändern: `perf/src/test/kotlin/org/protrack/perf/PerfMainTest.kt` (der Fall `comparison suites are refused …` entfällt)
- Anlegen: `perf/src/main/kotlin/org/protrack/perf/eval/MigrationErrorCases.kt`, `RuntimeRule.kt`
- Anlegen: `perf/migration-error-cases.json`
- Anlegen: `perf/results/<jjjj-mm-tt>/runtime-{a,b}-{S,M}-{cold,warm}-{1,2,3}.json` (24 Dateien, vom Messlauf)
- Anlegen: `perf/results/<jjjj-mm-tt>/logs/runtime-{a,b}-generate.txt`, `…/logs/runtime-{a,b}-measure-{S,M}.txt`
- Test: `perf/src/test/kotlin/org/protrack/perf/data/PerfWorkflowModelsTest.kt` (`@Tag("integration")`)
- Test: `perf/src/test/kotlin/org/protrack/perf/MeasureGuardTest.kt`, `ComparisonCompletenessTest.kt`
- Test: `perf/src/test/kotlin/org/protrack/perf/RuntimeSmokeTest.kt` (`@Tag("integration")`)
- Test: `perf/src/test/kotlin/org/protrack/perf/eval/RuntimeRuleTest.kt`, `MigrationErrorCaseListTest.kt`
- Ändern: `docs/nachweise/stufe-0-ist-aufwand.md`

**Schnittstellen:**

- Verbraucht: Typen und Schnittstellen aus dem Kopf, Abschnitt „Workflow-Modell und Laufzeit" (Aufgaben 18 bis 24), darunter `WorkflowMigrationJob.run(fromVersionId, target, statusMapping, batchSize)` ohne Probelauf; Eigenschaft `protrack.workflow.runtime`; `ConditionContext` (Aufgabe 26); `Budgets`, `BudgetCheck`, `Verdict`, `readAdrHead`, `ThresholdHashes` (Aufgabe 15); die Testdatei `app/src/test/kotlin/org/protrack/workflow/MigrationErrorCasesTest.kt` (Aufgabe 23); angenommenes ADR 0002 mit der Antwort zu E2; alles aus den Aufgaben 11 bis 14.
- Liefert (nicht im Kopf):

```kotlin
package org.protrack.perf.data

object PerfWorkflowModels {
    /** Liest die IDs von Definition, Version und Status aus der Datenbank, damit Modell und Zeilen übereinstimmen. */
    fun simple(jdbc: JdbcClient): WorkflowModel                         // perf_simple, Version 1
    fun migration(jdbc: JdbcClient, group: Int, version: Int): WorkflowModel   // perf_mig_NN, Version 1 oder 2
}

/** Liefert die Modelle über PerfWorkflowModels und meldet jedes beim ersten Zugriff mit registry.register(model, "") an. */
class RegisteredPerfModels(jdbc: JdbcClient, registry: WorkflowModelRegistry) {
    fun simple(): WorkflowModel
    fun migration(group: Int, version: Int): WorkflowModel
    fun registerAll(groups: Int)        // simple und je Gruppe Version 1 und 2
}

/** Ruft je offenem Ticket WorkflowRuntime.start, in Stapeln von 500 je Transaktion auf 4 Threads. */
class RuntimeOpenWorkflowWriter(runtime: WorkflowRuntime, models: RegisteredPerfModels, tx: TransactionTemplate) : OpenWorkflowWriter
```

```kotlin
package org.protrack.perf.load

class WorkflowOperations(runtime: WorkflowRuntime, model: WorkflowModel, kernel: KernelOperations, workload: Workload) {
    fun all(): List<Operation>          // "workflow.transition", "workflow.start"
}

class MigrationBatchRunner(job: WorkflowMigrationJob, jdbc: JdbcClient, groups: Int, intervalMs: Long = 7_000) : AutoCloseable {
    fun start()                         // ein Thread; je Intervall eine Gruppe auf die jeweils andere Version
    fun stats(): OperationStats         // Name "workflow.migrate_batch"
}
```

```kotlin
package org.protrack.perf

class RuntimeRun(dataSource: DataSource, runtime: WorkflowRuntime, job: WorkflowMigrationJob, registry: WorkflowModelRegistry, tx: TransactionTemplate, queries: WorkItemQueries,
                 dataset: DatasetProfile, load: LoadProfile, migrationIntervalMs: Long = 7_000) {
    /** Suite folgt aus runtime.variant: A_ALWAYS_ENGINE -> "runtime-a", B_ENGINE_ON_DEMAND -> "runtime-b"; task = "S0-6b". */
    fun execute(state: String, run: Int, generate: Boolean, resultsRoot: Path, environment: Map<String, String>): Path
}

object MeasureGuard {
    /** Wirft IllegalStateException, wenn ADR 0002 nicht angenommen ist oder der Arbeitsbaum außerhalb von perf/results Änderungen trägt. */
    fun requireFrozenBudgets(repoRoot: Path)
}

/** Start des Spring-Kontexts für Messprogramm und Tests. dataSource = null: Datenbank aus PROTRACK_DB_*. */
class PerfContext private constructor() : AutoCloseable {
    val dataSource: DataSource; val runtime: WorkflowRuntime; val migrationJob: WorkflowMigrationJob
    val registry: WorkflowModelRegistry; val tx: TransactionTemplate; val queries: WorkItemQueries
    companion object { fun start(dataSource: DataSource?, vararg properties: String): PerfContext }
}
```

```kotlin
package org.protrack.perf.eval

/** Zählung zu Bedingung (3) aus 5.5 nach der Zählregel im Kopf: Ein Fehlerfall ist ein unterscheidbarer Auslöser, der den
 *  Migrationsauftrag für ein Ticket scheitern oder blockieren lässt, belegt durch eine Testmethode in MigrationErrorCasesTest;
 *  Ausgangs- und Zielversion haben weder Timer noch asynchrone Aktion. Zwei Methoden mit demselben Auslöser sind ein Fall.
 *  Eine zusätzliche Zusicherung zu einem gemeinsamen Auslöser ist kein eigener Fall (sie steht in notCounted).
 *  counting = "tests": a und b nennen Testnamen (Antwort (a) zu E2). counting = "outcomes": a und b nennen Ergebnisarten (Antwort (b)). */
data class MigrationErrorCases(val a: List<String>, val b: List<String>, val counting: String = "tests", val notCounted: List<String> = emptyList()) {
    companion object { fun load(path: Path): MigrationErrorCases }
}

data class ConditionResult(val verdict: Verdict, val lines: List<BudgetLine>, val note: String)
data class RuntimeDecision(val condition1: ConditionResult, val condition2: ConditionResult, val condition3: ConditionResult, val variant: RuntimeVariant)

object RuntimeRule {
    /** A gilt nur, wenn alle drei Bedingungen HELD sind. IllegalStateException, wenn (1) oder (2) NOT_MEASURED ist, auch wenn (3) verletzt ist. */
    fun decide(budgets: Budgets, results: List<MeasurementResult>, errorCases: MigrationErrorCases): RuntimeDecision
}
```

Festlegungen (Entscheidungen dieses Plans):

- **Modell `perf_simple`:** Status `open` (OPEN), `in_progress` (IN_PROGRESS), `in_review` (IN_PROGRESS), `done` (DONE, End-Status); `initial = open`. Transitionen ohne Bedingung und ohne Timer: `start_work` (`open` → `in_progress`), `back_to_open` (`in_progress` → `open`), `request_review` (`in_progress` → `in_review`), `rework` (`in_review` → `in_progress`), `finish` (`in_review` → `done`). Version 2 der Migrationsgruppen hat zusätzlich den Status `blocked` (IN_PROGRESS) mit `block` (`in_progress` → `blocked`) und `unblock` (`blocked` → `in_progress`).
- **Datensatz:** je Variante ein eigener Datenträger `protrack-perf-runtime-a` und `protrack-perf-runtime-b` mit `arch-1m`. Der Generator läuft mit `CopyDataGenerator(RuntimeOpenWorkflowWriter(...))`: Alle offenen Tickets starten über `WorkflowRuntime.start` im Status `open`; geschlossene schreibt der Generator direkt. Kein Schreibzugriff auf `act_*` oder `flw_*`.
- **Mischung `RUNTIME_MIX`:** `workflow.transition` 40, `workflow.start` 5, `workitem.get` 20, `workitem.list` 10, `board.load` 10, `workitem.update_title` 10, `agile.rerank` 5. `S_RUNTIME` und `M_RUNTIME` gleichen `S` und `M` bis auf die Mischung.
- **`workflow.transition`:** außerhalb der Zeitmessung `runtime.state(id)` lesen und aus `model.transitionsFrom(state.status.key)` eine Transition ziehen; `finish` wird nur in einem von 25 Fällen gewählt, in denen es zur Wahl steht. Gemessen wird allein `runtime.fire(id, key, state.revision, context)`. `RevisionConflictException` und `TransitionNotAllowedException` mit `NOT_FROM_CURRENT_STATUS` zählen als Stichprobe, nicht als Fehler (zwei Benutzer am selben Ticket); jede andere Ausnahme ist ein Fehler.
- **`workflow.start`:** `kernel.create(user, withWorkflowRow = false)` außerhalb der Zeitmessung; gemessen wird `runtime.start(id, model)`. `KernelOperations.create` erhält dafür den Parameter `withWorkflowRow: Boolean = true`.
- **`ConditionContext`:** kleine Klasse `NoConditionContext` in `WorkflowOperations.kt`: `field` liefert `null`, `hasRole` liefert `false`, `now = Instant.now()`, `zone = ZoneOffset.UTC`.
- **`workflow.migrate_batch`:** Je Messlauf migriert ein eigener Thread alle 7 Sekunden eine der 40 Migrationsgruppen (500 Tickets) auf die jeweils andere Version: `job.run(fromVersionId, target, statusMapping, batchSize = 500)`. Von Version 2 nach Version 1 ist `statusMapping = mapOf(StatusKey("blocked") to StatusKey("in_progress"))`, sonst leer; beide Versionen haben keinen Timer. Die Dauer eines Aufrufs ist eine Stichprobe. Ein Bericht mit `failed` oder `blocked` ungleich leer oder `total != 500` zählt als Fehler. In 300 Sekunden entstehen 40 Stichproben; das 99. Perzentil ist dann der größte Wert. Das steht in ADR 0003 als Einschränkung.
- **Messgrößen** wie in der Basismessung, gelesen am Ende jedes Laufs.
- **Sperre und Hashes:** `PerfMain.run` ruft bei `Generate` und `Measure` der Suiten `runtime-a` und `runtime-b` als Erstes `MeasureGuard.requireFrozenBudgets(repoRoot)`, danach `ThresholdHashes.forSuite(suite, repoRoot)`, beides vor der JVM-Prüfung und vor dem Start des Kontexts. Die Sperre prüft nur zwei Dinge: `readAdrHead` von ADR 0002 hat den Status `angenommen`, und `git status --porcelain -- . ":(exclude)perf/results"` ist leer. Der Ordner `perf/results` ist ausgenommen, weil dort während einer Messreihe Messdateien und Protokolle entstehen. Fehlt `RuntimeRule.kt` oder `perf/migration-error-cases.json`, scheitert der Lauf an `ThresholdHashes`. Bei `Measure` gehen die beiden Hashes zusätzlich zu `profile.environment(…)` in `environment`; ohne sie schreibt `ResultWriter` keine Datei dieser Suiten.
- **`PerfContext.start`:** übergibt jede Eigenschaft als Kommandozeilenargument `--<name>=<wert>` an `SpringApplicationBuilder(ProTrackApplication::class.java).run(…)`. Eine übergebene `DataSource` meldet ein `ApplicationContextInitializer` als Bean an (`registerBean(DataSource::class.java) { dataSource }`), sodass Spring Boot keine eigene anlegt. `PerfMain` übergibt `null` und `protrack.workflow.runtime=a` oder `b` nach der Suite, prüft nach dem Start `runtime.variant` gegen die Suite und bricht bei Abweichung ab.
- **Registry:** Die Laufzeit kennt nur Modelle, die in diesem Prozess registriert wurden. `RuntimeRun.execute` baut `RegisteredPerfModels(jdbc, registry)`, reicht es an `RuntimeOpenWorkflowWriter`, `WorkflowOperations` und `MigrationBatchRunner` weiter und ruft bei `generate = false` zu Beginn `registerAll(<Zahl der Migrationsgruppen des Datensatzes>)`. Der Generator schreibt Definitionen, Versionen und Status weiter selbst per `COPY`; `register` ändert diese Zeilen nicht. Variante A deployt das BPMN aus dem Modell und liest `bpmn_xml` nicht (Aufgabe 21).
- **Ausgabe der Erzeugung:** `Generate` einer Vergleichssuite gibt dieselbe Zeile `generated <dataset>: … work items/s` aus wie in Aufgabe 14.
- **Regel aus 5.5 in ausführbarer Form (`RuntimeRule`), wörtlich aus ADR 0002:**
  - **Bedingung (1):** `BudgetCheck.check(budgets, results, setOf("runtime-a"), profil)` für `S` und `M`; die Zeile `workflow.transition` mit `kind = "p95"` ist in beiden `HELD`.
  - **Bedingung (2):** Auf `S` sind die Zeilen `engine.tables.rows`, `engine.tables.bytes` und `engine.tables.dead_tuple_ratio` der Suite `runtime-a` `HELD`, und `engine.tables.bytes` des warmen Laufs 3 ist höchstens das 1,10-Fache des warmen Laufs 1.
  - **Bedingung (3):** `errorCases.a.size <= errorCases.b.size`; `note` lautet `A = <n>, B = <m>`. Die Regel ist bei Antwort (a) und (b) zu E2 dieselbe.

- [ ] **Schritt 1: Fehlschlagende Tests für Modell und Sperre schreiben.** `PerfWorkflowModelsTest.kt` (Datenbank `models` mit `ci-small`):

```kotlin
@Tag("integration")
class PerfWorkflowModelsTest {
    @Test
    fun `simple model mirrors the generated rows and needs no engine`() {
        val m = PerfWorkflowModels.simple(jdbc)
        assertThat(m.initial).isEqualTo(StatusKey("open"))
        assertThat(m.statuses.map { it.key.value to it.isEnd }).containsExactly("open" to false, "in_progress" to false, "in_review" to false, "done" to true)
        assertThat(m.transitions.map { Triple(it.key.value, it.from.value, it.to.value) }).containsExactlyInAnyOrder(
            Triple("start_work", "open", "in_progress"), Triple("back_to_open", "in_progress", "open"),
            Triple("request_review", "in_progress", "in_review"), Triple("rework", "in_review", "in_progress"), Triple("finish", "in_review", "done"))
        assertThat(m.needsEngine).isFalse()
        assertThat(m.transitions).allMatch { it.condition == null && it.timerAfter == null }
        val ids = jdbc.sql("SELECT s.id FROM workflow_status s JOIN workflow_definition d ON d.id = s.definition_id WHERE d.key = 'perf_simple'").query(UUID::class.java).list()
        assertThat(m.statuses.map { it.id }).containsExactlyInAnyOrderElementsOf(ids)
    }

    @Test
    fun `migration version 2 adds blocked and keeps the status ids of version 1`() {
        val v1 = PerfWorkflowModels.migration(jdbc, 1, 1); val v2 = PerfWorkflowModels.migration(jdbc, 1, 2)
        assertThat(v2.definitionId).isEqualTo(v1.definitionId)
        assertThat(v2.definitionVersionId).isNotEqualTo(v1.definitionVersionId)
        assertThat(v2.statuses.map { it.key.value }).containsExactlyInAnyOrder("open", "in_progress", "in_review", "done", "blocked")
        assertThat(v2.statuses.filter { it.key.value != "blocked" }).containsExactlyInAnyOrderElementsOf(v1.statuses)
    }
}
```

`MeasureGuardTest.kt`. Die private Hilfe `fixture(repo, status)` legt in einem `@TempDir` ein Wegwerf-Repository an (`git init -b main`, ADR 0002 mit dem Status, `perf/budgets.json`, `git add`, `git -c user.name=t -c user.email=t@example.invalid commit`).

| Test | Zusicherung |
|---|---|
| `comparison is refused while ADR 0002 is not accepted` | Status `vorgeschlagen`: `requireFrozenBudgets(repo)` wirft `IllegalStateException`, Meldung enthält `Status` |
| `comparison is refused while the working tree carries changes` | Status `angenommen`, danach `perf/budgets.json` geändert und nicht committet: `IllegalStateException`, Meldung enthält `working tree` |
| `files under perf/results do not count as changes` | Status `angenommen`, dazu eine nicht eingecheckte Datei `perf/results/2026-12-21/logs/x.txt`: keine Ausnahme |
| `comparison is allowed once ADR 0002 is accepted and everything is committed` | Status `angenommen`, nichts geändert: keine Ausnahme |
| `PerfMain refuses generate and measure of a comparison suite before anything else` | Status `vorgeschlagen`: `PerfMain.run` mit `measure --suite=runtime-a --dataset=ci-small --profile=S --state=cold --run=1` und mit `generate --suite=runtime-b --dataset=ci-small` wirft `IllegalStateException`, Meldung enthält `Status`. Kein Spring-Kontext, keine Datenbank, keine JVM-Prüfung |

- [ ] **Schritt 2: Tests ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.MeasureGuardTest"` und `./gradlew :perf:integrationTest --tests "org.protrack.perf.data.PerfWorkflowModelsTest"`. Erwartet: Kompilierfehler `Unresolved reference 'MeasureGuard'` und `Unresolved reference 'PerfWorkflowModels'`.
- [ ] **Schritt 3: Kleinste Umsetzung.** `PerfWorkflowModels.kt` (mit `RegisteredPerfModels`); `MeasureGuard` in `PerfMain.kt` und sein Aufruf in `PerfMain.run`. Die Ablehnung aus Aufgabe 14 entfällt samt ihrem Fall in `PerfMainTest`. Bis Schritt 8 endet `PerfMain.run` für die beiden Suiten nach bestandener Sperre mit `IllegalStateException("suite <suite> is not wired yet")`.
- [ ] **Schritt 4: Tests ausführen.** Dieselben Befehle und `--tests "org.protrack.perf.PerfMainTest"`, erwartet grün.
- [ ] **Schritt 5: Commit.** `git add perf/src/main/kotlin/org/protrack/perf/data/PerfWorkflowModels.kt perf/src/main/kotlin/org/protrack/perf/PerfMain.kt perf/src/test/kotlin/org/protrack/perf/data/PerfWorkflowModelsTest.kt perf/src/test/kotlin/org/protrack/perf/MeasureGuardTest.kt perf/src/test/kotlin/org/protrack/perf/PerfMainTest.kt` und `git commit -m "feat(perf): sperre die Vergleichsmessung bis ADR 0002 angenommen ist"`.

- [ ] **Schritt 6: Fehlschlagenden Rauchtest für beide Varianten schreiben.** `RuntimeSmokeTest.kt` startet den Spring-Kontext gegen `PerfPostgres.emptyDatabase(name)` (Datenbank ohne Flyway-Lauf; Flyway und Engine-Schema legt der Kontext an), einmal je Variante:

```kotlin
@Tag("integration")
class RuntimeSmokeTest {
    @TempDir lateinit var out: Path
    private val env = mapOf("host" to "t", "cpuLimit" to "none", "memoryLimit" to "none", "budgetsSha256" to "1".repeat(64), "ruleSha256" to "2".repeat(64))

    @ParameterizedTest
    @CsvSource("a, runtime-a, A_ALWAYS_ENGINE", "b, runtime-b, B_ENGINE_ON_DEMAND")
    fun `ci-small runs the comparison chain`(property: String, suite: String, variant: RuntimeVariant) {
        PerfContext.start(PerfPostgres.emptyDatabase("smoke_$property"), "protrack.workflow.runtime=$property").use { ctx ->
            assertThat(ctx.runtime.variant).isEqualTo(variant)
            val load = LoadProfile("S", 4, 0.8, 20, 1, 5, LoadProfile.RUNTIME_MIX)
            val path = RuntimeRun(ctx.dataSource, ctx.runtime, ctx.migrationJob, ctx.registry, ctx.tx, ctx.queries, DatasetProfile.CI_SMALL, load, migrationIntervalMs = 1_000)
                .execute("cold", 1, generate = true, resultsRoot = out, environment = env)
            val r = ResultJson.read(path)
            assertThat(r.suite).isEqualTo(suite); assertThat(r.task).isEqualTo("S0-6b")
            assertThat(r.operations.map { it.name }).contains("workflow.transition", "workflow.start", "workflow.migrate_batch", "db.lock_wait")
            assertThat(r.operations.sumOf { it.errors }).isEqualTo(0)
            val engineRows = r.gauges.single { it.name == "engine.tables.rows" }.value
            if (variant == RuntimeVariant.A_ALWAYS_ENGINE) assertThat(engineRows).isGreaterThanOrEqualTo(10_000.0)
            else assertThat(engineRows).isLessThan(1_000.0)

            val jdbc = JdbcClient.create(ctx.dataSource)
            // Status-Invariante nach dem Lauf: Tabelle und Laufzeit stimmen für eine Stichprobe überein
            jdbc.sql("SELECT work_item_id FROM v_workflow_item_v1 WHERE status_category <> 'done' ORDER BY work_item_id LIMIT 200").query(UUID::class.java).list().forEach { id ->
                val key = jdbc.sql("SELECT status_key FROM v_workflow_item_v1 WHERE work_item_id = ?").param(id).query(String::class.java).single()
                assertThat(ctx.runtime.state(id)!!.status.key.value).isEqualTo(key)
            }
            // 3.3: keine Transition und keine Migration schreibt eine Planzeile (neue Tickets beginnen mit Revision 1)
            assertThat(jdbc.sql("SELECT count(*) FROM work_item_schedule WHERE revision > 1").query(Long::class.java).single()).isEqualTo(0)
            // Migrationsgruppen: jede Gruppe steht geschlossen auf genau einer Version
            assertThat(jdbc.sql("""SELECT count(*) FROM (SELECT d.key FROM work_item_workflow ww
                JOIN workflow_definition_version v ON v.id = ww.definition_version_id JOIN workflow_definition d ON d.id = v.definition_id
                WHERE d.key LIKE 'perf_mig_%' GROUP BY d.key HAVING count(DISTINCT v.version) > 1) x""").query(Long::class.java).single()).isEqualTo(0)
        }
    }
}
```

Der Test belegt zugleich drei Dinge: Die Eigenschaft `protrack.workflow.runtime=a` überstimmt den Standard aus `application.yaml`. Die Laufzeit kennt die Modelle des Generators; ohne Registrierung scheitert schon `start` mit `IllegalStateException`. Und der Writer sieht die committeten Zeilen des Generators (Aufgabe 12).

- [ ] **Schritt 7: Test ausführen.** `./gradlew :perf:integrationTest --tests "org.protrack.perf.RuntimeSmokeTest"`. Erwartet: Kompilierfehler `Unresolved reference 'RuntimeRun'`.
- [ ] **Schritt 8: Kleinste Umsetzung.** `RuntimeOpenWorkflowWriter.kt`, `WorkflowOperations.kt`, `MigrationBatchRunner.kt`, `RuntimeRun.kt`, `RUNTIME_MIX` in `LoadProfile.kt`, Parameter `withWorkflowRow` in `KernelOperations.create`, `PerfPostgres.emptyDatabase`, `PerfContext`, Suiten `runtime-a` und `runtime-b` in `PerfMain` nach den Festlegungen.
- [ ] **Schritt 9: Tests ausführen.** Derselbe Befehl, erwartet grün. Dazu `./gradlew :perf:test`, erwartet grün.
- [ ] **Schritt 10: Commit.** `git add perf/src/main/kotlin/org/protrack/perf/ perf/src/test/kotlin/org/protrack/perf/RuntimeSmokeTest.kt perf/src/test/kotlin/org/protrack/perf/testsupport/PerfPostgres.kt` und `git commit -m "feat(perf): messe Transitionen, Engine-Tabellen und Migrationsstapel je Variante"`.

- [ ] **Schritt 11: Fehlschlagenden Test für die Regel schreiben.** `RuntimeRuleTest.kt`. Die Testhilfe `runs(suite, profile, transitionP95, rows, bytes, deadRatio)` baut je drei warme Läufe mit `workflow.transition` und den drei Engine-Messgrößen; `bytes` ist eine Liste mit drei Werten für Lauf 1 bis 3.

```kotlin
private val budgets = Budgets(1, "0002", LocalDate.parse("2026-12-20"), listOf("S", "M").associateWith {
    ProfileBudgets(Budgets.OPERATIONS.associateWith { OperationBudget(100.0, 300.0) },
        mapOf("engine.tables.rows" to GaugeBudget(3_500_000.0), "engine.tables.bytes" to GaugeBudget(2_147_483_648.0),
            "engine.tables.dead_tuple_ratio" to GaugeBudget(0.2), "db.total.bytes" to GaugeBudget(21_474_836_480.0), "outbox.backlog.max" to GaugeBudget(1000.0)))
})
private val equalCases = MigrationErrorCases(a = listOf("x", "y"), b = listOf("x", "y"))
private val oneMoreInA = MigrationErrorCases(a = listOf("x", "y", "z"), b = listOf("x", "y"))
private fun good(p95S: Double = 100.0, p95M: Double = 100.0, rows: Double = 3_000_000.0,
                 bytes: List<Double> = listOf(1.0e9, 1.05e9, 1.10e9), dead: Double = 0.2) =
    runs("runtime-a", "S", p95S, rows, bytes, dead) + runs("runtime-a", "M", p95M, rows, bytes, dead) +
    runs("runtime-b", "S", 50.0, 0.0, listOf(0.0, 0.0, 0.0), 0.0) + runs("runtime-b", "M", 50.0, 0.0, listOf(0.0, 0.0, 0.0), 0.0)
private val withoutA = good().filter { it.suite != "runtime-a" }
```

| Test | Eingabe für `RuntimeRule.decide(budgets, …)` | Zusicherung |
|---|---|---|
| `A holds when all three conditions hold at their limits` | `good()`, `equalCases` | alle drei Urteile `HELD`; Variante `A_ALWAYS_ENGINE`; `condition3.note` ist `A = 2, B = 2` |
| `transition p95 above budget on S alone gives B` | `good(p95S = 100.1)`, `equalCases` | `condition1` ist `VIOLATED`; Variante `B_ENGINE_ON_DEMAND` |
| `transition p95 above budget on M alone gives B` | `good(p95M = 100.1)`, `equalCases` | Variante B |
| `engine rows above the size budget give B` | `good(rows = 3_500_001.0)`, `equalCases` | `condition2` ist `VIOLATED`; Variante B |
| `engine bytes above the size budget give B` | `good(bytes = listOf(2.2e9, 2.2e9, 2.2e9))`, `equalCases` | `condition2` ist `VIOLATED` |
| `dead tuples above the autovacuum limit give B` | `good(dead = 0.21)`, `equalCases` | `condition2` ist `VIOLATED` |
| `growth of more than ten percent between warm run 1 and 3 gives B` | `good(bytes = listOf(1.0e9, 1.05e9, 1.11e9))`, `equalCases` | `condition2` ist `VIOLATED`; `condition2.note` enthält `1.11` |
| `one more error case in A than in B gives B` | `good()`, `oneMoreInA` | `condition3` ist `VIOLATED` mit `note` gleich `A = 3, B = 2`; `condition1` und `condition2` sind `HELD`; Variante B |
| `fewer error cases in A than in B still hold` | `good()`, `MigrationErrorCases(a = listOf("x"), b = listOf("x", "y"))` | `condition3` ist `HELD` |
| `an error in a warm transition run of A gives B` | `good()`, in dem `workflow.transition` von `runtime-a`, Profil S, Lauf 2 `errors = 1` trägt; `equalCases` | Variante B |
| `no decision without a measurement of A` | `withoutA`, `equalCases` | `IllegalStateException`, Meldung enthält `runtime-a` |
| `no decision without a measurement of A, even if condition 3 is violated` | `withoutA`, `oneMoreInA` | `IllegalStateException`, Meldung enthält `runtime-a` |
| `no decision with fewer than three warm runs of A on S` | `good()` ohne Lauf 3 von `runtime-a` auf S; `equalCases` | `IllegalStateException` |

- [ ] **Schritt 12: Test ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.eval.RuntimeRuleTest"`. Erwartet: Kompilierfehler `Unresolved reference 'RuntimeRule'`.
- [ ] **Schritt 13: Kleinste Umsetzung.** `MigrationErrorCases.kt` (Datenklasse und `load`), `RuntimeRule.kt` nach den Regeln oben.
- [ ] **Schritt 14: Test ausführen.** Derselbe Befehl, erwartet grün.
- [ ] **Schritt 15: Commit.** `git add perf/src/main/kotlin/org/protrack/perf/eval/MigrationErrorCases.kt perf/src/main/kotlin/org/protrack/perf/eval/RuntimeRule.kt perf/src/test/kotlin/org/protrack/perf/eval/RuntimeRuleTest.kt` und `git commit -m "feat(perf): werte die Regel aus 5.5 über die Messdateien aus"`.

- [ ] **Schritt 16: Fehlschlagenden Test für die Liste der Fehlerfälle schreiben.** `MigrationErrorCaseListTest.kt` lädt `perf/migration-error-cases.json`. `testNames` sind alle Treffer von ``fun `([^`]+)` `` in `app/src/test/kotlin/org/protrack/workflow/MigrationErrorCasesTest.kt`. `answer` ist der Buchstabe aus der Zeile `Antwort des Auftraggebers zu E2: (…)` in ADR 0002.

| Test | Zusicherung |
|---|---|
| `counting follows the answer to E2` | Antwort `a`: `counting = "tests"`; Antwort `b`: `counting = "outcomes"` |
| `every listed entry is backed by the test file` | bei `tests`: `a`, `b` und `notCounted` enthalten nur Namen aus `testNames`. Bei `outcomes`: jeder Eintrag von `a` und `b` ist einer aus `BLOCKED_STATUS_MISSING`, `BLOCKED_END_STATUS`, `BLOCKED_ACTIVE_JOBS`, `FAILED` und kommt in der Testdatei als `MigrationOutcome.<name>` vor; `notCounted` ist leer |
| `every test of the file is counted or named as not counted` | nur bei `tests`: `a + b + notCounted` enthält jeden Namen aus `testNames`; kein Name steht zugleich in `notCounted` und in `a` oder `b` |
| `lists hold no duplicates and are not empty` | `a` und `b` ohne Duplikat; `b` nicht leer |
| `today's count under answer (a) is five for A and four for B` | nur bei `tests`: `a.size = 5`, `b.size = 4`; `a − b` hat genau einen Eintrag |

- [ ] **Schritt 17: Test ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.eval.MigrationErrorCaseListTest"`. Erwartet: `NoSuchFileException: …/perf/migration-error-cases.json`.
- [ ] **Schritt 18: Kleinste Umsetzung.** `perf/migration-error-cases.json` in der Form `{ "counting": "tests", "a": ["<testname>", …], "b": ["<testname>", …], "notCounted": ["<testname>", …] }`. Bei Antwort (a) steht jeder Testname aus `MigrationErrorCasesTest` bei jeder Variante, in der seine Methode läuft: Methoden der Basisklasse in beiden Listen, Methoden einer Unterklasse nur in deren Liste. Eine Methode, die nur eine zusätzliche Zusicherung zu einem gemeinsamen Auslöser trägt (in A die Prüfung zu F3, dass die Instanz auf der alten Prozessdefinition steht), steht in `notCounted`. Nach heutigem Stand hat `a` 5 Einträge und `b` 4. Bei Antwort (b) ist `counting` gleich `outcomes`, und `a` und `b` nennen je Variante die Ergebnisarten, die ihre Tests für einfache Workflows belegen. Der Prüfer vergleicht die Datei mit `docs/nachweise/migration-fehlerfaelle.md`, bevor sie committet wird; ADR 0003 übernimmt sie unverändert.
- [ ] **Schritt 19: Test ausführen und Commit.** Derselbe Befehl, erwartet grün. `git add perf/migration-error-cases.json perf/src/test/kotlin/org/protrack/perf/eval/MigrationErrorCaseListTest.kt` und `git commit -m "test(perf): binde die Fehlerfälle der Migration an ihre Tests und an die Antwort zu E2"`.
- [ ] **Schritt 20: Stand von Bedingung (3) gegen die Antwort zu E2 halten.** Maßgeblich ist allein die Antwort des Auftraggebers zu E2 in ADR 0002. Ist der Test `today's count under answer (a) …` rot, weicht die Zählung von der Vorlage ab: Stopp. Die Vorlage `docs/vorlagen/g1-bedingung-3.md` wird berichtigt und neu vorgelegt; vor der neuen Antwort läuft keine Messung der Suiten `runtime-a` und `runtime-b`. Ist (3) verletzt, belegt die Vergleichsmessung die Bedingungen (1) und (2) für ADR 0003 und liefert die Werte der gewählten Variante für G3.

- [ ] **Schritt 21: Erwartung an die Vergleichsmessung als fehlschlagenden Test schreiben.** `ComparisonCompletenessTest.kt` liest alle Dateien unter `perf/results`, deren Name mit `runtime-` beginnt. Der Test kennt keine Ausnahme für eine Variante. Nachtrag 2026-12-11 (Aufgabe 42): Gelesen werden nur Ordner, die `PerfMain.readResults` liefert, also ohne `FEHLVERSUCH.md` und ohne `ABGELOEST.md` (Ablöseregel, Abschnitt „Messdateien").

| Test | Zusicherung |
|---|---|
| `both variants hold three runs for every profile and state` | für `runtime-a` und `runtime-b`, jedes Profil aus `S`, `M`, jeden Zustand aus `cold`, `warm` und jeden Lauf 1 bis 3 gibt es eine Datei (24 Dateien) |
| `every comparison run measured one million open tickets` | die Liste ist nicht leer; für jede Datei: `task = "S0-6b"`; `dataset.name = "arch-1m"`; `dataset.openWorkItems >= 1_000_000`; `durationSec >= 300.0`; Operationen enthalten `workflow.transition`, `workflow.start`, `workflow.migrate_batch`, `db.lock_wait`; Messgrößen enthalten `engine.tables.rows`, `engine.tables.bytes`, `engine.tables.dead_tuple_ratio`, `db.total.bytes` |
| `variant A carries an instance per open ticket, variant B none for the simple model` | jede Datei von `runtime-a`: `engine.tables.rows >= 1_000_000`; jede von `runtime-b`: `engine.tables.rows < 1_000` |
| `A and B were measured on the same commit` | genau ein Wert von `gitCommit` |

- [ ] **Schritt 22: Test ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.ComparisonCompletenessTest"`. Erwartet rot: `runtime-a-S-cold-1` fehlt.
- [ ] **Schritt 23: Vorbedingungen prüfen.** `./gradlew :perf:test --tests "org.protrack.perf.eval.BudgetsFrozenTest" --tests "org.protrack.perf.eval.RuntimeRuleTest" --tests "org.protrack.perf.eval.MigrationErrorCaseListTest"` ist grün, `git status --porcelain` ist leer, `./ci.sh` ist grün (enthält den Vertragstest für A und B und die Migrationstests aus den Aufgaben 20 bis 24). Ab diesem Schritt ändert niemand `perf/budgets.json`, `RuntimeRule.kt` oder `perf/migration-error-cases.json`; jede Änderung macht die Messdateien ungültig.
- [ ] **Schritt 24: Dauer hochrechnen und Datensätze erzeugen.** Auf `testbox`, erst für `runtime-a`, dann für `runtime-b`, je nach dem Muster von Aufgabe 14, Schritt 13, mit der Betriebsgrenze aus dem Kopf.
  1. Rate ablesen: `perf/scripts/db.sh up M probe && <db-env> ./gradlew --no-daemon :perf:generateData -Psuite=<suite> -Pdataset=ci-small`, danach `perf/scripts/db.sh down M probe && docker volume rm protrack-perf-probe`.
  2. Hochrechnung: 1 100 000 geteilt durch die Rate; die Zeile `estimate: …` ist die erste Zeile von `perf/results/$(date -u +%F)/logs/<suite>-generate.txt`. Für Variante A bestimmt eine Million Aufrufe von `start` die Dauer. Liegt der Wert über 43 200 Sekunden, startet der Lauf nicht.
  3. Erzeugen: `set -o pipefail; perf/scripts/db.sh up M <suite> && <db-env> timeout 12h ./gradlew --no-daemon :perf:generateData -Psuite=<suite> -Pdataset=arch-1m 2>&1 | tee -a perf/results/$(date -u +%F)/logs/<suite>-generate.txt && perf/scripts/db.sh down M <suite>`. Erwartet die Zeile `generated arch-1m: 1100000 work items, 1000000 open, …`.
  4. Bei Überschreitung (Hochrechnung über 12 Stunden oder Exit-Code 124): Der Datenträger `protrack-perf-<suite>` bleibt. Niemand hilft nach, insbesondere schreibt niemand in `act_*`. Der Befund geht mit Rate und Hochrechnung an den Auftraggeber. Die Erzeugungsdauer ist kein Kriterium für G1; ADR 0003 nennt sie unter „Kontext".
- [ ] **Schritt 25: Vergleichsmessung ausführen.** Vier Befehle nacheinander auf `testbox`, jeder in einem eigenen `tb-run`: `perf/scripts/measure.sh runtime-a S arch-1m`, `perf/scripts/measure.sh runtime-b S arch-1m`, `perf/scripts/measure.sh runtime-a M arch-1m`, `perf/scripts/measure.sh runtime-b M arch-1m`. Je Variante und Profil 3 Läufe kalt und 3 warm, je 300 Sekunden Messung, warm mit 120 Sekunden Vorlauf. Zwischen den Läufen kein `VACUUM`, kein `REINDEX`, kein Eingriff in die Datenbank. Es entstehen 24 Dateien. Ein abgebrochener Lauf wird einzeln nachgeholt; keine Datei wird gelöscht oder bearbeitet, auch keine mit Fehlern.
- [ ] **Schritt 26: Ergebnisse zurückholen und Tests ausführen.** `rsync -a testbox:work/protrack/perf/results/ perf/results/`, dann `./gradlew :perf:test`. Erwartet grün, darunter `ComparisonCompletenessTest`, `ResultFilesTest` und `BudgetsFrozenTest` (jede der 24 Dateien trägt die heutigen Werte von `budgetsSha256` und `ruleSha256`).
- [ ] **Schritt 27: Commit.** Zeile zum Ist-Aufwand eintragen. `git add perf/results/ perf/src/test/kotlin/org/protrack/perf/ComparisonCompletenessTest.kt docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "perf(perf): lege Vergleichsmessung A gegen B bei 1 Mio. offenen Tickets ab"`.

### Aufgabe 17: Auswertung nach der Regel aus 5.5, ADR 0003, Nachweisbericht (S0-6b)

**Dateien:**

- Anlegen: `perf/src/main/kotlin/org/protrack/perf/eval/GateReport.kt`
- Ändern: `perf/src/main/kotlin/org/protrack/perf/PerfMain.kt` (Befehl `evaluate`)
- Ändern: `perf/build.gradle.kts` (Aufgabe `evaluate`)
- Anlegen: `docs/adr/0003-workflow-laufzeit.md`
- Anlegen: `docs/nachweise/stufe-0-nachweisbericht.md` (von `evaluate` geschrieben, nie von Hand)
- Test: `perf/src/test/kotlin/org/protrack/perf/eval/GateReportTest.kt`, `DecisionRecordTest.kt`
- Ändern: `docs/nachweise/stufe-0-ist-aufwand.md`

**Schnittstellen:**

- Verbraucht: `Budgets`, `BudgetCheck`, `BudgetLine`, `Verdict`, `readAdrHead` (Aufgabe 15); `RuntimeRule`, `RuntimeDecision`, `MigrationErrorCases` und `perf/migration-error-cases.json` (Aufgabe 16); alle Messdateien der Suiten `baseline`, `runtime-a`, `runtime-b` (Aufgaben 14 und 16) und `rechenkern` (Aufgabe 31); `NetLimitEvaluator.netLimit(results, budgetP95Ms): Int?` und ADR 0004 (Aufgabe 31); `RuntimeVariant`; Absatz „Grenzen der Messung" aus dem Kopf.
- Liefert (nicht im Kopf). Aufgabe 40 liest die Zeilen `Ergebnis G1: …`, `Ergebnis G2: …` und `Ergebnis G3: …`; ihr Wortlaut ändert sich nicht.

```kotlin
package org.protrack.perf.eval

object GateReport {
    /** Markdown, erste Zeile "Ergebnis G1: Variante A" oder "Ergebnis G1: Variante B"; danach je Bedingung (1) bis (3) Urteil, Wert und Dateien. */
    fun g1(decision: RuntimeDecision): String
    /** Markdown, erste Zeile "Ergebnis G2: günstig" (Netzlimit mindestens hotNetworkTasks) oder "Ergebnis G2: ungünstig"; zweite Zeile "Netzlimit: <N> Aufgaben" wie in ADR 0004. */
    fun g2(results: List<MeasurementResult>, budgetP95Ms: Double, hotNetworkTasks: Int = 5_000): String
    /** Markdown, erste Zeile "Ergebnis G3: gehalten" oder "Ergebnis G3: verletzt". hotNetworkTasks = DatasetProfile.ARCH_1M.hotProjectNetworkTasks. */
    fun g3(budgets: Budgets, results: List<MeasurementResult>, variant: RuntimeVariant, hotNetworkTasks: Int = 5_000): String
    /** Der ganze Nachweisbericht: Titel, Abschnitte G1, G2, G3 und „Grenzen der Messung". */
    fun document(g1: String, g2: String, g3: String): String
}
```

Festlegungen. Die Bedingungen (1) bis (3) wertet `RuntimeRule` aus Aufgabe 16 aus; diese Aufgabe ändert `RuntimeRule.kt` nicht.

- **G1:** Die Zeile zu Bedingung (3) lautet `Bedingung (3): <Urteil>, A = <n>, B = <m>`. Urteile im Text: `gehalten`, `verletzt`, `nicht gemessen`. Tabellenform je Budgetzeile: `| Profil | Name | Art | Budget | Messwert | Urteil | Dateien |`.
- **G2:** `NetLimitEvaluator.netLimit` mit dem Budget `planning.recalculate` des Profils `S`; günstig, wenn das Limit mindestens 5 000 beträgt, sonst ungünstig. Liefert die Funktion `null`, lautet die zweite Zeile `Netzlimit: unter 1000 Aufgaben`. Die Zeile muss der in ADR 0004 gleichen.
- **G3:** Auf Profil `S` sind alle diese Zeilen `HELD`: Suite `baseline` für die acht Kernoperationen und `db.lock_wait`; Suite der gewählten Variante für `workflow.transition`, `workflow.start`, `workflow.migrate_batch` und `db.lock_wait`; Suite `rechenkern` für `planning.recalculate`, und zwar nur die Läufe mit `dataset.networkTasks = 5000` (die größeren Netze dienen der Suche nach dem Netzlimit und überschreiten das Budget planmäßig). Geprüft werden 95. und 99. Perzentil. Dazu die Messgröße `db.total.bytes` aus der Suite `baseline` und aus der Suite der gewählten Variante. `outbox.backlog.max` erscheint als „ab Stufe 1 gemessen". Die Zeilen für `M` stehen in derselben Tabelle ohne Einfluss auf das Ergebnis. Ist G3 verletzt, endet der Abschnitt mit dem Satz: „G3 ist verletzt. Der Auftraggeber entscheidet vor Stufe 1 zwischen Nacharbeit an Schema und Leseviews und geänderten Hardware-Richtwerten (Roadmap, Abschnitt 5)."
- **`document`:** liefert genau `"# Nachweisbericht Stufe 0\n\n## G1\n\n$g1\n\n## G2\n\n$g2\n\n## G3\n\n$g3\n\n## Grenzen der Messung\n\n$limits\n"`. `limits` ist der Absatz „Grenzen der Messung" aus dem Kopf; sein dritter Satz lautet hier `Datenträger: siehe ADR 0002, Abschnitt „Folgen".`, weil der Bericht ohne Handeintrag entsteht.
- **`evaluate`** (ohne Spring-Kontext): liest `perf/budgets.json`, alle Dateien unter `perf/results/` (ohne Ordner mit `FEHLVERSUCH.md`, Nachtrag 2026-12-07, und ohne Ordner mit `ABGELOEST.md`, Nachtrag 2026-12-11, Aufgabe 42; ebenso der Berichtstest in `DecisionRecordTest`, während die beiden Tests zu ADR 0003 über `PerfMain.readFolders` fest `2026-12-07` und `2026-12-08` lesen) und `perf/migration-error-cases.json`, ruft `RuntimeRule.decide`, schreibt `docs/nachweise/stufe-0-nachweisbericht.md` jedes Mal ganz neu mit `document(…)` und gibt die drei Ergebniszeilen aus. Handgeschriebene Sätze stehen in den ADR, nie im Bericht. Die Gradle-Aufgabe `evaluate` ist vom Typ `JavaExec` mit dem Argument `evaluate`, `workingDir = rootDir` und `systemProperty("protrack.repo.root", rootDir.absolutePath)`.

- [ ] **Schritt 1: Fehlschlagenden Test für den Bericht schreiben.** `GateReportTest.kt`. Hilfen: `budgets`, `good()` und `equalCases` wie in `RuntimeRuleTest`; `decisionA` aus `good()`, `decisionB` aus `good(p95S = 100.1)`; `allHeld` ergänzt `good()` um Läufe der Suiten `baseline` und `rechenkern`, die jedes Budget halten; `p99ViolatedOnS` und `p99ViolatedOnM` verletzen ein 99. Perzentil der Suite `baseline` auf dem genannten Profil; `netRuns(limit)` baut 72 Läufe der Suite `rechenkern`, deren p95 bis einschließlich `limit` unter dem Budget liegt; `tooBig(suite)` setzt in `allHeld` für den warmen Lauf 1 der Suite auf S `db.total.bytes = 21_474_836_481.0`. `B` steht für `RuntimeVariant.B_ENGINE_ON_DEMAND`.

| Test | Zusicherung |
|---|---|
| `G1 names the variant, the three conditions with their values and the files they rest on` | `g1(decisionB)`: erste Zeile `Ergebnis G1: Variante B`; enthält `Bedingung (1)`, `Bedingung (2)`, `Bedingung (3)`, `verletzt`, `runtime-a-S-warm-2.json`, `100.1`, `100.0`, `A = 2, B = 2`. `g1(decisionA)`: erste Zeile `Ergebnis G1: Variante A` |
| `G3 is decided on S, lists M, and covers baseline, chosen variant and rechenkern` | `g3(budgets, allHeld, B)`: erste Zeile `Ergebnis G3: gehalten`; enthält `workitem.get`, `board.load`, `db.lock_wait`, `workflow.transition`, `planning.recalculate`, `runtime-b`, `\| M \|`, `outbox.backlog.max`, `ab Stufe 1 gemessen`; enthält nicht `runtime-a-` und nicht `G3 ist verletzt` |
| `a violated p99 on S fails G3, the same on M does not` | mit `p99ViolatedOnS`: erste Zeile `Ergebnis G3: verletzt`, letzter Absatz ist der Satz „G3 ist verletzt. …" aus den Festlegungen; mit `p99ViolatedOnM`: `Ergebnis G3: gehalten` |
| `database size above its budget on S fails G3 for baseline and for the chosen variant only` | `tooBig("baseline")` und `tooBig("runtime-b")`: `Ergebnis G3: verletzt`; `tooBig("runtime-a")`: `Ergebnis G3: gehalten` |
| `G2 is favourable from a net limit of 5000 tasks` | die ersten zwei Zeilen von `g2(netRuns(5_000), 100.0)`: `Ergebnis G2: günstig`, `Netzlimit: 5000 Aufgaben`; von `g2(netRuns(2_000), 100.0)`: `Ergebnis G2: ungünstig`, `Netzlimit: 2000 Aufgaben`; von `g2(netRuns(0), 100.0)`: `Ergebnis G2: ungünstig`, `Netzlimit: unter 1000 Aufgaben` |
| `rechenkern runs of larger networks do not count for G3` | `allHeld` plus ein Lauf `rechenkern` mit `networkTasks = 50_000` und p95 von 9 000 ms: `Ergebnis G3: gehalten` |
| `a missing rechenkern measurement fails G3 as not measured` | `allHeld` ohne `rechenkern`: erste Zeile `Ergebnis G3: verletzt`; enthält `planning.recalculate` und `nicht gemessen` |
| `document holds the three sections in order and the limits of the measurement` | `document("Ergebnis G1: Variante B\nx", "Ergebnis G2: günstig\ny", "Ergebnis G3: gehalten\nz")` gleicht dem Text aus der Festlegung; die Zeilen `Ergebnis G1: Variante B`, `Ergebnis G2: günstig`, `Ergebnis G3: gehalten` stehen in dieser Reihenfolge; der Text enthält `Alle Messungen stammen von einem einzigen Rechner` und `Datenträger: siehe ADR 0002` |

- [ ] **Schritt 2: Test ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.eval.GateReportTest"`. Erwartet: Kompilierfehler `Unresolved reference 'GateReport'`.
- [ ] **Schritt 3: Kleinste Umsetzung.** `GateReport.kt`; Befehl `evaluate` in `PerfMain`; Gradle-Aufgabe `evaluate`.
- [ ] **Schritt 4: Test ausführen und Commit.** Derselbe Befehl, erwartet grün. `git add perf/src/main/kotlin/org/protrack/perf/eval/GateReport.kt perf/src/main/kotlin/org/protrack/perf/PerfMain.kt perf/build.gradle.kts perf/src/test/kotlin/org/protrack/perf/eval/GateReportTest.kt` und `git commit -m "feat(perf): schreibe den Nachweisbericht zu G1 bis G3 aus den Messdateien"`.

- [ ] **Schritt 5: Erwartung an ADR 0003 und Bericht als fehlschlagenden Test schreiben.** `DecisionRecordTest.kt`:

```kotlin
class DecisionRecordTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))
    private val budgets = Budgets.load(repo.resolve("perf/budgets.json"))
    private val results = Files.walk(repo.resolve("perf/results")).filter { it.toString().endsWith(".json") }.map(ResultJson::read).toList()
    private val cases = MigrationErrorCases.load(repo.resolve("perf/migration-error-cases.json"))
    private val decision = RuntimeRule.decide(budgets, results, cases)
    private val adrFile = repo.resolve("docs/adr/0003-workflow-laufzeit.md")
    private val adr = Files.readString(adrFile)

    @Test
    fun `ADR 0003 is accepted and states the variant the rule yields with all three conditions and their values`() {
        val word = if (decision.variant == RuntimeVariant.A_ALWAYS_ENGINE) "Variante A" else "Variante B"
        assertThat(adr).contains("# ADR 0003:", "- Aufgabe: S0-6b", "Entscheidung: $word", GateReport.g1(decision), "ADR 0002",
            "Antwort des Auftraggebers zu E2", "Erzeugungsdauer", "Alle Messungen stammen von einem einzigen Rechner", "Datenträger:")
        (cases.a + cases.b).forEach { assertThat(adr).contains(it) }
        val head = readAdrHead(adrFile)
        assertThat(head.status).isEqualTo("angenommen")
        assertThat(head.reviewer).isNotBlank().doesNotStartWith("(")
    }

    @Test
    fun `ADR 0003 is dated after every run it rests on and after ADR 0002`() {
        val lastRun = results.filter { it.suite.startsWith("runtime-") }.maxOf { it.startedAt }.atZone(ZoneOffset.UTC).toLocalDate()
        assertThat(readAdrHead(adrFile).date).isAfterOrEqualTo(lastRun).isAfterOrEqualTo(budgets.decidedAt)
    }

    @Test
    fun `the report equals the output of the evaluation`() {
        val g2 = GateReport.g2(results, budgets.profiles.getValue("S").operations.getValue("planning.recalculate").p95Ms)
        assertThat(Files.readString(repo.resolve("docs/nachweise/stufe-0-nachweisbericht.md")))
            .isEqualTo(GateReport.document(GateReport.g1(decision), g2, GateReport.g3(budgets, results, decision.variant)))
        assertThat(Files.readString(repo.resolve("docs/adr/0004-netzlimit.md"))).contains(g2.lines()[1])
    }
}
```

- [ ] **Schritt 6: Test ausführen.** `./gradlew :perf:test --tests "org.protrack.perf.eval.DecisionRecordTest"`. Erwartet: `NoSuchFileException: …/docs/adr/0003-workflow-laufzeit.md`.
- [ ] **Schritt 7: Auswertung ausführen.** `./gradlew :perf:evaluate`. Erwartet drei Zeilen: `Ergebnis G1: Variante A` oder `Ergebnis G1: Variante B`, `Ergebnis G2: günstig` oder `Ergebnis G2: ungünstig`, `Ergebnis G3: gehalten` oder `Ergebnis G3: verletzt`. Bricht der Befehl mit `IllegalStateException` ab, fehlt eine Messung; dann wird die Messung nachgeholt (Aufgabe 16 oder 31), nicht die Regel angepasst.
- [ ] **Schritt 8: ADR 0003 schreiben.** `docs/adr/0003-workflow-laufzeit.md` mit dem ADR-Kopf, `Aufgabe: S0-6b`.
  - „Kontext": die Regel aus 5.5 wörtlich; Verweis auf ADR 0002; die Antwort des Auftraggebers zu E2 mit dem Satz, ob die Messung G1 entschieden oder nur belegt hat; die Erzeugungsdauer je Variante aus den Protokollen mit dem Hinweis, dass sie kein Kriterium für G1 ist.
  - „Entscheidung": erste Zeile `Entscheidung: Variante A` oder `Entscheidung: Variante B`, genau wie die Auswertung sie liefert; ein Mensch überstimmt die Regel nicht.
  - „Belege": der Abschnitt G1 des Berichts unverändert (alle drei Bedingungen mit Wert); der Inhalt von `perf/migration-error-cases.json` je Variante; die Dateinamen der 24 Messdateien; die Einschränkung zu `workflow.migrate_batch` (40 Stichproben je Lauf).
  - „Folgen": der Ausgang von G1 nach Abschnitt 5 der Roadmap (bei B: Mehraufwand der Klasse M, verteilt auf S1-3, S4-1, S4-3); der Absatz „Grenzen der Messung" wörtlich aus dem Kopf mit der Datenträgerart aus ADR 0002.
  - Der Auftraggeber oder die von ihm in E1 benannte Person trägt sich bei „Geprüft von" ein und setzt den Status auf `angenommen`.
- [ ] **Schritt 9: Ausgang von G3 festhalten.** Lautet die Zeile `Ergebnis G3: verletzt`, beginnt die Arbeit an Stufe 1 nicht, bis der Auftraggeber nach dem Satz im Bericht entschieden hat. Kein Budget wird geändert. Seine Entscheidung steht in ADR 0003 unter „Folgen", nicht im Bericht.
- [ ] **Schritt 10: Tests ausführen.** `./gradlew :perf:test`, erwartet grün, darunter `DecisionRecordTest` und `BudgetsFrozenTest`. Danach `./ci.sh` über `tb-run`, erwartet grün.
- [ ] **Schritt 11: Commit.** Zeile zum Ist-Aufwand eintragen. `git add docs/adr/0003-workflow-laufzeit.md docs/nachweise/stufe-0-nachweisbericht.md perf/src/test/kotlin/org/protrack/perf/eval/DecisionRecordTest.kt docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "docs(adr): entscheide die Workflow-Laufzeit nach der Regel aus 5.5 (ADR 0003)"`.
- [ ] **Schritt 12: Aufräumen auf `testbox`.** Erst nachdem ADR 0003 angenommen ist und der Commit aus Schritt 11 auf `main` liegt: `perf/scripts/db.sh down S baseline` (und entsprechend für jedes noch laufende Profil), dann `docker volume rm protrack-perf-baseline protrack-perf-runtime-a protrack-perf-runtime-b`. Die Datensätze sind aus Seed 1 wiederherstellbar. `df -h ~` und `tb-status` prüfen.
## Gruppe C: Aufgaben 18 bis 31 (S0-6a, S0-7, S0-8)

Gemeinsame Festlegungen dieser Gruppe:

- Befehle mit „(lokal)" sind einzelne Unit-Tests ohne Datenbank. Befehle mit „(testbox)" laufen nach den globalen Vorgaben über `tb-run`.
- Integrationstests erben von `org.protrack.testsupport.PostgresTestBase` (Aufgabe 2), holen Beans mit `@Autowired` und liegen im Task `integrationTest`.
- Gruppe C schreibt keine Flyway-Migration. Der Bereich `V0100` bis `V0199` bleibt frei.
- Signaturen aus dem Kopf, Abschnitt „Schnittstellen zwischen den Aufgaben", stehen hier nicht noch einmal. „Signatur im Kopf" verweist dorthin. Codeblöcke zeigen nur Tests und Signaturen, die der Kopf nicht nennt.
- Kompilierfehler erscheinen in der Form `Unresolved reference 'Name'.`; die Schritte nennen nur den Namen.
- Commit-Schritte nennen Dateinamen; der Pfad steht unter „Dateien". Der letzte Commit jeder Aufgabe enthält zusätzlich ihre Zeile `| <Nr.> | <Paket> | <Personentage> | <Datum> |` in `docs/nachweise/stufe-0-ist-aufwand.md`. Paket in Spalte 2: `S0-6a` für die Aufgaben 18 bis 24, `S0-7` für 25 bis 27, `S0-8` für 28 bis 31.
- **Flowable-API.** Als belegt an Flowable 8.0.0 gelten nur Aufrufe, zu denen die Aufgaben 24 und 27 eine Fundstelle nennen. Alle anderen stehen je Aufgabe in einer Tabelle „Zu prüfende API". Der erste Schritt der Aufgabe schlägt sie am Jar der festgelegten Version nach (`JAR=$(find ~/.gradle/caches/modules-2 -name '<jar>' | head -1); javap -cp "$JAR" <Klasse>`) und trägt die gefundene Signatur in die Spalte „Belegt" dieser Plandatei ein; fehlt eine Methode, den Ersatz mit gleichem Verhalten. Das Verhalten legen die Tests fest. Die Plandatei unter `docs/superpowers/plans/` kommt in den ersten Commit der Aufgabe.

---

### Aufgabe 18: `WorkflowModel` mit Status und Transitionen (S0-6a)

**Dateien:**
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/WorkflowModel.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/WorkflowModelTest.kt`
- Anlegen (Testhilfe): `app/src/test/kotlin/org/protrack/workflow/WorkflowTestModels.kt`

**Schnittstellen:**
- Verbraucht: Paketgerüst `org.protrack.workflow` (Aufgabe 4).
- Liefert: `StatusKey`, `TransitionKey`, `StatusCategory`, `StatusDef`, `TransitionDef`, `WorkflowModel` mit den `require`-Regeln im `init`. Signatur im Kopf, Abschnitt „Workflow-Modell und Laufzeit". Dazu die Testhilfe für die Aufgaben 19 bis 24:

```kotlin
object WorkflowTestModels {
    fun simple(definitionId: UUID = UUID.randomUUID()): WorkflowModel
    fun simpleV2(v1: WorkflowModel): WorkflowModel
    fun withTimer(v1: WorkflowModel): WorkflowModel
}
```

`simple`: Version 1, `initial = open`. Status in dieser Reihenfolge: `open` (OPEN), `in_progress` (IN_PROGRESS), `review` (IN_PROGRESS), `done` (DONE, `isEnd = true`). Transitionen in dieser Reihenfolge:

| Schlüssel | von | nach | Bedingung |
|---|---|---|---|
| `start_work` | `open` | `in_progress` | – |
| `discard` | `open` | `done` | – |
| `to_review` | `in_progress` | `review` | `field.estimate_min > 0` |
| `back` | `in_progress` | `open` | – |
| `approve` | `review` | `done` | `hasRole('reviewer')` |
| `rework` | `review` | `in_progress` | – |

`simpleV2(v1)`: gleiche `definitionId`, neue `definitionVersionId`, Version 2, dieselben `StatusDef.id` wie in `v1`, ohne den Status `review` und ohne `to_review`, `approve`, `rework`; zusätzlich `finish` von `in_progress` nach `done`. `withTimer(v1)`: gleiche `definitionId`, neue `definitionVersionId`, Version 3, Status von `v1` plus `waiting` (IN_PROGRESS), Transitionen von `v1` plus `ask` (`open` → `waiting`), `answer` (`waiting` → `open`) und `auto_close` (`waiting` → `done`, `timerAfter = Duration.ofHours(48)`).

- [ ] **Schritt 1: Fehlschlagenden Test schreiben.** `WorkflowModelTest`:

| Testname | Zusicherung |
|---|---|
| `status key accepts lower snake case up to 40 characters` | `StatusKey("in_progress")` und `StatusKey("a" + "b".repeat(39))` entstehen |
| `status key and transition key reject anything outside the pattern` | `""`, `Open`, `1open`, `in-progress`, `in progress`, `öffnen` und ein Schlüssel mit 41 Zeichen: beide Klassen werfen `IllegalArgumentException` |
| `model finds status and outgoing transitions in declaration order` | `simple()`: `status(review)!!.category == IN_PROGRESS`; `status(missing) == null`; `transitionsFrom(in_progress)` hat die Schlüssel `[to_review, back]`; `transitionsFrom(done)` ist leer |
| `needsEngine is true only if a transition has a timer` | `simple()`: `false`; `withTimer(v1)`: `true` |
| `versions of one definition keep status ids` | `simpleV2(v1)`: gleiche `definitionId`, andere `definitionVersionId`, gleiche `id` von `open`, `status(review) == null` |
| `an inconsistent model cannot be constructed` | je Zeile der folgenden Tabelle `IllegalArgumentException` |

| Regel im `init` | Auslöser im Test |
|---|---|
| `initial` ist ein bekannter Status | `simple().copy(initial = StatusKey("missing"))` |
| `initial` ist kein End-Status | `copy(initial = StatusKey("done"))` |
| jede Transition nennt bekannte Status | zusätzliche Transition von `open` nach `nowhere`; ebenso von `nowhere` nach `open` |
| Status-Schlüssel eindeutig | `open` zweimal, der zweite mit neuer `id` |
| Transitions-Schlüssel eindeutig | `back` zweimal |
| `timerAfter > 0` | `TransitionDef(…, timerAfter = Duration.ZERO)` |
| Timer-Transition hat keine `condition` | `TransitionDef(…, condition = "field.priority > 1", timerAfter = Duration.ofHours(1))` |

- [ ] **Schritt 2: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.workflow.WorkflowModelTest"`. Erwartet: Kompilierfehler, `StatusKey` und `WorkflowTestModels` unbekannt.
- [ ] **Schritt 3: Kleinste Umsetzung.** `WorkflowModel.kt` mit den Typen des Kopfes. `StatusKey` und `TransitionKey` prüfen im `init` mit `require` gegen `^[a-z][a-z0-9_]{0,39}$`. `WorkflowTestModels.kt` nach der Beschreibung oben.
- [ ] **Schritt 4: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 5: Commit.** `git add WorkflowModel.kt WorkflowModelTest.kt WorkflowTestModels.kt stufe-0-ist-aufwand.md`, Nachricht `feat(workflow): lege WorkflowModel mit Status und Transitionen an`.

Nicht in Stufe 0: Erreichbarkeit eines End-Status (5.6; Stufe 1, S1-3).

---

### Aufgabe 19: `StatusProjector` als einzige Schreibstelle für `status_id`, mit Revision; `WorkflowModelRegistry` mit `ModelRule` (S0-6a)

**Dateien:**
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/StatusProjector.kt`
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/WorkflowState.kt` (`WorkflowState`, `RuntimeVariant`)
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/WorkflowModelRegistry.kt` (`WorkflowModelRegistry`, `ModelRule`, `ModelViolation`, `InvalidWorkflowModelException`)
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/JdbcWorkflowModelRegistry.kt`
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/JdbcStatusProjector.kt`
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/WorkflowStateStore.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/internal/JdbcWorkflowModelRegistryTest.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/internal/JdbcStatusProjectorTest.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/StatusWriteSiteTest.kt`
- Anlegen (Testhilfe): `app/src/test/kotlin/org/protrack/workflow/WorkflowFixtures.kt`
- Anlegen oder Ändern: `docs/nachweise/sicherheitspruefungen.md`

**Schnittstellen:**
- Verbraucht: Tabellen `workflow_definition`, `workflow_definition_version`, `workflow_status`, `work_item_workflow` und alle Tabellen, die `work_item` braucht (Aufgaben 7 und 8); `RevisionConflictException` (Aufgabe 4); `WorkflowModel` (Aufgabe 18).
- Liefert: `StatusProjector`, `WorkflowState`, `RuntimeVariant`, `WorkflowModelRegistry`, `ModelRule`, `ModelViolation`, `InvalidWorkflowModelException`. Signatur im Kopf, Abschnitt „Workflow-Modell und Laufzeit". Dazu:

```kotlin
package org.protrack.workflow.internal

class JdbcWorkflowModelRegistry(jdbc: JdbcClient) : WorkflowModelRegistry
class JdbcStatusProjector(jdbc: JdbcClient) : StatusProjector
class WorkflowStateStore(jdbc: JdbcClient, registry: WorkflowModelRegistry) {
    fun read(workItemId: UUID, forUpdate: Boolean): WorkflowState?      // forUpdate = true: SELECT … FOR UPDATE
}
```

```kotlin
package org.protrack.workflow

class WorkflowFixtures(private val jdbc: JdbcClient) {
    fun newWorkItem(): UUID          // legt beim ersten Aufruf Projekt, Sichtbarkeitsstufe (Rang 0) und Typ an, danach je Aufruf ein work_item
    fun newScheduleRow(workItemId: UUID)                               // INSERT INTO work_item_schedule (work_item_id) mit Standardwerten
}
```

Festlegungen zur Registry: Sie hält Modelle in einer `ConcurrentHashMap`. `register` schreibt mit `INSERT … ON CONFLICT (id) DO NOTHING` und merkt sich das Modell. Eine neu angelegte Zeile in `workflow_definition` erhält als `key` den Wert `wf_<definitionId ohne Bindestriche>`. `register` wirft `InvalidWorkflowModelException`, wenn für `(definition_id, key)` schon ein Status mit anderer `id` existiert (`STATUS_ID_CHANGED`, `subject` = Schlüssel), und schreibt dann nichts. `CONDITION_REJECTED` vergibt erst Aufgabe 20. Bis Aufgabe 21 übergeben Tests als `bpmnXml` den Text `<definitions/>`.

Festlegungen zu `JdbcStatusProjector.project`: `expectedRevision = null` legt die Zeile mit `revision = 1` an und liefert `1`; existiert die Zeile schon, wirft die Methode `RevisionConflictException("work_item_workflow", workItemId, 0)`. Sonst gilt das Schreibmuster aus dem Kopf, Abschnitt „Gemeinsame Typen"; null geänderte Zeilen führen zu `RevisionConflictException("work_item_workflow", workItemId, expectedRevision)`. Die Methode wirft `IllegalStateException`, wenn keine Transaktion aktiv ist (`TransactionSynchronizationManager.isActualTransactionActive()`), und `IllegalArgumentException`, wenn `status.id` nicht zur Definition von `definitionVersionId` gehört.

- [ ] **Schritt 1: Fehlschlagenden Test für die Registry schreiben.** `JdbcWorkflowModelRegistryTest : PostgresTestBase()`. `count(tail, arg)` ist eine private Hilfsfunktion: `SELECT count(*) FROM <tail>`.

| Testname | Ablauf | Zusicherung |
|---|---|---|
| `register writes definition, version and statuses and is repeatable` | `m = simple()` zweimal registrieren | je 1 Zeile `workflow_definition WHERE id = ?` mit `key = "wf_" + definitionId ohne Bindestriche` und `workflow_definition_version WHERE id = ? AND version = 1 AND needs_engine = false`; 4 Zeilen `workflow_status` der Definition, davon 1 mit `key = 'done' AND category = 'done' AND is_end`; `registry.byVersion(m.definitionVersionId) == m` |
| `second version reuses status rows and adds new ones` | `v1 = simple()`, `v3 = withTimer(v1)`, beide registrieren | 5 Zeilen `workflow_status` der Definition; 1 Zeile `workflow_definition_version WHERE id = ? AND needs_engine` für `v3` |
| `register rejects a version that changes the id of an existing status` | `v1` registrieren; `simpleV2(v1)`, darin `open` mit `id = UUID.randomUUID()`, registrieren | `InvalidWorkflowModelException` mit `violations == [ModelViolation(ModelRule.STATUS_ID_CHANGED, "open")]`; 0 Zeilen `workflow_definition_version` für die neue Version |
| `register adopts rows that exist already and leaves key and bpmn_xml untouched` | vorab per SQL: Definition mit der `id` von `m` und `key = 'perf_simple'`, Version 1 mit `bpmn_xml = ''` und `needs_engine = false`, die vier Status mit den `id` von `m`; dann `register(m, "<definitions/>")` | `key` bleibt `perf_simple`, `bpmn_xml` bleibt `''`, 4 Statuszeilen, `byVersion == m` |
| `byVersion fails for an unknown version` | `registry.byVersion(UUID.randomUUID())` | `IllegalStateException` |

- [ ] **Schritt 2: Test ausführen (testbox).** `./gradlew :app:integrationTest --tests "org.protrack.workflow.internal.JdbcWorkflowModelRegistryTest"`. Erwartet: Kompilierfehler, `WorkflowModelRegistry` unbekannt.
- [ ] **Schritt 3: Kleinste Umsetzung.** `WorkflowModelRegistry.kt`, `JdbcWorkflowModelRegistry.kt` (`@Component`; `register` ist `@Transactional`).
- [ ] **Schritt 4: Test ausführen (testbox).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 5: Commit.** `git add WorkflowModelRegistry.kt JdbcWorkflowModelRegistry.kt JdbcWorkflowModelRegistryTest.kt`, Nachricht `feat(workflow): speichere Definition, Version und Status über die Registry`.

- [ ] **Schritt 6: Fehlschlagenden Test „einzige Schreibstelle" schreiben, bevor die Schreibstelle existiert.** `StatusWriteSiteTest`, ohne Datenbank:

```kotlin
private val allowed = "org/protrack/workflow/internal/JdbcStatusProjector.kt"

@Test fun `scanner finds a write to work_item_workflow in a foreign file`(@TempDir dir: Path) {
    val f = dir.resolve("org/protrack/agile/internal/Sneaky.kt")
    Files.createDirectories(f.parent)
    Files.writeString(f, "val sql = \"\"\"update  work_item_workflow set status_id = :s\"\"\"")
    assertThat(StatusWriteSites.find(dir).map { dir.relativize(it).toString() }).containsExactly("org/protrack/agile/internal/Sneaky.kt")
}

@Test fun `only JdbcStatusProjector writes work_item_workflow`() {
    val root = Path.of(System.getProperty("protrack.rootDir"), "app/src/main/kotlin")
    assertThat(StatusWriteSites.find(root).map { root.relativize(it).toString() }).containsExactly(allowed)
}
```

`StatusWriteSites` ist ein `object` in derselben Testdatei: `fun find(root: Path): List<Path>` liefert jede `.kt`-Datei, deren Text den Ausdruck `(?i)(insert\s+into|update|delete\s+from|merge\s+into)\s+work_item_workflow\b` enthält.

- [ ] **Schritt 7: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.workflow.StatusWriteSiteTest"`. Erwartet: Kompilierfehler, `StatusWriteSites` unbekannt. Nach dem Anlegen von `StatusWriteSites` in der Testdatei: der erste Test grün, der zweite rot, weil die Liste leer ist und `JdbcStatusProjector.kt` erwartet wird.
- [ ] **Schritt 8: Fehlschlagenden Test für den Projector schreiben.** `JdbcStatusProjectorTest : PostgresTestBase()`. Vor jedem Test: `model = WorkflowTestModels.simple()`, `registry.register(model, "<definitions/>")`, `id = WorkflowFixtures(jdbc).newWorkItem()`. `tx` ist die Bean `TransactionOperations`.

```kotlin
private fun st(key: String) = model.status(StatusKey(key))!!

@Test fun `first projection creates the row with revision 1`() {
    val rev = tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) }
    assertThat(rev).isEqualTo(1L)
    assertThat(store.read(id, false)).isEqualTo(WorkflowState(id, st("open"), model.definitionVersionId, null, 1))
}

@Test fun `projection with matching revision updates status, instance id and revision`() {
    tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) }
    val rev = tx.execute { projector.project(id, st("in_progress"), model.definitionVersionId, "pi-1", 1) }
    assertThat(rev).isEqualTo(2L)
    assertThat(store.read(id, false)).isEqualTo(WorkflowState(id, st("in_progress"), model.definitionVersionId, "pi-1", 2))
}

@Test fun `projection with stale revision fails and changes nothing`() {
    tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) }
    tx.execute { projector.project(id, st("in_progress"), model.definitionVersionId, null, 1) }
    val e = assertThrows<RevisionConflictException> { tx.execute { projector.project(id, st("done"), model.definitionVersionId, null, 1) } }
    assertThat(e.resource).isEqualTo("work_item_workflow"); assertThat(e.id).isEqualTo(id); assertThat(e.expected).isEqualTo(1L)
    assertThat(store.read(id, false)!!.status.key.value).isEqualTo("in_progress")
}

@Test fun `creating a row twice fails with expected revision 0`() {
    tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) }
    val e = assertThrows<RevisionConflictException> { tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) } }
    assertThat(e.expected).isEqualTo(0L)
}

@Test fun `projection outside a transaction is refused`() {
    assertThrows<IllegalStateException> { projector.project(id, st("open"), model.definitionVersionId, null, null) }
    assertThat(store.read(id, false)).isNull()
}

@Test fun `status of another definition is refused`() {
    val other = WorkflowTestModels.simple(); registry.register(other, "<definitions/>")
    assertThrows<IllegalArgumentException> {
        tx.execute { projector.project(id, other.status(StatusKey("open"))!!, model.definitionVersionId, null, null) }
    }
    assertThat(store.read(id, false)).isNull()
}

@Test fun `projection never touches the schedule row`() {
    val fx = WorkflowFixtures(jdbc); fx.newScheduleRow(id)
    tx.execute { projector.project(id, st("open"), model.definitionVersionId, null, null) }
    tx.execute { projector.project(id, st("in_progress"), model.definitionVersionId, null, 1) }
    assertThat(jdbc.sql("SELECT revision FROM work_item_schedule WHERE work_item_id = ?").param(id).query(Long::class.java).single()).isEqualTo(1L)
}
```

- [ ] **Schritt 9: Test ausführen (testbox).** `./gradlew :app:integrationTest --tests "org.protrack.workflow.internal.JdbcStatusProjectorTest"`. Erwartet: Kompilierfehler, `StatusProjector`, `WorkflowStateStore`, `WorkflowFixtures` unbekannt.
- [ ] **Schritt 10: Kleinste Umsetzung.** `StatusProjector.kt`, `WorkflowState.kt`, `JdbcStatusProjector.kt`, `WorkflowStateStore.kt` (beide `@Component`), `WorkflowFixtures.kt`. `WorkflowStateStore.read` liest `work_item_workflow` mit Verbund auf `workflow_status` und baut `StatusDef` aus `registry.byVersion(definition_version_id)`.
- [ ] **Schritt 11: Tests ausführen.** Befehl aus Schritt 9 (testbox) und aus Schritt 7 (lokal). Erwartet: beide grün. Gegenprobe mit Rücknahme: in `WorkflowStateStore.kt` den Text `"UPDATE work_item_workflow SET status_id = null"` als Konstante einfügen; `only JdbcStatusProjector writes work_item_workflow` schlägt fehl und nennt `WorkflowStateStore.kt`; Konstante entfernen.
- [ ] **Schritt 12: Menschliche Prüfung vermerken (15.1).** `docs/nachweise/sicherheitspruefungen.md` anlegen, falls die Datei fehlt, mit der Kopfzeile aus den globalen Vorgaben. Eine Zeile für `StatusProjector` ergänzen; Prüfer und Datum trägt der Mensch ein, der `JdbcStatusProjector.kt` und die drei Tests gelesen hat. Ohne diese Zeile wird Aufgabe 19 nicht in `main` übernommen.
- [ ] **Schritt 13: Commit.** `git add` der fünf Dateien aus Schritt 10, `JdbcStatusProjectorTest.kt`, `StatusWriteSiteTest.kt`, `sicherheitspruefungen.md`, `stufe-0-ist-aufwand.md`, Nachricht `feat(workflow): schreibe status_id nur über den StatusProjector mit Revision`, Trailer `Reviewed-by: <Name des Prüfers>`. Der Commit bleibt auf dem Zweig der Spur, bis die Zeile aus Schritt 12 Prüfer und Datum trägt.

---

### Aufgabe 20: Variante B: `TableWorkflowRuntime`; Vertragstest mit 16 Fällen, darunter Nebenläufigkeit und Planzeile ohne Sperre (S0-6a)

**Dateien:**
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/WorkflowRuntime.kt` (`WorkflowRuntime`, `TransitionNotAllowedException`, `MigrationOutcome`)
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/ConditionCompiler.kt`
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/TableWorkflowRuntime.kt`
- Ändern: `app/src/main/kotlin/org/protrack/workflow/internal/JdbcWorkflowModelRegistry.kt`
- Ändern: `app/src/main/resources/application.yaml`
- Test: `app/src/test/kotlin/org/protrack/workflow/WorkflowRuntimeContract.kt` (abstrakt), `app/src/test/kotlin/org/protrack/workflow/TableWorkflowRuntimeContractTest.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/internal/JdbcWorkflowModelRegistryTest.kt` (ergänzen)
- Anlegen (Testhilfe): `app/src/test/kotlin/org/protrack/workflow/expression/MapConditionContext.kt`

**Schnittstellen:**
- Verbraucht: `StatusProjector`, `WorkflowStateStore`, `WorkflowModelRegistry` (Aufgabe 19); `ExpressionChecker`, `ExpressionEvaluator`, `ConditionContext`, `CheckResult` (Aufgaben 25 und 26).
- Liefert: `WorkflowRuntime`, `TransitionNotAllowedException`, `MigrationOutcome`. Signatur im Kopf, Abschnitt „Workflow-Modell und Laufzeit". Dazu:

```kotlin
package org.protrack.workflow.internal

class ConditionCompiler(checker: ExpressionChecker) {
    /** null, wenn die Transition keine Bedingung hat. Ergebnis je (definitionVersionId, TransitionKey) gemerkt. */
    fun compiled(model: WorkflowModel, transition: TransitionDef): Expr?
}

class TableWorkflowRuntime(
    store: WorkflowStateStore, registry: WorkflowModelRegistry, projector: StatusProjector,
    conditions: ConditionCompiler, evaluator: ExpressionEvaluator, tx: TransactionOperations,
) : WorkflowRuntime
```

```kotlin
package org.protrack.workflow.expression

class MapConditionContext(
    private val fields: Map<String, Any?> = emptyMap(), private val roles: Set<String> = emptySet(),
    override val now: Instant = Instant.parse("2026-12-04T11:00:00Z"), override val zone: ZoneId = ZoneId.of("Europe/Berlin"),
) : ConditionContext        // field(name) = fields[name], hasRole(key) = key in roles
```

Festlegungen: Die Bean `TableWorkflowRuntime` ist aktiv bei `protrack.workflow.runtime=b` oder fehlendem Wert (`@ConditionalOnProperty(name = ["protrack.workflow.runtime"], havingValue = "b", matchIfMissing = true)`). `application.yaml` erhält `protrack.workflow.runtime: ${PROTRACK_WORKFLOW_RUNTIME:b}`. Jede Methode läuft in `tx.execute { … }`; die Klasse trägt kein `@Transactional`, damit Tests sie von Hand zusammensetzen können. `variant = RuntimeVariant.B_ENGINE_ON_DEMAND`.

Prüfreihenfolge in `fire`, für beide Varianten gleich: (1) Zeile mit `store.read(id, forUpdate = true)` sperren; fehlt sie, `IllegalStateException`. (2) `revision != expectedRevision` → `RevisionConflictException("work_item_workflow", id, expectedRevision)`. (3) Schlüssel im Modell unbekannt → `UNKNOWN_TRANSITION`. (4) `from` ungleich aktuellem Status → `NOT_FROM_CURRENT_STATUS`. (5) `timerAfter != null` → `TIMER_ONLY`. (6) Bedingung falsch → `CONDITION_FALSE`. (7) `projector.project(…, expectedRevision)`. In Variante B erzwingt bis Aufgabe 24 kein Test die Sperre in Schritt (1); sie ist eine Entscheidung dieses Plans, damit A und B dieselbe Reihenfolge haben.

In dieser Aufgabe behandelt Variante B nur Modelle ohne Timer. `migrate` folgt in Aufgabe 23, Modelle mit Timer in Aufgabe 24; bis dahin wirft `migrate` `NotImplementedError` (`TODO()`). Eine eigene Klasse `TableWorkflowRuntimeTest` gibt es nicht; alle Fälle stehen im Vertragstest.

- [ ] **Schritt 1: Fehlschlagenden Test „Registry lehnt abgelehnte Bedingung ab" schreiben.** In `JdbcWorkflowModelRegistryTest`:

```kotlin
@Test fun `register rejects a model whose condition is outside the allowlist`() {
    val m = WorkflowTestModels.simple().let { s -> s.copy(transitions = s.transitions.map {
        if (it.key.value == "to_review") it.copy(condition = "\${runtimeService.deleteDeployment('x')}") else it }) }
    val e = assertThrows<InvalidWorkflowModelException> { registry.register(m, "<definitions/>") }
    assertThat(e.violations).containsExactly(ModelViolation(ModelRule.CONDITION_REJECTED, "to_review"))
    assertThat(count("workflow_definition WHERE id = ?", m.definitionId)).isEqualTo(0)
}
```

- [ ] **Schritt 2: Test ausführen (testbox).** `./gradlew :app:integrationTest --tests "org.protrack.workflow.internal.JdbcWorkflowModelRegistryTest"`. Erwartet: der neue Test schlägt fehl mit „Expecting code to raise a throwable".
- [ ] **Schritt 3: Kleinste Umsetzung.** `JdbcWorkflowModelRegistry` erhält `ExpressionChecker` im Konstruktor und prüft jede `condition` vor dem Schreiben (5.2: Das Deployment lehnt alles außerhalb der Positivliste ab).
- [ ] **Schritt 4: Test ausführen (testbox).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 5: Commit.** `git add JdbcWorkflowModelRegistry.kt JdbcWorkflowModelRegistryTest.kt`, Nachricht `feat(workflow): lehne Modelle mit unzulässiger Bedingung beim Registrieren ab`.

- [ ] **Schritt 6: Fehlschlagenden Vertragstest schreiben (Prüfschwerpunkt 2).** Alle Fälle stehen in der abstrakten Klasse, damit sie gegen A und B laufen. In dieser Aufgabe gibt es nur die Unterklasse für B; die für A entsteht in Aufgabe 21 und ist dort rot, bevor `EngineWorkflowRuntime` existiert.

```kotlin
package org.protrack.workflow

abstract class WorkflowRuntimeContract : PostgresTestBase() {
    @Autowired lateinit var runtime: WorkflowRuntime          // dazu registry, jdbc, tx: TransactionOperations, fixtures = WorkflowFixtures(jdbc)
    protected abstract val expectedVariant: RuntimeVariant
    /** Prüft, dass Tabelle und Laufzeit denselben Zustand zeigen. */
    protected abstract fun assertConsistent(workItemId: UUID)
    protected fun register(model: WorkflowModel)                 // registry.register(model, bpmnXml(model))
    protected open fun bpmnXml(model: WorkflowModel): String = "<definitions/>"     // ab Aufgabe 21: BpmnGenerator.toBpmnXml(model)
}

@TestPropertySource(properties = ["protrack.workflow.runtime=b", "flowable.async-executor-activate=false"])
class TableWorkflowRuntimeContractTest : WorkflowRuntimeContract()

// entsteht erst in Aufgabe 21:
@TestPropertySource(properties = ["protrack.workflow.runtime=a", "flowable.async-executor-activate=false"])
class EngineWorkflowRuntimeContractTest : WorkflowRuntimeContract()
```

`assertConsistent` in A: Ist der Status kein End-Status, hat die Instanz zum Business-Key genau einen Task mit `taskDefinitionKey == "status_" + status.key.value`, genau ein Kind-Token, und `processInstanceId` der Zeile ist die ID der Instanz. Ist er ein End-Status, gibt es keine Instanz und `processInstanceId` ist `null`. In B für Modelle ohne Timer: Es gibt keine Instanz zum Business-Key und `processInstanceId` ist `null`.

Vor jedem Test: `model = WorkflowTestModels.simple()`, `register(model)`, `id = fixtures.newWorkItem()`, `ctx = MapConditionContext(mapOf("estimate_min" to 30L), setOf("reviewer"))`. Jeder Test endet mit `assertConsistent(id)`.

| Testname | Ablauf | Zusicherung |
|---|---|---|
| `variant matches the configured property` | – | `runtime.variant == expectedVariant` |
| `state of an unknown ticket is null` | `runtime.state(UUID.randomUUID())` | `null` |
| `start sets the initial status with revision 1` | `start` | Status `open`, `revision == 1`, `definitionVersionId` des Modells |
| `starting a ticket twice fails and leaves one consistent state` | `start`, `start` | zweiter Aufruf wirft `RevisionConflictException` mit `expected == 0`; `state(id)!!.revision == 1` |
| `available transitions are the direct successors in model order` | `start` | Schlüssel `[start_work, discard]` |
| `available transitions hide a transition whose condition is false` | `start`, `fire(start_work, 1)` | mit `estimate_min = 0`: `[back]`; mit `estimate_min = 30`: `[to_review, back]` |
| `fire moves along the path open, in_progress, review, done` | `start_work`, `to_review`, `approve` mit Revision 1, 2, 3 | Status nacheinander `in_progress`, `review`, `done`; Revision am Ende 4; `processInstanceId == null` |
| `fire with a stale revision fails before any other check` | `start`, `fire(TransitionKey("nope"), 7, ctx)` | `RevisionConflictException` mit `resource == "work_item_workflow"`, `id`, `expected == 7`; Zustand unverändert |
| `fire of an unknown key is refused` | `start`, `fire(nope, 1)` | `TransitionNotAllowedException` mit `UNKNOWN_TRANSITION`, `workItemId == id`, `transition.value == "nope"` |
| `fire from the wrong status is refused` | `start`, `fire(approve, 1)` | `NOT_FROM_CURRENT_STATUS`; Revision bleibt 1 |
| `fire with a false condition is refused` | `start_work`, dann `to_review` mit `estimate_min = 0` | `CONDITION_FALSE`; Status `in_progress`, Revision 2 |
| `fire without the required role is refused` | bis `review`, dann `approve` mit `roles = emptySet()` | `CONDITION_FALSE`; Status `review` |
| `nothing can be fired from an end status` | `discard`, dann `fire(start_work, 2)` | `NOT_FROM_CURRENT_STATUS` |
| `fire on a ticket without workflow state fails` | `fire` ohne `start` | `IllegalStateException` |

Fälle 15 und 16, wörtlich:

```kotlin
@Test fun `two concurrent transitions on one ticket - exactly one wins`() {
    repeat(50) {
        val ticket = fixtures.newWorkItem(); runtime.start(ticket, model)
        val go = CountDownLatch(1); val pool = Executors.newFixedThreadPool(2)
        val results = listOf("start_work", "discard").map { key ->
            pool.submit<Result<WorkflowState>> { go.await(); runCatching { runtime.fire(ticket, TransitionKey(key), 1, ctx) } }
        }
        go.countDown()
        val done = results.map { it.get(10, TimeUnit.SECONDS) }; pool.shutdown()
        assertThat(done.count { it.isSuccess }).isEqualTo(1)
        assertThat(done.single { it.isFailure }.exceptionOrNull()).isInstanceOf(RevisionConflictException::class.java)
        val winner = done.single { it.isSuccess }.getOrThrow()
        assertThat(runtime.state(ticket)).isEqualTo(winner)
        assertThat(winner.revision).isEqualTo(2L)
        assertConsistent(ticket)
    }
}

@Test fun `a transition neither waits for a lock on the schedule row nor writes it`() {
    runtime.start(id, model); fixtures.newScheduleRow(id)
    val locked = CountDownLatch(1); val release = CountDownLatch(1)
    val holder = thread { tx.execute {
        jdbc.sql("SELECT 1 FROM work_item_schedule WHERE work_item_id = ? FOR UPDATE").param(id).query(Int::class.java).single()
        locked.countDown(); release.await(20, TimeUnit.SECONDS) } }
    locked.await()
    try {
        assertTimeoutPreemptively(Duration.ofSeconds(5)) { runtime.fire(id, TransitionKey("start_work"), 1, ctx) }
    } finally { release.countDown(); holder.join() }
    assertThat(jdbc.sql("SELECT revision FROM work_item_schedule WHERE work_item_id = ?").param(id).query(Long::class.java).single()).isEqualTo(1L)
}
```

- [ ] **Schritt 7: Test ausführen (testbox).** `./gradlew :app:integrationTest --tests "org.protrack.workflow.TableWorkflowRuntimeContractTest"`. Erwartet: Kompilierfehler, `WorkflowRuntime`, `TableWorkflowRuntime`, `MapConditionContext` unbekannt. Zwischenstand, um jeden Zweig rot zu sehen: `WorkflowRuntime.kt`, `MapConditionContext.kt` und eine Klasse `TableWorkflowRuntime`, deren Methoden alle `TODO()` aufrufen. Derselbe Befehl zeigt dann jeden der 16 Vertragsfälle außer `variant matches the configured property` rot mit `NotImplementedError`, auch die Fälle 15 und 16.
- [ ] **Schritt 8: Kleinste Umsetzung.** `ConditionCompiler.kt`, die Rümpfe in `TableWorkflowRuntime.kt` (außer `migrate`), Eintrag in `application.yaml`, `assertConsistent` in `TableWorkflowRuntimeContractTest`. `ConditionCompiler.compiled` wirft `IllegalStateException`, wenn der Prüfer `Rejected` liefert; das kann nach Schritt 3 nur bei einem Fehler der Registry eintreten.
- [ ] **Schritt 9: Test ausführen (testbox).** Gleicher Befehl. Erwartet: grün, 16 Fälle.
- [ ] **Schritt 10: Commit.** `git add WorkflowRuntime.kt ConditionCompiler.kt TableWorkflowRuntime.kt application.yaml MapConditionContext.kt WorkflowRuntimeContract.kt TableWorkflowRuntimeContractTest.kt stufe-0-ist-aufwand.md`, Nachricht `feat(workflow): baue Variante B mit Zustand in work_item_workflow`.

---

### Aufgabe 21: Variante A: BPMN-Erzeugung aus `WorkflowModel` und `EngineWorkflowRuntime` (S0-6a)

**Dateien:**
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/BpmnGenerator.kt`
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/EngineInstances.kt`
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/EngineWorkflowRuntime.kt`
- Ändern: `app/src/main/resources/application.yaml` (nur falls ein Wert aus Schritt 9 fehlt)
- Test: `app/src/test/kotlin/org/protrack/workflow/internal/BpmnGeneratorTest.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/internal/EngineWorkflowRuntimeTest.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/EngineWorkflowRuntimeContractTest.kt`; Ändern: `app/src/test/kotlin/org/protrack/workflow/WorkflowRuntimeContract.kt` (`bpmnXml`)

**Schnittstellen:**
- Verbraucht: getragene Versionskombination und Engine-Start (Aufgabe 3); `ProTrackExpressionManager` und `EngineExpressionConfigurer` (Aufgabe 27, seit Welle 1 in `main`): Die Engine wertet den Auswahlausdruck nur über diesen Manager aus, und die erzeugte BPMN muss damit laufen; `StatusProjector`, `WorkflowStateStore`, `WorkflowModelRegistry` (Aufgabe 19); `ConditionCompiler`, `WorkflowRuntimeContract` (Aufgabe 20); `ExpressionEvaluator` (Aufgabe 26).
- Liefert:

```kotlin
package org.protrack.workflow.internal

object BpmnGenerator {
    const val NAMESPACE = "https://protrack.org/bpmn"
    const val SELECTOR_VARIABLE = "protrack_transition"
    fun processKey(model: WorkflowModel): String              // "wf_" + definitionId ohne Bindestriche
    fun toBpmnXml(model: WorkflowModel): String
}

class EngineInstances(runtimeService: RuntimeService, taskService: TaskService, repositoryService: RepositoryService, managementService: ManagementService) {
    fun ensureDeployed(model: WorkflowModel): String           // Flowable-ID der Prozessdefinition; Deployment-Key = definitionVersionId
    fun start(workItemId: UUID, model: WorkflowModel): String  // processInstanceId; Business-Key = workItemId.toString()
    fun complete(processInstanceId: String, transition: TransitionKey)
    fun exists(processInstanceId: String): Boolean
}

class EngineWorkflowRuntime(
    store: WorkflowStateStore, registry: WorkflowModelRegistry, projector: StatusProjector,
    conditions: ConditionCompiler, evaluator: ExpressionEvaluator, tx: TransactionOperations, engine: EngineInstances,
) : WorkflowRuntime
```

Zu prüfende API (Jar `flowable-engine-8.0.0.jar`, sofern nicht anders genannt):

| Zweck | Angenommener Aufruf | Klasse | Belegt |
|---|---|---|---|
| Instanz starten | `runtimeService.createProcessInstanceBuilder().processDefinitionId(id).businessKey(key).start()` | `org.flowable.engine.RuntimeService`, `org.flowable.engine.runtime.ProcessInstanceBuilder` | ja, `javap` 2026-12-06: `createProcessInstanceBuilder()`, `processDefinitionId(String)`, `businessKey(String)`, `start()` |
| Task mit transienter Variable schließen | `taskService.complete(taskId, null, mapOf("protrack_transition" to key))`; der dritte Parameter sind transiente Variablen | `org.flowable.engine.TaskService` | ja, mit Einschränkung: `complete(String, Map, Map)` besteht; daneben `complete(String, String, Map)` (Benutzer-ID), deshalb ist `null` in Kotlin mehrdeutig und wird als `null as Map<String, Any>?` geschrieben. Dass der dritte Parameter transient ist, belegt der Test `an open ticket costs one token, …` (0 Zeilen `act_ru_variable`) |
| Deployment mit Schlüssel | `repositoryService.createDeployment().key(k).addString(name, xml).deploy()`, `createDeploymentQuery().deploymentKey(k)` | `org.flowable.engine.repository.DeploymentBuilder`, `DeploymentQuery` | ja, `javap`: `key(String)`, `addString(String, String)`, `deploy()`, `deploymentKey(String)` |
| Kind-Token zählen | `runtimeService.createExecutionQuery().processInstanceId(pid).onlyChildExecutions()` | `org.flowable.engine.runtime.ExecutionQuery` | ja, `javap`: `processInstanceId(String)`, `onlyChildExecutions()` |
| History-Level lesen | `processEngineConfiguration.historyLevel == HistoryLevel.NONE` | `org.flowable.engine.impl.cfg.ProcessEngineConfigurationImpl` | ja, `getHistoryLevel()` ist in der Oberklasse `org.flowable.engine.ProcessEngineConfiguration` deklariert; `HistoryLevel` liegt in `org.flowable.common.engine.impl.history` (Jar `flowable-engine-common-8.0.0.jar`) |
| Eigenschaften | `flowable.history-level`, `flowable.check-process-definitions`, `flowable.async-executor-activate` | `org.flowable.spring.boot.FlowableProperties` im Jar `flowable-spring-boot-autoconfigure-8.0.0.jar` | ja, `javap`: Felder `historyLevel`, `checkProcessDefinitions`, `asyncExecutorActivate` mit Getter und Setter |

Festlegungen zur BPMN-Form (5.1, 5.4), verbindlich für beide Varianten:

- Wurzel `definitions` mit `targetNamespace="https://protrack.org/bpmn"` und Präfix `protrack` für denselben Namensraum. Ein `process` mit `id = processKey(model)` und `isExecutable="true"`.
- `startEvent id="start"`, `sequenceFlow id="start_flow"` nach `status_<initial>`.
- Status, der kein End-Status ist: `userTask id="status_<key>" protrack:status="<key>"`, ohne `name`, ohne Bearbeiter, ohne Kandidaten.
- End-Status: `endEvent id="status_<key>" protrack:status="<key>"`.
- Hat ein Status mindestens eine Transition ohne Timer: `sequenceFlow id="to_gw_<key>"` von `status_<key>` nach `exclusiveGateway id="gw_<key>"`. Je Transition ein `sequenceFlow id="tr_<transitionKey>"` vom Gateway nach `status_<to>` mit dem Bedingungstext `${protrack_transition == '<transitionKey>'}`.
- Die Bedingung einer Transition (`TransitionDef.condition`) steht nie im BPMN. Beide Varianten werten sie vor dem Aufruf der Engine mit `ExpressionEvaluator` aus.
- Timer-Transitionen erzeugt erst Aufgabe 24.

Wahl der Transition in der Engine: `EngineInstances.complete` schließt den einen offenen Task der Instanz und übergibt den Schlüssel als transiente Variable `protrack_transition`. Sie wird nicht gespeichert und enthält keine Ticket-Daten. Den Bedingungstext liest schon in dieser Aufgabe der eigene `ProTrackExpressionManager` aus Aufgabe 27. Seit Commit `f905b3f` ist er über `EngineExpressionConfigurer` (`@Component`) in jedem Kontext aktiv. Er kennt genau diese Form und liest `variableContainer.getVariable("protrack_transition")`. Ob die Engine darüber auch die transiente Variable liefert, ist noch nicht belegt (Aufgabe 27, Festlegung zu den übrigen Methoden); das zeigen erst die Vertragstests in Schritt 10. Eine Änderung am Expression-Manager ist sicherheitskritisch und braucht die menschliche Prüfung aus Aufgabe 27, Schritt 16.

`EngineWorkflowRuntime` ist aktiv bei `protrack.workflow.runtime=a`. `variant = RuntimeVariant.A_ALWAYS_ENGINE`. `start`: `engine.start`, dann `projector.project(id, initial, version, processInstanceId, null)`. `fire`: Prüfreihenfolge (1) bis (6) aus Aufgabe 20, dann `engine.complete`, dann `projector.project`, mit `processInstanceId = null`, wenn das Ziel ein End-Status ist. `migrate` wirft bis Aufgabe 23 `NotImplementedError`.

- [ ] **Schritt 1: API an Flowable 8.0.0 prüfen.** Jede Zeile der Tabelle „Zu prüfende API" mit `javap` nachschlagen und die Spalte „Belegt" füllen.
- [ ] **Schritt 2: Fehlschlagenden Test für die BPMN-Erzeugung schreiben.** `BpmnGeneratorTest`, ohne Datenbank. `m = WorkflowTestModels.simple(UUID.fromString("0193a5e0-0000-7000-8000-000000000001"))`. Der Test liest `BpmnGenerator.toBpmnXml(m)` mit `javax.xml.parsers.DocumentBuilderFactory` (namensraumbewusst); `byId` und `byTag` sind Hilfen der Testdatei.

| Testname | Zusicherung |
|---|---|
| `process key is derived from the definition id` | `processKey(m) == "wf_0193a5e0000070008000000000000001"`; das eine `process`-Element trägt diese `id` und `isExecutable == "true"` |
| `every open status is a user task and every end status an end event` | `userTask`-IDs genau `[status_open, status_in_progress, status_review]`; `endEvent`-IDs genau `[status_done]`; `byId("status_review").getAttributeNS(NAMESPACE, "status") == "review"`, ebenso `done` |
| `start flow leads to the initial status` | `start_flow`: `sourceRef == "start"`, `targetRef == "status_open"` |
| `each transition is a flow from the gateway of its source status with a selector condition` | `tr_to_review`: `sourceRef == "gw_in_progress"`, `targetRef == "status_review"`, Textinhalt `${protrack_transition == 'to_review'}`; `to_gw_in_progress`: `sourceRef == "status_in_progress"`; genau 10 `sequenceFlow` (`start_flow`, drei `to_gw_*`, sechs `tr_*`) |
| `ticket conditions never reach the BPMN` | das XML enthält weder `field.estimate_min` noch `hasRole` |
| `user tasks carry no assignee, candidates, name or listeners` | jeder `userTask` hat genau 2 Attribute (`id`, `protrack:status`) und 0 Kindknoten |

- [ ] **Schritt 3: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.workflow.internal.BpmnGeneratorTest"`. Erwartet: Kompilierfehler, `BpmnGenerator` unbekannt.
- [ ] **Schritt 4: Kleinste Umsetzung.** `BpmnGenerator.kt`. XML mit `javax.xml.stream.XMLStreamWriter` schreiben, nicht durch Zusammensetzen von Text.
- [ ] **Schritt 5: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 6: Commit.** `git add BpmnGenerator.kt BpmnGeneratorTest.kt` und die Plandatei, Nachricht `feat(workflow): erzeuge BPMN 2.0 aus dem WorkflowModel`.

- [ ] **Schritt 7: Fehlschlagenden Test für Variante A schreiben.** `EngineWorkflowRuntimeTest : PostgresTestBase()` mit `@TestPropertySource(properties = ["protrack.workflow.runtime=a", "flowable.async-executor-activate=false"])`. Vor jedem Test: `model = WorkflowTestModels.simple()`, `registry.register(model, BpmnGenerator.toBpmnXml(model))`, `id = fixtures.newWorkItem()`. `rows(tail, arg)` zählt mit `SELECT count(*) FROM <tail>`; das ist Testcode und fällt nicht unter die Besitzprüfung.

```kotlin
@Test fun `engine runs with history level none`() {             // Prüftest der Konfiguration aus Aufgabe 3, erwartet grün; Gegenprobe in Schritt 10
    assertThat(processEngineConfiguration.historyLevel).isEqualTo(HistoryLevel.NONE)
}

@Test fun `an open ticket costs one token, one task, no variables, no identity links, no history`() {
    val pid = runtime.start(id, model).processInstanceId!!
    runtime.fire(id, TransitionKey("start_work"), 1, MapConditionContext())
    assertThat(runtimeService.createExecutionQuery().processInstanceId(pid).onlyChildExecutions().count()).isEqualTo(1)
    assertThat(rows("act_ru_execution WHERE proc_inst_id_ = ?", pid)).isEqualTo(2)       // Wurzel und Token
    assertThat(taskService.createTaskQuery().processInstanceId(pid).list().map { it.taskDefinitionKey }).containsExactly("status_in_progress")
    assertThat(rows("act_ru_variable WHERE proc_inst_id_ = ?", pid)).isEqualTo(0)
    assertThat(rows("act_ru_identitylink WHERE proc_inst_id_ = ?", pid)).isEqualTo(0)
    assertThat(rows("act_ru_actinst WHERE proc_inst_id_ = ?", pid)).isEqualTo(0)
    assertThat(rows("act_hi_procinst WHERE proc_inst_id_ = ?", pid)).isEqualTo(0)
    assertThat(rows("act_hi_taskinst WHERE proc_inst_id_ = ?", pid)).isEqualTo(0)
}
```

| Testname | Ablauf | Zusicherung |
|---|---|---|
| `start creates one instance with the work item as business key` | `start` | Status `open`, Revision 1; die Instanz zum Business-Key `id.toString()` hat die ID `processInstanceId` und den Prozessschlüssel `BpmnGenerator.processKey(model)` |
| `an end status ends the instance and clears the instance id` | `start`, `fire(discard, 1)` | `status.isEnd`; `processInstanceId == null`; 0 Instanzen und 0 Zeilen `act_ru_execution` zur alten ID |
| `a second version of the same definition gets its own deployment` | `simpleV2(model)` registrieren; je ein Ticket auf `model` und `v2` starten | je genau 1 Deployment mit dem Schlüssel der jeweiligen `definitionVersionId`; das zweite Ticket steht auf `v2` |

Im selben Schritt entsteht `EngineWorkflowRuntimeContractTest` (Signatur in Aufgabe 20) mit `assertConsistent` für A, und `WorkflowRuntimeContract.bpmnXml` liefert ab jetzt `BpmnGenerator.toBpmnXml(model)`. Damit laufen die 16 Vertragsfälle gegen A, bevor `EngineWorkflowRuntime` existiert.

Die Vorgabe „höchstens eine Execution" aus 5.5 wird als „ein Token" geprüft; Flowable führt je Instanz zwei Zeilen in `act_ru_execution`. Weicht der Zähler von `act_ru_actinst` oder `act_ru_execution` vom erwarteten Wert ab, wird der gemessene Wert in den Test geschrieben und in `docs/nachweise/migration-fehlerfaelle.md` (Aufgabe 23) unter „Zeilen je offenem Ticket" vermerkt; er geht in Bedingung (2) der Regel aus 5.5 ein.

- [ ] **Schritt 8: Test ausführen (testbox).** `./gradlew :app:integrationTest --tests "org.protrack.workflow.internal.EngineWorkflowRuntimeTest" --tests "org.protrack.workflow.*ContractTest"`. Erwartet: Kompilierfehler, `EngineWorkflowRuntime` unbekannt. Zwischenstand wie in Aufgabe 20: eine Klasse `EngineWorkflowRuntime`, deren Methoden `TODO()` aufrufen. Dann sind in der Unterklasse für A alle Fälle außer `variant matches the configured property` rot mit `NotImplementedError`, auch die Fälle 15 und 16; die Unterklasse für B bleibt grün.
- [ ] **Schritt 9: Kleinste Umsetzung.** `EngineInstances.kt` (`@Component`; `ensureDeployed` ist `@Synchronized`, sucht zuerst das Deployment mit dem Schlüssel und deployt sonst `BpmnGenerator.toBpmnXml(model)` als Ressource `<processKey>.bpmn20.xml`), `EngineWorkflowRuntime.kt`. `application.yaml` muss `flowable.history-level: none` und `flowable.check-process-definitions: false` enthalten; fehlt ein Wert aus Aufgabe 3, wird er hier ergänzt.
- [ ] **Schritt 10: Test ausführen (testbox).** Gleicher Befehl. Erwartet: grün, beide Unterklassen des Vertragstests mit je 16 Fällen. Ein Fall, der nur in einer Variante rot ist, ist eine Abweichung zwischen A und B: Die betroffene Laufzeit wird geändert, der Vertragstest wird nicht je Variante verzweigt. Gegenprobe mit Rücknahme: `flowable.history-level: full` setzen; `engine runs with history level none` und die Zähler zu `act_hi_*` sind rot; zurücknehmen.
- [ ] **Schritt 11: Commit.** `git add EngineInstances.kt EngineWorkflowRuntime.kt application.yaml EngineWorkflowRuntimeTest.kt EngineWorkflowRuntimeContractTest.kt WorkflowRuntimeContract.kt stufe-0-ist-aufwand.md`, Nachricht `feat(workflow): baue Variante A mit einer Flowable-Instanz je Ticket`.

---

### Aufgabe 22: Gegenproben zur Status-Invariante (Nebenläufigkeit, Planzeile ohne Sperre) für A und B (S0-6a)

**Dateien:**
- Ändern: `docs/nachweise/stufe-0-ist-aufwand.md`
- Ändern nur bei einem Befund: `app/src/main/kotlin/org/protrack/workflow/internal/EngineWorkflowRuntime.kt`, `…/TableWorkflowRuntime.kt`

**Schnittstellen:**
- Verbraucht: `WorkflowRuntimeContract` mit beiden Unterklassen und den Fällen 15 und 16 (Aufgaben 20 und 21); `WorkflowStateStore`.
- Liefert: den Beleg, dass die Fälle 15 und 16 die Sperre der Zeile und das Fernbleiben von der Planzeile wirklich prüfen. Kein neuer Code.

- [ ] **Schritt 1: Ausgangslage prüfen (testbox).** `./gradlew :app:integrationTest --tests "org.protrack.workflow.*ContractTest"`. Erwartet: grün, zweimal 16 Fälle. Ist ein Fall rot, wird er in Aufgabe 20 oder 21 behoben, nicht hier.
- [ ] **Schritt 2: Gegenprobe Sperre der Zeile, mit Rücknahme (testbox).** In `WorkflowStateStore.read` vorübergehend `FOR UPDATE` weglassen, gleicher Befehl. Erwartet: `two concurrent transitions on one ticket - exactly one wins` ist in Variante A rot, weil der Verlierer mit einer Ausnahme der Engine statt mit `RevisionConflictException` endet. In B bleibt er grün, weil die Revisionsprüfung des Projectors den Verlierer abfängt. Bleibt er auch in A grün, erzwingt kein Test die Sperre: Stopp und Befund an den Prüfer. Änderung zurücknehmen.
- [ ] **Schritt 3: Gegenprobe Planzeile, mit Rücknahme (testbox).** In `fire` beider Laufzeiten vorübergehend vor der Projektion `SELECT 1 FROM work_item_schedule WHERE work_item_id = :id FOR UPDATE` ausführen, gleicher Befehl. Erwartet: `a transition neither waits for a lock on the schedule row nor writes it` ist in beiden Varianten rot mit Zeitüberschreitung nach 5 Sekunden. Änderung zurücknehmen.
- [ ] **Schritt 4: Dreifacher Lauf (testbox).** Befehl aus Schritt 1 dreimal hintereinander. Erwartet: jedes Mal grün. Ist ein Lauf rot, wird die Sperre in der betroffenen Laufzeit vor jede Prüfung und vor den Aufruf der Engine gezogen und Schritt 4 wiederholt.
- [ ] **Schritt 5: Commit.** `git add stufe-0-ist-aufwand.md` und geänderte Laufzeitdateien, Nachricht `test(workflow): belege die Status-Invariante durch Gegenproben`. Der Nachrichtentext nennt je Gegenprobe die gesehene Fehlermeldung. `git status --porcelain` zeigt danach keine Reste der Gegenproben.

---

### Aufgabe 23: Migrationsauftrag für einfache Workflows: Blocker, Stapel, `MigrationErrorCasesTest` (S0-6a)

**Dateien:**
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/WorkflowMigrationJob.kt` (`MigrationReport`, `WorkflowMigrationJob`)
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/BatchWorkflowMigrationJob.kt`
- Ändern: `app/src/main/kotlin/org/protrack/workflow/internal/TableWorkflowRuntime.kt`, `…/EngineWorkflowRuntime.kt`, `…/EngineInstances.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/WorkflowRuntimeContract.kt` (ergänzen)
- Test: `app/src/test/kotlin/org/protrack/workflow/MigrationErrorCasesTest.kt`
- Anlegen: `docs/nachweise/migration-fehlerfaelle.md`

**Schnittstellen:**
- Verbraucht: beide Laufzeiten und der Vertragstest (Aufgaben 20 bis 22).
- Liefert: `WorkflowRuntime.migrate`, `MigrationReport`, `WorkflowMigrationJob`. Signatur im Kopf, Abschnitt „Workflow-Modell und Laufzeit". Dazu:

```kotlin
package org.protrack.workflow.internal

class BatchWorkflowMigrationJob(runtime: WorkflowRuntime, jdbc: JdbcClient) : WorkflowMigrationJob

// Ergänzung in EngineInstances (Konstruktor erhält zusätzlich ProcessMigrationService):
fun migrate(processInstanceId: String, target: WorkflowModel, from: StatusKey, to: StatusKey)
```

Zu prüfende API (Jar `flowable-engine-8.0.0.jar`):

| Zweck | Angenommener Aufruf | Klasse | Belegt |
|---|---|---|---|
| Instanz auf andere Prozessdefinition umstellen | `processMigrationService.createProcessInstanceMigrationBuilder().migrateToProcessDefinition(definitionId).addActivityMigrationMapping(ActivityMigrationMapping.createMappingFor("status_<from>", "status_<to>")).migrate(processInstanceId)` | `org.flowable.engine.ProcessMigrationService`, `org.flowable.engine.migration.ProcessInstanceMigrationBuilder`, `org.flowable.engine.migration.ActivityMigrationMapping` | ja, `javap` 2026-12-06: `createProcessInstanceMigrationBuilder()`, `migrateToProcessDefinition(String)`, `addActivityMigrationMapping(ActivityMigrationMapping)`, `migrate(String)`; `createMappingFor(String, String)` ist statisch und liefert `ActivityMigrationMapping$OneToOneMapping` |

Festlegungen zu `WorkflowRuntime.migrate`, in dieser Reihenfolge geprüft, alles in einer Transaktion je Ticket, die Engine-Aufruf und Projektion umschließt:

1. Keine Zeile für das Ticket → `IllegalStateException`.
2. `target.definitionId` ungleich der Definition der aktuellen Version → `IllegalArgumentException`. Der Wechsel zwischen Definitionen gehört nicht zu Stufe 0.
3. Aktuelle Version gleich `target.definitionVersionId` → `UNCHANGED`.
4. Ziel-Status = `statusMapping[aktuell] ?: aktuell`. Fehlt er in `target` → `BLOCKED_STATUS_MISSING`.
4a. Ist der Ziel-Status ein End-Status → `BLOCKED_END_STATUS`; das Ticket bleibt unverändert und steht in `blocked` (Festlegung 2026-12-07, Entscheidung des Auftraggebers im Chat: Ein Ticket schließt man über eine Transition, nicht über eine Migration; sonst entstünde eine Zeile im End-Status mit `process_instance_id`). Tests: Vertragstests `migrate blocks when the mapping points to an end status of the target`, `job blocks tickets mapped to an end status and migrates the others`, `migrate with a timer workflow blocks when the mapping points to an end status`; Fehlerfall F6 in `MigrationErrorCases`.
5. Hat das Ticket eine Instanz mit ausführbarem Job → `BLOCKED_ACTIVE_JOBS`. Diese Prüfung entsteht erst in Aufgabe 24 zusammen mit ihrem Test, weil ein Ticket eines Modells ohne Timer keinen Job haben kann.
6. Sonst Umstellung: in A `engine.migrate` auf die Prozessdefinition aus `ensureDeployed(target)`, dann der `StatusProjector`; in B nur der `StatusProjector`. Ergebnis `MIGRATED`.

Jeder andere Fehler verlässt `migrate` als Ausnahme. `BatchWorkflowMigrationJob.run` liest die offenen Tickets der Ausgangsversion stapelweise nach `work_item_id` aufsteigend (`… WHERE w.definition_version_id = :from AND NOT s.is_end AND w.work_item_id > :after ORDER BY w.work_item_id LIMIT :batchSize`), ruft je Ticket `runtime.migrate` und zählt eine Ausnahme als `FAILED`. Tickets in einem End-Status bleiben auf der alten Version (5.8: „auf N offene Tickets anwenden"). `blocked` enthält die Tickets mit `BLOCKED_STATUS_MISSING`, `BLOCKED_END_STATUS` (seit 2026-12-07, Festlegung 4a) und `BLOCKED_ACTIVE_JOBS`, `failed` die mit `FAILED`, beide in Lesereihenfolge. `byOutcome` enthält nur Ergebnisse mit Anzahl größer 0.

- [ ] **Schritt 1: API an Flowable 8.0.0 prüfen.** Tabelle „Zu prüfende API" mit `javap` nachschlagen, Spalte „Belegt" füllen.
- [ ] **Schritt 2: Fehlschlagende Vertragstests für `migrate` schreiben.** In `WorkflowRuntimeContract`. Vorbereitung: `v2 = WorkflowTestModels.simpleV2(model)`, `register(v2)`. `moveToReview(id)` startet das Ticket und feuert `start_work` und `to_review`. Jeder Test endet mit `assertConsistent(id)`.

| Testname | Ablauf | Zusicherung |
|---|---|---|
| `migrate moves an open ticket to the new version and keeps its status` | `start`, `start_work`, `migrate(id, v2, emptyMap())` | `MIGRATED`; Version `v2`, Status `in_progress`, Revision 3; danach liefert `fire(finish, 3)` den Status `done` |
| `migrate blocks a ticket whose status is missing in the target` | `moveToReview`, `migrate(id, v2, emptyMap())` | `BLOCKED_STATUS_MISSING`; Version von `model`, Status `review`, Revision 3 |
| `migrate applies the status mapping` | `moveToReview`, Zuordnung `review → in_progress` | `MIGRATED`; Status `in_progress` |
| `migrate blocks when the mapping points to a status the target lacks` | `moveToReview`, Zuordnung `review → review` | `BLOCKED_STATUS_MISSING` |
| `migrate to the current version is unchanged` | `start`, `migrate(id, model, emptyMap())` | `UNCHANGED`; Revision 1 |

- [ ] **Schritt 3: Test ausführen (testbox).** `./gradlew :app:integrationTest --tests "org.protrack.workflow.*ContractTest"`. Erwartet: die fünf neuen Tests schlagen in beiden Varianten mit `NotImplementedError` fehl.
- [ ] **Schritt 4: Kleinste Umsetzung.** `migrate` in beiden Laufzeiten nach den Festlegungen 1 bis 4 und 6; `migrate` in `EngineInstances`.
- [ ] **Schritt 5: Test ausführen (testbox).** Gleicher Befehl. Erwartet: grün in beiden Varianten, je 21 Fälle.
- [ ] **Schritt 6: Commit.** `git add TableWorkflowRuntime.kt EngineWorkflowRuntime.kt EngineInstances.kt WorkflowRuntimeContract.kt` und die Plandatei, Nachricht `feat(workflow): stelle ein Ticket mit Blockern auf eine neue Version um`.

- [ ] **Schritt 7: Fehlschlagende Tests für den Stapelauftrag und die Fehlerfälle schreiben (Bedingung 3 der Regel aus 5.5, Prüfschwerpunkt 5).** Beide Testgruppen entstehen vor `BatchWorkflowMigrationJob`. Jeder Test nutzt ein frisch registriertes Modell, damit nur seine Tickets auf der Ausgangsversion stehen.

In `WorkflowRuntimeContract`; `job` ist die Bean `WorkflowMigrationJob`:

| Testname | Ablauf | Zusicherung |
|---|---|---|
| `job migrates all open tickets in batches and reports blockers` | 1 201 Tickets in `open`, eines in `review`, eines über `discard` geschlossen; `job.run(model.definitionVersionId, v2, emptyMap(), batchSize = 500)` | `total == 1_202`; `byOutcome == mapOf(MIGRATED to 1_201, BLOCKED_STATUS_MISSING to 1)`; `blocked` ist genau das Ticket in `review`; `failed` leer; alle 1 201 stehen auf `v2`; das Ticket in `review` und das geschlossene stehen auf der alten Version |
| `job terminates when blocked tickets stay on the old version` | 5 Tickets in `review`; `job.run(…, batchSize = 2)` in `assertTimeoutPreemptively(Duration.ofSeconds(30))` | `total == 5`; `blocked` hat 5 Einträge |

`MigrationErrorCasesTest.kt` enthält die abstrakte Klasse `MigrationErrorCases : PostgresTestBase()` und die Unterklassen `MigrationErrorCasesVariantATest` (`protrack.workflow.runtime=a`) und `MigrationErrorCasesVariantBTest` (`protrack.workflow.runtime=b`). Jede Testmethode ist ein Fehlerfall nach der Zählregel im Kopf, Abschnitt „Workflow-Modell und Laufzeit". Gemeinsame Fälle stehen in der Basisklasse, der Fall nur einer Variante in ihrer Unterklasse. Alle Fälle nutzen Modelle ohne Timer und rufen `job.run(model.definitionVersionId, target, mapping)`.

| Nr. | Testmethode | Auslöser im Test | Erwartung | Variante | Begründung, warum eigener Fall |
|---|---|---|---|---|---|
| F1 | `F1 status is missing in the target and not mapped` | Ticket in `review`, Ziel `v2`, keine Zuordnung | `BLOCKED_STATUS_MISSING`, Ticket in `blocked`, Zeile unverändert | A, B | Auslöser ist das Zielmodell |
| F2 | `F2 mapping points to a status the target lacks` | wie F1 mit Zuordnung `review → review` | wie F1 | A, B | Auslöser ist eine fehlerhafte Zuordnung des Aufrufers, nicht das Modell; der Betreiber behebt ihn anders als F1 |
| F3 | `F3 ticket is changed during the run` | `FailingProjector`, der für das zweite von fünf Tickets `RevisionConflictException` wirft | `FAILED`, Ticket in `failed`, alte Version; die übrigen vier sind `MIGRATED`; danach `assertAfterFailure(ticket)` | A, B | Auslöser liegt außerhalb des Auftrags (gleichzeitige Änderung) und trifft ein einzelnes Ticket |
| F4 | `F4 target belongs to another definition` | drei Tickets; `target = WorkflowTestModels.simple()` mit neuer `definitionId`, registriert | `byOutcome == mapOf(FAILED to 3)`, keine Zeile geändert | A, B | Auslöser ist eine falsche Zielangabe und trifft alle Tickets |
| F5 | `F5 row points to an instance the engine does not have` | `runtimeService.deleteProcessInstance(pid, "test")` am Ticket vorbei | `FAILED`, Ticket in `failed`, Zeile unverändert | nur A | Nur A liest beim Umstellen einen zweiten Speicherort. In B gibt es bei Modellen ohne Timer keine Instanz. Der Test löst den Fall durch einen Eingriff an der Laufzeit vorbei aus; ob er zählt, entscheidet der Auftraggeber (E2). |
| F6 | `F6 mapping points to an end status of the target` | Ticket in `open`, Ziel `v2`, Zuordnung `open → done` (End-Status) | `BLOCKED_END_STATUS`, Ticket in `blocked`, Zeile unverändert | A, B | Nachtrag 2026-12-07 (Festlegung 4a): Auslöser ist eine Zuordnung auf einen End-Status; ein Ticket schließt man über eine Transition, nicht über eine Migration |

Das Double ist eine kleine Klasse in der Testdatei: `class FailingProjector(private val delegate: StatusProjector, private val failFor: Set<UUID>, private val error: () -> RuntimeException) : StatusProjector`. Tickets legt die Bean `runtime` an. Nur der Auftrag in F3 läuft über eine von Hand gebaute Laufzeit: `TableWorkflowRuntime(store, registry, FailingProjector(…), conditions, evaluator, tx)` beziehungsweise `EngineWorkflowRuntime(…, engine)`, dann `BatchWorkflowMigrationJob(runtime, jdbc)`.

`assertAfterFailure(ticket)` ist in der Basisklasse leer. `MigrationErrorCasesVariantATest` überschreibt sie mit der Zusatz-Zusicherung zu F3 („in A zusätzlich: Instanz steht auf der alten Prozessdefinition"). Sie ist kein eigener Fall:

```kotlin
val pid = store.read(ticket, false)!!.processInstanceId!!
val pi = runtimeService.createProcessInstanceQuery().processInstanceId(pid).singleResult()
assertThat(repositoryService.createProcessDefinitionQuery().processDefinitionId(pi.processDefinitionId).singleResult().deploymentId)
    .isEqualTo(repositoryService.createDeploymentQuery().deploymentKey(model.definitionVersionId.toString()).singleResult().id)
```

- [ ] **Schritt 8: Test ausführen (testbox).** `./gradlew :app:integrationTest --tests "org.protrack.workflow.*ContractTest" --tests "org.protrack.workflow.MigrationErrorCases*"`. Erwartet: Kompilierfehler, `WorkflowMigrationJob` und `BatchWorkflowMigrationJob` unbekannt. Zwischenstand: `WorkflowMigrationJob.kt` und ein `BatchWorkflowMigrationJob`, dessen `run` `TODO()` aufruft; dann sind die zwei Auftragsfälle und F1 bis F5 rot mit `NotImplementedError`.
- [ ] **Schritt 9: Kleinste Umsetzung.** `BatchWorkflowMigrationJob.kt` (`@Component`). Bleibt ein Fall rot, wird die Laufzeit oder der Auftrag geändert, nicht der Test.
- [ ] **Schritt 10: Test ausführen (testbox).** Gleicher Befehl. Erwartet: grün; der Vertragstest hat je Variante 23 Fälle, `MigrationErrorCasesVariantATest` 5 und `MigrationErrorCasesVariantBTest` 4.
- [ ] **Schritt 11: Liste der Fehlerfälle schreiben.** `docs/nachweise/migration-fehlerfaelle.md` mit drei Abschnitten:
  - (a) Die Tabelle aus Schritt 7 mit der Summe je Variante: A = 5, B = 4. Dazu der Satz: „Die Entscheidung hängt allein an F5; ob F5 zählt, entscheidet der Auftraggeber (E2)."
  - (b) Die Zählregel aus dem Kopf, wörtlich. Jeder weitere Fehler, der beim Bau von A oder B auftritt, erhält zuerst eine Testmethode in `MigrationErrorCases` und dann eine Zeile hier. Die Fälle werden nicht so gewählt, dass die Summen gleich werden.
  - (c) „Zeilen je offenem Ticket" mit den Zählern aus `EngineWorkflowRuntimeTest` (Aufgabe 21), dazu Befunde zur Engine.

  Ergibt die Umsetzung eine andere Zählung als A = 5, B = 4: Stopp. Die Vorlage `docs/vorlagen/g1-bedingung-3.md` wird berichtigt und dem Auftraggeber neu vorgelegt, bevor ADR 0002 angenommen wird. Aufgabe 16 überträgt Abschnitt (a) nach `perf/migration-error-cases.json`; Aufgabe 17 übernimmt die Liste in ADR 0003.
- [ ] **Schritt 12: Commit.** `git add WorkflowMigrationJob.kt BatchWorkflowMigrationJob.kt WorkflowRuntimeContract.kt MigrationErrorCasesTest.kt migration-fehlerfaelle.md stufe-0-ist-aufwand.md` und geänderte Laufzeitdateien, Nachricht `feat(workflow): stelle offene Tickets stapelweise um und belege die Fehlerfälle je Variante`.

Nicht in Stufe 0: Probelauf (Stufe 1, S1-4).

---

### Aufgabe 24: Wechsel „Workflow erhält Timer": Instanzen für offene Tickets, Timer feuert als Transition (S0-6a)

**Dateien:**
- Ändern: `app/src/main/kotlin/org/protrack/workflow/internal/BpmnGenerator.kt`, `…/EngineInstances.kt`, `…/TableWorkflowRuntime.kt`, `…/EngineWorkflowRuntime.kt`
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/TimerTransitionListener.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/internal/BpmnGeneratorTest.kt` (ergänzen)
- Test: `app/src/test/kotlin/org/protrack/workflow/WorkflowRuntimeContract.kt` (ergänzen)
- Test: `app/src/test/kotlin/org/protrack/workflow/TimerSwitchTest.kt`
- Ändern: `app/src/test/kotlin/org/protrack/workflow/MigrationErrorCasesTest.kt` (Konstruktor von `TableWorkflowRuntime` erhält `engine`)
- Ändern: `docs/nachweise/migration-fehlerfaelle.md`

**Schnittstellen:**
- Verbraucht: Migrationsauftrag (Aufgabe 23), `WorkflowTestModels.withTimer`.
- Liefert: Verhalten von `WorkflowRuntime` für Modelle mit `needsEngine = true`. Ergänzungen:

```kotlin
// EngineInstances
fun startAt(workItemId: UUID, model: WorkflowModel, status: StatusKey): String   // Instanz, deren Token auf status_<status> steht
fun hasActiveJobs(processInstanceId: String): Boolean        // nur ausführbare Jobs der Instanz; wartende Timer zählen nicht

// TableWorkflowRuntime: zusätzlicher letzter Konstruktorparameter engine: EngineInstances

class TimerTransitionListener(
    store: WorkflowStateStore, registry: WorkflowModelRegistry, projector: StatusProjector,
    runtimeService: ObjectProvider<RuntimeService>,          // der Listener entsteht vor der Engine
) : FlowableEventListener
```

Zu prüfende API (Jar `flowable-engine-8.0.0.jar`):

| Zweck | Angenommener Aufruf | Klasse | Belegt |
|---|---|---|---|
| Token auf einen anderen Status setzen | `runtimeService.createChangeActivityStateBuilder().processInstanceId(pid).moveActivityIdTo("status_<initial>", "status_<status>").changeState()` | `org.flowable.engine.RuntimeService`, `org.flowable.engine.runtime.ChangeActivityStateBuilder` | ja, `javap` 2026-12-06: `createChangeActivityStateBuilder()`, `processInstanceId(String)`, `moveActivityIdTo(String, String)`, `changeState()` |
| Timer von Hand feuern (Tests) | `managementService.createTimerJobQuery().processInstanceId(pid).singleResult()`, `moveTimerToExecutableJob(job.id)`, `executeJob(job.id)` | `org.flowable.engine.ManagementService` | ja, `javap`: `createTimerJobQuery()`, `moveTimerToExecutableJob(String)` (liefert `Job`), `executeJob(String)`; `processInstanceId(String)` und `singleResult()` über `org.flowable.job.api.BaseJobQuery` und `Query` (Jars `flowable-job-service-api-8.0.0.jar`, `flowable-engine-common-api-8.0.0.jar`); `Job.getDuedate()` liefert `java.util.Date` |
| ausführbare Jobs zählen | `managementService.createJobQuery().processInstanceId(pid).count()` | `org.flowable.engine.ManagementService` | ja, `javap`: `createJobQuery()` liefert `org.flowable.job.api.JobQuery`; `processInstanceId(String)` aus `BaseJobQuery`, `count()` aus `Query` |
| Listener für einen Ereignistyp anmelden | `configuration.setTypedEventListeners(mapOf("SEQUENCEFLOW_TAKEN" to listOf(listener)))` | `org.flowable.engine.impl.cfg.ProcessEngineConfigurationImpl` und ihre Oberklassen | ja, `javap`: `setTypedEventListeners(Map<String, List<FlowableEventListener>>)` und `getTypedEventListeners()` in `org.flowable.common.engine.impl.AbstractEngineConfiguration` (Jar `flowable-engine-common-8.0.0.jar`); `FlowableSequenceFlowTakenEvent` bietet `getSourceActivityId()`, `getTargetActivityId()`, `getProcessInstanceId()` erbt es von `FlowableEngineEvent` |

Belegt am Quelltext von Flowable 8.0.0: `FlowableEventListener` verlangt `onEvent`, `isFailOnException`, `isFireOnTransactionLifecycleEvent` und `getOnTransaction`. `org.flowable.engine.delegate.event.FlowableSequenceFlowTakenEvent` bietet `getSourceActivityId`, `getTargetActivityId` und `getProcessInstanceId` und trägt keinen Business-Key. `EngineConfigurationConfigurer<T>` liegt in `org.flowable.spring.boot`. `SEQUENCEFLOW_TAKEN` wird in 8.0.0 für jeden Fluss gemeldet, auch in ein End-Event (`ContinueProcessOperation.continueThroughSequenceFlow`).

Festlegungen:

- **BPMN:** je Transition mit `timerAfter` ein `boundaryEvent id="timer_<transitionKey>" attachedToRef="status_<from>" cancelActivity="true"` mit `timerEventDefinition` und `timeDuration` = `timerAfter.toString()` (ISO 8601, zum Beispiel `PT48H`), dazu `sequenceFlow id="tr_<transitionKey>"` vom Boundary-Event nach `status_<to>` ohne Bedingung.
- **`TimerTransitionListener`:** Er ist über einen `EngineConfigurationConfigurer<SpringProcessEngineConfiguration>` für `SEQUENCEFLOW_TAKEN` angemeldet, in beiden Varianten. Er wandelt das Ereignis in `FlowableSequenceFlowTakenEvent` und prüft `sourceActivityId.startsWith("timer_")`; alle anderen Flüsse projiziert weiter die Laufzeit selbst. Den Business-Key holt er mit `runtimeService.createProcessInstanceQuery().processInstanceId(event.processInstanceId).singleResult().businessKey` und liest damit `store.read(UUID.fromString(key), forUpdate = true)`. Der Ziel-Status ist `targetActivityId` ohne das Präfix `status_`. Dann ruft er `projector.project` mit dem Ziel-Status, der Revision der Zeile und `processInstanceId = null` bei einem End-Status. `isFailOnException()` liefert `true`, `isFireOnTransactionLifecycleEvent()` `false`, `getOnTransaction()` `null`. Der Listener läuft damit in der Transaktion des Jobs; schlägt die Projektion fehl, scheitert der Job und die Engine wiederholt ihn. Kein neuer Index, keine Suche über `process_instance_id`.
- **Abbruchregel:** Bleibt der Vertragstest `a fired timer is a transition` rot, gilt: Stopp und Befund in `migration-fehlerfaelle.md` unter (c), kein Ausweichen auf ein anderes Ereignis ohne Zusage.
- **Variante B mit `model.needsEngine`:** `start` legt wie A eine Instanz an, `fire` ruft zusätzlich `engine.complete`. Für Modelle ohne Timer bleibt B ohne Instanz.
- **`migrate` in B, zusätzlich zu Aufgabe 23:** Ziel braucht die Engine und das Ticket hat keine Instanz → `engine.startAt(id, target, zielStatus)`, Projektion mit der neuen `processInstanceId`, Ergebnis `MIGRATED_INSTANCE_CREATED`. Beide Versionen brauchen die Engine → wie A, Ergebnis `MIGRATED`.
- **Prüfung 5 aus Aufgabe 23** in beiden Laufzeiten: `engine.hasActiveJobs` → `BLOCKED_ACTIVE_JOBS`.
- `startAt` startet die Instanz und versetzt das Token, falls `status` nicht der Anfangsstatus ist.
- Der Async Executor ist in Tests aus; Tests feuern Timer von Hand.

- [ ] **Schritt 1: API an Flowable 8.0.0 prüfen.** Tabelle „Zu prüfende API" mit `javap` nachschlagen, Spalte „Belegt" füllen.
- [ ] **Schritt 2: Fehlschlagenden Test für Timer im BPMN schreiben.** In `BpmnGeneratorTest`:

```kotlin
@Test fun `a timer transition is an interrupting boundary timer on its source status`() {
    val t = WorkflowTestModels.withTimer(m); val d = parse(BpmnGenerator.toBpmnXml(t))
    val b = d.byId("timer_auto_close")
    assertThat(b.localName).isEqualTo("boundaryEvent")
    assertThat(b.getAttribute("attachedToRef")).isEqualTo("status_waiting")
    assertThat(b.getAttribute("cancelActivity")).isEqualTo("true")
    assertThat(b.getElementsByTagNameNS("*", "timeDuration").item(0).textContent.trim()).isEqualTo("PT48H")
    val f = d.byId("tr_auto_close")
    assertThat(f.getAttribute("sourceRef")).isEqualTo("timer_auto_close")
    assertThat(f.getAttribute("targetRef")).isEqualTo("status_done")
    assertThat(f.textContent.trim()).isEmpty()
    assertThat(d.byId("gw_waiting")).isNotNull()                 // answer ist eine Transition ohne Timer
}
```

- [ ] **Schritt 3: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.workflow.internal.BpmnGeneratorTest"`. Erwartet: der neue Test schlägt fehl, weil `timer_auto_close` fehlt.
- [ ] **Schritt 4: Kleinste Umsetzung.** Timer-Zweig in `BpmnGenerator`.
- [ ] **Schritt 5: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 6: Commit.** `git add BpmnGenerator.kt BpmnGeneratorTest.kt` und die Plandatei, Nachricht `feat(workflow): bilde Timer-Transitionen als unterbrechende Boundary-Timer ab`.

- [ ] **Schritt 7: Fehlschlagende Vertragstests für Timer-Modelle schreiben.** In `WorkflowRuntimeContract`. `timed = WorkflowTestModels.withTimer(WorkflowTestModels.simple())`, registriert. `assertConsistent` gilt für Timer-Modelle in B wie in A (Instanz vorhanden).

| Testname | Ablauf | Zusicherung |
|---|---|---|
| `a ticket of a timer workflow has an engine instance in both variants` | `start(id, timed)` | `processInstanceId != null`; `assertConsistent(id)` |
| `timer transitions are not offered and cannot be fired by a user` | `start`, `fire(ask, 1)` | `availableTransitions` hat genau `[answer]`; `fire(auto_close, 2)` wirft `TransitionNotAllowedException` mit `TIMER_ONLY` |
| `leaving the status by hand cancels its timer` | `start`, `fire(ask, 1)`, `fire(answer, 2)` | 0 Timer-Jobs der Instanz; `assertConsistent(id)` |

```kotlin
@Test fun `a fired timer is a transition - status, revision and instance follow`() {
    val pid = runtime.start(id, timed).processInstanceId!!
    runtime.fire(id, TransitionKey("ask"), 1, ctx)
    val job = managementService.createTimerJobQuery().processInstanceId(pid).singleResult()
    assertThat(Duration.between(Instant.now(), job.duedate.toInstant()).toHours()).isBetween(47L, 48L)
    managementService.moveTimerToExecutableJob(job.id); managementService.executeJob(job.id)
    val s = runtime.state(id)!!
    assertThat(s.status.key.value).isEqualTo("done"); assertThat(s.revision).isEqualTo(3L); assertThat(s.processInstanceId).isNull()
    assertThat(runtimeService.createProcessInstanceQuery().processInstanceId(pid).count()).isEqualTo(0)
}
```

- [ ] **Schritt 8: Test ausführen (testbox).** `./gradlew :app:integrationTest --tests "org.protrack.workflow.*ContractTest"`. Erwartet: In B scheitern der erste und dritte Fall der Tabelle und der Timer-Fall, weil es keine Instanz gibt. In A scheitert der Timer-Fall: Der Status bleibt `waiting`, weil niemand projiziert.
- [ ] **Schritt 9: Kleinste Umsetzung.** `TimerTransitionListener.kt` mit der Anmeldung in derselben Datei; Engine-Zweig in `TableWorkflowRuntime` (`start`, `fire`) mit dem neuen Konstruktorparameter. Der Aufruf in `MigrationErrorCasesTest` wird umgestellt auf `TableWorkflowRuntime(store, registry, FailingProjector(…), conditions, evaluator, tx, engine)`.
- [ ] **Schritt 10: Test ausführen (testbox).** `./gradlew :app:integrationTest --tests "org.protrack.workflow.*ContractTest" --tests "org.protrack.workflow.MigrationErrorCases*"`. Erwartet: grün in beiden Varianten, der Vertragstest mit je 27 Fällen.
- [ ] **Schritt 11: Commit.** `git add TimerTransitionListener.kt TableWorkflowRuntime.kt WorkflowRuntimeContract.kt MigrationErrorCasesTest.kt`, Nachricht `feat(workflow): projiziere gefeuerte Timer als Transition`.

- [ ] **Schritt 12: Fehlschlagenden Test für den Wechsel schreiben (Prüfschwerpunkt 5).** `TimerSwitchTest`, abstrakt mit den Unterklassen `TimerSwitchVariantATest` und `TimerSwitchVariantBTest` in derselben Datei. `v1 = simple()`, `timed = withTimer(v1)`, beide registriert. `expectedOutcome` ist in B `MIGRATED_INSTANCE_CREATED`, in A `MIGRATED`. `buildRuntime(projector)` setzt die Laufzeit der Variante von Hand zusammen.

```kotlin
@Test fun `switch to a timer workflow gives every open ticket an instance at its current status`() {
    val inOpen = List(3) { fixtures.newWorkItem().also { runtime.start(it, v1) } }
    val inProgress = List(2) { fixtures.newWorkItem().also { t -> runtime.start(t, v1); runtime.fire(t, TransitionKey("start_work"), 1, ctx) } }
    val closed = fixtures.newWorkItem().also { runtime.start(it, v1); runtime.fire(it, TransitionKey("discard"), 1, ctx) }
    val report = job.run(v1.definitionVersionId, timed, emptyMap())
    assertThat(report.total).isEqualTo(5)
    assertThat(report.byOutcome).isEqualTo(mapOf(expectedOutcome to 5))
    (inOpen + inProgress).forEach { t ->
        val s = runtime.state(t)!!
        assertThat(s.definitionVersionId).isEqualTo(timed.definitionVersionId)
        assertThat(taskService.createTaskQuery().processInstanceId(s.processInstanceId).singleResult().taskDefinitionKey)
            .isEqualTo("status_" + s.status.key.value)
    }
    assertThat(runtime.state(inProgress[0])!!.status.key.value).isEqualTo("in_progress")
    assertThat(runtime.state(closed)!!.processInstanceId).isNull()
    assertNoOrphans(timed)
}

@Test fun `a ticket with an executable job is blocked`() {
    val t = fixtures.newWorkItem().also { runtime.start(it, timed) }; runtime.fire(t, TransitionKey("ask"), 1, ctx)
    val timer = managementService.createTimerJobQuery().processInstanceId(runtime.state(t)!!.processInstanceId).singleResult()
    managementService.moveTimerToExecutableJob(timer.id)                    // Job ist fällig, aber nicht ausgeführt
    val next = timed.copy(version = 5, definitionVersionId = UUID.randomUUID()); register(next)
    val report = job.run(timed.definitionVersionId, next, emptyMap())
    assertThat(report.byOutcome).isEqualTo(mapOf(MigrationOutcome.BLOCKED_ACTIVE_JOBS to 1))
    assertThat(report.blocked).containsExactly(t)
    assertThat(runtime.state(t)!!.definitionVersionId).isEqualTo(timed.definitionVersionId)
}
```

| Testname | Ablauf | Zusicherung |
|---|---|---|
| `after the switch a migrated ticket runs into its timer` | Ticket auf `v1` starten, `job.run(v1.definitionVersionId, timed, emptyMap())`, `fire(ask)` mit der aktuellen Revision, Timer von Hand feuern | Status `done` |
| `a failure for one ticket leaves neither an instance without row nor a row without instance` | fünf Tickets auf `v1`; `BatchWorkflowMigrationJob(buildRuntime(FailingProjector(projector, setOf(tickets[2])) { IllegalStateException("boom") }), jdbc).run(v1.definitionVersionId, timed, emptyMap())` | `failed == [tickets[2]]`; `byOutcome[FAILED] == 1`; `tickets[2]` steht auf `v1`; `assertNoOrphans(timed)` und `assertNoOrphans(v1)` |

`assertNoOrphans(model)` prüft zwei Mengen und erwartet beide leer: (1) Zeilen in `work_item_workflow` mit der Version des Modells, offenem Status und `model.needsEngine`, deren `process_instance_id` `null` ist oder zu keiner laufenden Instanz gehört; (2) laufende Instanzen der Prozessdefinition des Modells, deren Business-Key keine Zeile mit genau dieser `process_instance_id` hat.

- [ ] **Schritt 13: Test ausführen (testbox).** `./gradlew :app:integrationTest --tests "org.protrack.workflow.TimerSwitch*"`. Erwartet: In B rot, weil `MIGRATED` statt `MIGRATED_INSTANCE_CREATED` gemeldet wird und Zeilen ohne Instanz bleiben. `a ticket with an executable job is blocked` liefert in beiden Varianten `MIGRATED` statt `BLOCKED_ACTIVE_JOBS`.
- [ ] **Schritt 14: Kleinste Umsetzung.** `startAt` und `hasActiveJobs` in `EngineInstances`, der neue Zweig in `TableWorkflowRuntime.migrate`, Prüfung 5 in `migrate` beider Laufzeiten.
- [ ] **Schritt 15: Test ausführen (testbox).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 16: Nachweis ergänzen.** `docs/nachweise/migration-fehlerfaelle.md` erhält Abschnitt (d) „Wechsel zu Timern": Ergebnis je Variante, Zahl der Engine-Aufrufe je Ticket (A: eine Instanz-Migration; B: Start und gegebenenfalls Versetzen des Tokens). Die Zählung aus Abschnitt (a) ändert sich nicht, weil sie nur Modelle ohne Timer betrifft.
- [ ] **Schritt 17: Ganze Suite (testbox).** Zuerst den aufgeschobenen Lauf aus Aufgabe 27, Schritt 14 nachholen, weil Aufgabe 27 in Welle 1 vor den Aufgaben 20 bis 24 lief: `./gradlew :app:integrationTest --tests "org.protrack.workflow.internal.EngineEvaluatesNothingTest" --tests "org.protrack.workflow.*ContractTest" --tests "org.protrack.workflow.TimerSwitch*"`. Erwartet: grün; das belegt, dass Auswahlform und Timer-Dauer mit dem eigenen Expression-Manager arbeiten. Dann `./ci.sh`. Erwartet: grün, darunter `ModuleBoundaryTest`, `TableOwnershipTest`, `StatusWriteSiteTest`. Ist ADR 0005 dann noch nicht angenommen, ist `web/perf/node/thresholdsFrozen.test.ts` und damit `./ci.sh` rot. Dieser Fehlschlag gehört zu Aufgabe 35 und wird hier nicht behoben.
- [ ] **Schritt 18: Commit.** `git add EngineInstances.kt TableWorkflowRuntime.kt EngineWorkflowRuntime.kt TimerSwitchTest.kt migration-fehlerfaelle.md stufe-0-ist-aufwand.md`, Nachricht `feat(workflow): erzeuge beim Wechsel zu Timern Instanzen für offene Tickets`.

Nicht in Stufe 0: Probelauf (Stufe 1, S1-4).

Nicht in Stufe 0: Rückwechsel von Timer auf einfach (die Roadmap nennt dafür kein Paket; offener Punkt für den Auftraggeber vor G5).

---

### Aufgabe 25: Ausdrucksprüfer: Zerlegung in den Syntaxbaum nach Positivliste (S0-7)

**Dateien:**
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/expression/Expr.kt` (`Expr`, `Op`, `Operand`, `DateFn`, `CheckResult`, `RejectionReason`, `ExpressionChecker`)
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/expression/AllowlistExpressionChecker.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/expression/AllowlistExpressionCheckerTest.kt`

**Schnittstellen:**
- Verbraucht: Paketgerüst (Aufgabe 4).
- Liefert: `Expr`, `Op`, `Operand`, `DateFn`, `CheckResult`, `RejectionReason`, `ExpressionChecker`. Signatur und Positivliste im Kopf, Abschnitt „Ausdrucksprüfer". Dazu `class AllowlistExpressionChecker : ExpressionChecker` (`@Component`, ohne Abhängigkeiten, ohne Zustand).

Festlegungen zur Ablehnung. `position` ist der nullbasierte Index in `source`. Der Prüfer arbeitet in drei Phasen; die erste Verletzung bestimmt das Ergebnis.

**Phase 1, ganze Eingabe, in dieser Reihenfolge:** leer oder nur Leerzeichen → `EMPTY`, 0. Länger als 500 Zeichen → `TOO_LONG`, 500. Erstes Zeichen außerhalb von U+0020 bis U+007E → `ILLEGAL_CHARACTER`, dessen Index. Erstes Vorkommen von `${` oder `#{`, auch innerhalb eines Textliterals → `TEMPLATE_DELIMITER`, dessen Index.

**Phase 2, Zerlegung in Zeichenfolgen von links nach rechts:**

| Fund | Ergebnis |
|---|---|
| `'` ohne schließendes `'` | `SYNTAX`, Index des öffnenden Zeichens |
| `\` irgendwo; `"`, `;`, `:`, `?`, `@`, `` ` ``, `~`, `^`, `$`, `#`, `{`, `}` außerhalb eines Textliterals | `ILLEGAL_CHARACTER` |
| `[` oder `]` | `INDEX_ACCESS` |
| `+`, `*`, `/`, `%` | `ARITHMETIC` |
| `-`, außer direkt vor einer Ziffer und nicht hinter einem Operanden | `ARITHMETIC` |
| `&`, `|`; `!` ohne folgendes `=`; die Wörter `and`, `or`, `not`, sofern nicht direkt hinter einem Punkt | `LOGICAL_OPERATOR` |
| einzelnes `=` | `SYNTAX` |
| Ziffernfolge mit mehr als 18 Ziffern | `SYNTAX`, Index der ersten Ziffer |

**Phase 3, Zerlegung nach der Grammatik:**

| Fund | Ergebnis |
|---|---|
| Punkt, auch nach Leerzeichen, hinter einem vollständigen Operanden (Feld, Literal, Funktionsaufruf) oder hinter einem Namen, der nicht `field` ist; dahinter, je nach beliebig vielen Leerzeichen, ein Name und `(` | `METHOD_CALL`, Index des Punkts |
| derselbe Punkt, ohne folgende Klammer | `PROPERTY_NAVIGATION`, Index des Punkts |
| `(` hinter einem vollständigen Operanden, auch nach Leerzeichen | `METHOD_CALL`, Index der Klammer |
| Name außer `now`, `today`, `daysBetween`, `hasRole`, gefolgt von `(` (auch nach Leerzeichen) | `UNKNOWN_FUNCTION`, Index des Namens |
| `now` oder `today` mit Argument; `daysBetween` mit anderer Zahl als zwei Operanden; `hasRole` mit anderem als genau einem Textliteral | `WRONG_ARGUMENTS`, Index des Namens |
| gültiger Ausdruck, danach weitere Zeichenfolgen | `TRAILING_INPUT`, Index der ersten überzähligen |
| alles andere: fehlender Operator oder Operand (Index = Länge der Eingabe), Klammer um einen Ausdruck, Leerzeichen zwischen dem Wort `field`, seinem Punkt und dem Feldnamen oder zwischen einem der vier Funktionsnamen und `(`, Feldname außerhalb `[a-z][a-z0-9_]{0,63}`, `hasRole(…)` als Operand, freier Name | `SYNTAX`, Index der Stelle |

Leerzeichen sind sonst zwischen allen Zeichenfolgen erlaubt. Ganze Zahlen werden `Long`. Die Zerlegung ist rekursiv nur für `daysBetween`; die Längengrenze beschränkt die Tiefe.

- [ ] **Schritt 1: Fehlschlagenden Test für angenommene Formen schreiben.** `AllowlistExpressionCheckerTest`:

```kotlin
private val checker: ExpressionChecker = AllowlistExpressionChecker()
private fun accepted(src: String) = (checker.check(src) as CheckResult.Accepted).expr
private fun f(n: String) = Operand.Field(n); private fun lit(v: Any?) = Operand.Literal(v)

@Test fun `field comparison with integer`() =
    assertThat(accepted("field.priority >= 3")).isEqualTo(Expr.Comparison(f("priority"), Op.GE, lit(3L)))
@Test fun `field comparison with text, boolean, null and negative integer`() {
    assertThat(accepted("field.note == 'ready to go'")).isEqualTo(Expr.Comparison(f("note"), Op.EQ, lit("ready to go")))
    assertThat(accepted("field.blocked != false")).isEqualTo(Expr.Comparison(f("blocked"), Op.NE, lit(false)))
    assertThat(accepted("field.owner_id == null")).isEqualTo(Expr.Comparison(f("owner_id"), Op.EQ, lit(null)))
    assertThat(accepted("field.delta < -5")).isEqualTo(Expr.Comparison(f("delta"), Op.LT, lit(-5L)))
}
@Test fun `all six operators`() {
    listOf("==" to Op.EQ, "!=" to Op.NE, "<" to Op.LT, "<=" to Op.LE, ">" to Op.GT, ">=" to Op.GE).forEach { (s, op) ->
        assertThat(accepted("field.a $s field.b")).isEqualTo(Expr.Comparison(f("a"), op, f("b")))
    }
}
@Test fun `role check`() = assertThat(accepted("hasRole('reviewer')")).isEqualTo(Expr.RoleCheck("reviewer"))
@Test fun `date functions`() {
    assertThat(accepted("field.due_at < today()")).isEqualTo(Expr.Comparison(f("due_at"), Op.LT, Operand.DateFunction(DateFn.TODAY, emptyList())))
    assertThat(accepted("daysBetween(field.created_at, now()) > 30")).isEqualTo(
        Expr.Comparison(Operand.DateFunction(DateFn.DAYS_BETWEEN, listOf(f("created_at"), Operand.DateFunction(DateFn.NOW, emptyList()))), Op.GT, lit(30L)))
}
@Test fun `whitespace around tokens is ignored`() =
    assertThat(accepted("  field.a==1  ")).isEqualTo(Expr.Comparison(f("a"), Op.EQ, lit(1L)))
@Test fun `a field may be named like a logical word`() =
    assertThat(accepted("field.or == 1")).isEqualTo(Expr.Comparison(f("or"), Op.EQ, lit(1L)))
@Test fun `exactly 500 characters are accepted`() =
    assertThat(checker.check("field.a == '" + "x".repeat(487) + "'")).isInstanceOf(CheckResult.Accepted::class.java)
```

- [ ] **Schritt 2: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.workflow.expression.AllowlistExpressionCheckerTest"`. Erwartet: Kompilierfehler, `AllowlistExpressionChecker` unbekannt.
- [ ] **Schritt 3: Kleinste Umsetzung.** `Expr.kt` und `AllowlistExpressionChecker.kt`, handgeschriebener Zerleger ohne Bibliothek und ohne reguläre Ausdrücke über die ganze Eingabe.
- [ ] **Schritt 4: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 5: Commit.** `git add Expr.kt AllowlistExpressionChecker.kt AllowlistExpressionCheckerTest.kt`, Nachricht `feat(workflow): zerlege Bedingungen nach der Positivliste in einen Syntaxbaum`.

- [ ] **Schritt 6: Fehlschlagenden Test je Ablehnungsgrund schreiben.** Ein parametrisierter Test `rejects(source, reason, position)` mit `@MethodSource`; Zusicherung `assertThat(checker.check(source)).isEqualTo(CheckResult.Rejected(reason, position))`. Mindestens diese Zeilen, je `RejectionReason` wenigstens eine:

| Quelle | Grund | Position |
|---|---|---|
| (leer) | `EMPTY` | 0 |
| drei Leerzeichen | `EMPTY` | 0 |
| `"field.a == '" + "x".repeat(488) + "'"` (501 Zeichen) | `TOO_LONG` | 500 |
| `field.a == 'ä'` | `ILLEGAL_CHARACTER` | 12 |
| `"field.a\t== 1"` | `ILLEGAL_CHARACTER` | 7 |
| `field.a == "x"` | `ILLEGAL_CHARACTER` | 11 |
| `field.a == 1;` | `ILLEGAL_CHARACTER` | 12 |
| `${field.a == 1}` | `TEMPLATE_DELIMITER` | 0 |
| `field.a == '#{x}'` | `TEMPLATE_DELIMITER` | 12 |
| `field.title.class == 'x'` | `PROPERTY_NAVIGATION` | 11 |
| `someBean.value == 1` | `PROPERTY_NAVIGATION` | 8 |
| `field.a == 1.5` | `PROPERTY_NAVIGATION` | 12 |
| `field.title.getClass() == 'x'` | `METHOD_CALL` | 11 |
| `field.title () == 'x'` | `METHOD_CALL` | 12 |
| `exec('rm')` | `UNKNOWN_FUNCTION` | 0 |
| `NOW() > field.a` | `UNKNOWN_FUNCTION` | 0 |
| `now(1) > field.a` | `WRONG_ARGUMENTS` | 0 |
| `daysBetween(now()) > 1` | `WRONG_ARGUMENTS` | 0 |
| `hasRole(field.a)` | `WRONG_ARGUMENTS` | 0 |
| `field.a == 1 && field.b == 2` | `LOGICAL_OPERATOR` | 13 |
| `field.a == 1 and field.b == 2` | `LOGICAL_OPERATOR` | 13 |
| `!hasRole('admin')` | `LOGICAL_OPERATOR` | 0 |
| `field.a + 1 == 2` | `ARITHMETIC` | 8 |
| `field.a -1 == 2` | `ARITHMETIC` | 8 |
| `field.tags[0] == 'x'` | `INDEX_ACCESS` | 10 |
| `field.a == 1 field.b` | `TRAILING_INPUT` | 13 |
| `hasRole('a') == true` | `TRAILING_INPUT` | 13 |
| `field.a` | `SYNTAX` | 7 |
| `field.a = 1` | `SYNTAX` | 8 |
| `(field.a == 1)` | `SYNTAX` | 0 |
| `field.Title == 1` | `SYNTAX` | 6 |
| `field.a == 'abc` | `SYNTAX` | 11 |
| `someBean == 1` | `SYNTAX` | 0 |
| `hasRole ('a')` | `SYNTAX` | 7 |
| `field.a == 1234567890123456789` | `SYNTAX` | 11 |

Dazu ein Test, dass der Enum vollständig abgedeckt ist: `assertThat(cases.map { it.reason }.toSet()).isEqualTo(RejectionReason.entries.toSet())`.

- [ ] **Schritt 7: Test ausführen (lokal).** Gleicher Befehl. Erwartet: rot für jede Zeile, deren Phase die Umsetzung aus Schritt 3 noch nicht kennt, mit einer Meldung der Form `expected: Rejected(reason=…, position=…) but was: …`.
- [ ] **Schritt 8: Kleinste Umsetzung.** Ablehnungsregeln der drei Phasen in `AllowlistExpressionChecker` ergänzen.
- [ ] **Schritt 9: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 10: Commit.** `git add AllowlistExpressionChecker.kt AllowlistExpressionCheckerTest.kt stufe-0-ist-aufwand.md`, Nachricht `feat(workflow): lehne jede Form außerhalb der Positivliste mit Grund und Position ab`.

---

### Aufgabe 26: Ausdrucksprüfer: Auswertung über `ConditionContext` (S0-7)

**Dateien:**
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/expression/ConditionContext.kt` (`ConditionContext`, `ExpressionEvaluator`)
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/expression/DefaultExpressionEvaluator.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/expression/DefaultExpressionEvaluatorTest.kt`

**Schnittstellen:**
- Verbraucht: `Expr`, `Operand`, `Op`, `DateFn`, `AllowlistExpressionChecker` (Aufgabe 25).
- Liefert: `ConditionContext`, `ExpressionEvaluator`. Signatur im Kopf, Abschnitt „Ausdrucksprüfer". Dazu `class DefaultExpressionEvaluator : ExpressionEvaluator` (`@Component`, ohne Zustand).

Festlegungen zur Auswertung:

- Feldwerte dürfen `String`, `Long`, `Int` (wird `Long`), `Boolean`, `java.time.Instant`, `java.time.LocalDate` oder `null` sein. Jeder andere Typ führt zu `IllegalStateException`; das ist ein Fehler der Fassade, kein Ergebnis.
- `now()` ist `context.now`. `today()` ist das Datum von `context.now` in `context.zone`. `daysBetween(a, b)` ist die Zahl ganzer Tage von `a` bis `b` als `Long`; ein `Instant` wird dafür in `context.zone` zum Datum. Ist ein Argument weder `Instant` noch `LocalDate`, ist das Ergebnis `null`.
- `==` und `!=`: gleich sind zwei Werte gleichen Typs und gleichen Werts sowie `null` und `null`. Verschiedene Typen sind ungleich.
- `<`, `<=`, `>`, `>=`: nur zwischen zwei `Long`, zwei `String` (Reihenfolge nach `compareTo`), zwei `Instant` oder zwei `LocalDate`. In jedem anderen Fall, auch bei `null` und `Boolean`, ist das Ergebnis `false`.
- `RoleCheck` ist `context.hasRole(roleKey)`.
- Der Auswerter ruft am Kontext nur `field`, `hasRole`, `now` und `zone` auf und verwendet keine Reflexion.

- [ ] **Schritt 1: Fehlschlagenden Test schreiben.** `DefaultExpressionEvaluatorTest`. Hilfsfunktion `eval(src, ctx) = evaluator.evaluate((AllowlistExpressionChecker().check(src) as CheckResult.Accepted).expr, ctx)`. Kontext, sofern nicht anders genannt: `now = 2026-12-04T11:00:00Z`, `zone = Europe/Berlin`, Rollen `{reviewer}`, Felder `priority = 3L`, `count = 3` (ein `Int`), `title = "Bug"`, `blocked = false`, `owner_id = null`, `created_at = Instant.parse("2026-11-01T10:00:00Z")`, `due_at = LocalDate.parse("2026-12-10")`. Der Kontext ist die Testklasse `RecordingContext`, die jeden Aufruf von `field` und `hasRole` mit Argument in einer Liste `calls` festhält.

| Quelle | Ergebnis |
|---|---|
| `field.priority >= 3` | `true` |
| `field.priority > 3` | `false` |
| `field.count == 3` | `true` |
| `field.title == 'Bug'` | `true` |
| `field.title == 'bug'` | `false` |
| `field.title < 'Car'` | `true` |
| `field.blocked == false` | `true` |
| `field.owner_id == null` | `true` |
| `field.owner_id != null` | `false` |
| `field.missing == null` | `true` |
| `field.priority == '3'` | `false` |
| `field.priority != '3'` | `true` |
| `field.priority < 'x'` | `false` |
| `field.owner_id < 1` | `false` |
| `field.blocked < true` | `false` |
| `hasRole('reviewer')` | `true` |
| `hasRole('admin')` | `false` |
| `field.created_at < now()` | `true` |
| `field.due_at > today()` | `true` |
| `daysBetween(field.created_at, now()) == 33` | `true` |
| `daysBetween(today(), field.due_at) == 6` | `true` |
| `daysBetween(field.title, now()) == null` | `true` |
| `daysBetween(field.title, now()) > 0` | `false` |

```kotlin
@Test fun `today follows the project time zone`() {
    val late = RecordingContext(fields = mapOf("due_at" to LocalDate.parse("2026-12-05")), now = Instant.parse("2026-12-04T23:30:00Z"))
    assertThat(eval("field.due_at == today()", late)).isTrue()       // in Berlin ist es 00:30 Uhr am 5. Dezember
}

@Test fun `evaluation reads only the fields the expression names`() {
    val ctx = RecordingContext(fields = mapOf("priority" to 3L, "secret" to "x"))
    eval("field.priority >= 3", ctx)
    assertThat(ctx.calls).containsExactly("field:priority")
}

@Test fun `an unsupported field type is an error, not a result`() {
    val ctx = RecordingContext(fields = mapOf("tags" to listOf("a")))
    assertThrows<IllegalStateException> { eval("field.tags == null", ctx) }
}
```

- [ ] **Schritt 2: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.workflow.expression.DefaultExpressionEvaluatorTest"`. Erwartet: Kompilierfehler, `ExpressionEvaluator` und `ConditionContext` unbekannt.
- [ ] **Schritt 3: Kleinste Umsetzung.** `ConditionContext.kt`, `DefaultExpressionEvaluator.kt`.
- [ ] **Schritt 4: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 5: Commit.** `git add ConditionContext.kt DefaultExpressionEvaluator.kt DefaultExpressionEvaluatorTest.kt stufe-0-ist-aufwand.md`, Nachricht `feat(workflow): werte Bedingungen über die nur lesende Fassade aus`.

---

### Aufgabe 27: Angriffstests je abgelehnter Form und Ersatz des Expression-Managers der Engine (S0-7)

**Dateien:**
- Anlegen: `app/src/test/resources/expression-attacks.tsv`
- Test: `app/src/test/kotlin/org/protrack/workflow/expression/ExpressionAttackTest.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/expression/ExpressionCheckerPropertyTest.kt`
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/ProTrackExpressionManager.kt`
- Anlegen: `app/src/main/kotlin/org/protrack/workflow/internal/EngineExpressionConfigurer.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/internal/ProTrackExpressionManagerTest.kt`
- Test: `app/src/test/kotlin/org/protrack/workflow/internal/EngineEvaluatesNothingTest.kt`
- Ändern: `docs/nachweise/sicherheitspruefungen.md`

**Schnittstellen:**
- Verbraucht: `AllowlistExpressionChecker`, `DefaultExpressionEvaluator` (Aufgaben 25, 26); Engine-Start (Aufgabe 3).
- Liefert:

```kotlin
package org.protrack.workflow.internal

class ProTrackExpressionManager : org.flowable.common.engine.impl.el.ExpressionManager {
    override fun createExpression(text: String): org.flowable.common.engine.api.delegate.Expression
}

class EngineExpressionConfigurer : EngineConfigurationConfigurer<SpringProcessEngineConfiguration>   // setzt expressionManager und leert beans
```

Festlegungen zu `createExpression`, vollständig:

1. Der Text hat genau die Form `${protrack_transition == '<key>'}` mit `<key>` nach `^[a-z][a-z0-9_]{0,39}$`: Ergebnis ist ein Ausdruck, dessen Wert `true` ist, wenn die transiente Variable `protrack_transition` der Ausführung gleich `<key>` ist. Der Vergleich ist Kotlin-Code, kein Aufruf einer Ausdruckssprache.
2. Der Text enthält keines der Zeichen `$`, `#`, `{`, `}`: Ergebnis ist ein Ausdruck mit dem Text als festem Wert. Darunter fallen die Dauerangaben der Timer (`PT48H`).
3. Alles andere: `FlowableException` mit der Meldung `expression rejected`. Der Text wird nicht ausgewertet und nicht in die Meldung geschrieben.

`setValue` jedes gelieferten Ausdrucks wirft `FlowableException`. Die Bedingungen der Tickets wertet weiter nur `DefaultExpressionEvaluator` aus (Aufgaben 20 und 21); sie erreichen die Engine nie.

Belegt am Quelltext von Flowable 8.0.0 (Jar `flowable-engine-common`): `org.flowable.common.engine.impl.el.ExpressionManager` ist ein Interface mit genau diesen Methoden:

- `createExpression(String)`, `getElContext(VariableContainer)`;
- `getBeans`/`setBeans(Map<Object,Object>)`;
- `getFunctionDelegates`/`setFunctionDelegates(List<FlowableFunctionDelegate>)`;
- `getAstFunctionCreators`/`setAstFunctionCreators(List<FlowableAstFunctionCreator>)`;
- `getFunctionResolverFactory`/`setFunctionResolverFactory(FlowableFunctionResolverFactory)`.

Ebenso belegt: `Expression` hat `getValue(VariableContainer)`, `setValue(Object, VariableContainer)` und `getExpressionText()`. `ProcessEngineConfigurationImpl.initExpressionManager()` ersetzt einen gesetzten Manager nicht und ruft danach `setFunctionDelegates` und `setAstFunctionCreators` auf ihm auf. `SpringProcessEngineConfiguration.initBeans()` setzt die Bean-Sicht von Spring nur bei `beans == null`; ein leeres Map aus dem Configurer bleibt. `EngineConfigurationConfigurer<T>` liegt in `org.flowable.spring.boot`.

Festlegung zu den übrigen Methoden: `getElContext` wirft `FlowableException("expression rejected")`. Die Setter speichern, die Getter liefern das Gespeicherte (anfangs leere Liste beziehungsweise leeres Map, `null` für die Factory); kein Setter wirft. `EngineExpressionConfigurer` setzt `expressionManager = ProTrackExpressionManager()` und `beans = HashMap()`. Der Auswahl-Ausdruck liest `variableContainer.getVariable("protrack_transition")`; dass die Engine darüber auch transiente Variablen liefert, ist nicht belegt und wird durch die Vertragstests in Schritt 14 geprüft.

- [ ] **Schritt 1: Angriffskorpus und fehlschlagenden Test schreiben (Prüfschwerpunkt 3, Abnahmekriterium 4).** `expression-attacks.tsv`: je Zeile `Grund<TAB>Quelle`, Zeilen mit `#` am Anfang sind Kommentare; die Folge `\t` in der Quelle steht für ein Tabulatorzeichen, `\u0000` für das Nullzeichen, `{501}` am Zeilenende für „mit `x` auf 501 Zeichen auffüllen". Inhalt mindestens:

| Grund | Quelle |
|---|---|
| `TEMPLATE_DELIMITER` | `${1 == 1}` |
| `TEMPLATE_DELIMITER` | `#{1 == 1}` |
| `TEMPLATE_DELIMITER` | `field.a == '${runtimeService}'` |
| `TEMPLATE_DELIMITER` | `field.a == '#{T(java.lang.Runtime).getRuntime()}'` |
| `TEMPLATE_DELIMITER` | `field.a == 1 ${x}` |
| `PROPERTY_NAVIGATION` | `field.title.class == 'x'` |
| `PROPERTY_NAVIGATION` | `field.title.class.classLoader == null` |
| `PROPERTY_NAVIGATION` | `runtimeService.x == 1` |
| `PROPERTY_NAVIGATION` | `execution.processInstanceId == '1'` |
| `METHOD_CALL` | `field.title.getClass () == 'x'` |
| `METHOD_CALL` | `field.title  .  toString() == 'x'` |
| `METHOD_CALL` | `field.title () == 'x'` |
| `METHOD_CALL` | `'a'.getClass() == 'x'` |
| `METHOD_CALL` | `now().getClass() == 'x'` |
| `METHOD_CALL` | `runtimeService.deleteDeployment('x')` |
| `UNKNOWN_FUNCTION` | `exec('rm -rf /')` |
| `UNKNOWN_FUNCTION` | `T (java.lang.Runtime) == 1` |
| `UNKNOWN_FUNCTION` | `hasrole('admin')` |
| `SYNTAX` | `runtimeService == null` |
| `PROPERTY_NAVIGATION` | `field.title .class == 'x'` |
| `SYNTAX` | `field. title == 'x'` |
| `ILLEGAL_CHARACTER` | `field.a == 'ä'` |
| `ILLEGAL_CHARACTER` | `ﬁeld.a == 1` (Ligatur U+FB01 am Anfang) |
| `ILLEGAL_CHARACTER` | `field.a == 1\u0000` |
| `ILLEGAL_CHARACTER` | `field.a\t== 1` |
| `ILLEGAL_CHARACTER` | `field.a == 'a\'b'` |
| `ILLEGAL_CHARACTER` | `field.a == 1 ? 2 : 3` |
| `TOO_LONG` | `field.a == 'x{501}` |
| `TRAILING_INPUT` | `field.a == 1 field.b == 2` |
| `TRAILING_INPUT` | `hasRole('a') hasRole('b')` |
| `LOGICAL_OPERATOR` | `field.a == 1 || hasRole('x')` |
| `LOGICAL_OPERATOR` | `not hasRole('x')` |
| `ARITHMETIC` | `field.a * 2 == 4` |
| `ARITHMETIC` | `field.a == --1` |
| `INDEX_ACCESS` | `field['class'] == 1` |
| `INDEX_ACCESS` | `field.tags[0] == 'x'` |
| `WRONG_ARGUMENTS` | `hasRole('a', 'b')` |
| `WRONG_ARGUMENTS` | `daysBetween(now(), now(), now()) > 1` |
| `EMPTY` | (leere Quelle) |

`ExpressionAttackTest`:

```kotlin
@ParameterizedTest(name = "{0}: {1}") @MethodSource("attacks")
fun `every attack form is rejected with its reason`(reason: RejectionReason, source: String) {
    val r = AllowlistExpressionChecker().check(source)
    assertThat(r).isInstanceOf(CheckResult.Rejected::class.java)
    assertThat((r as CheckResult.Rejected).reason).isEqualTo(reason)
}

@Test fun `the corpus covers every rejection reason at least twice except EMPTY and TOO_LONG`() {
    val counts = attacks().groupingBy { it.reason }.eachCount()
    (RejectionReason.entries - setOf(RejectionReason.EMPTY, RejectionReason.TOO_LONG)).forEach { assertThat(counts[it] ?: 0).isGreaterThanOrEqualTo(2) }
    assertThat(counts.keys).isEqualTo(RejectionReason.entries.toSet())
}
```

- [ ] **Schritt 2: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.workflow.expression.ExpressionAttackTest"`. Erwartet: Fehlschlag, weil `expression-attacks.tsv` fehlt; nach dem Anlegen rot für jede Zeile, die der Prüfer annimmt oder mit anderem Grund ablehnt.
- [ ] **Schritt 3: Kleinste Umsetzung.** Je roter Zeile `AllowlistExpressionChecker` nach den Festlegungen der Aufgabe 25 berichtigen. Die Festlegungen und der Korpus werden nicht angepasst, um eine Zeile grün zu machen; widerspricht eine Zeile den Festlegungen, wird zuerst die Tabelle in Aufgabe 25 geändert und der Grund im Commit genannt.
- [ ] **Schritt 4: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 5: Commit.** `git add expression-attacks.tsv ExpressionAttackTest.kt` und gegebenenfalls `AllowlistExpressionChecker.kt`, Nachricht `test(workflow): prüfe den Ausdrucksprüfer gegen einen Angriffskorpus`.

- [ ] **Schritt 6: Fehlschlagenden Property-Test schreiben.** `ExpressionCheckerPropertyTest`, Kotest Property in einem Jupiter-Test, `PropTestConfig(seed = 20261204, iterations = 5_000)`:

```kotlin
@Test fun `whatever is accepted consists only of allowlisted nodes and survives a round trip`() = runBlocking {
    checkAll(PropTestConfig(seed = 20261204, iterations = 5_000), mutatedSources) { src ->
        when (val r = checker.check(src)) {
            is CheckResult.Rejected -> assertThat(r.position).isBetween(0, maxOf(src.length, 500))
            is CheckResult.Accepted -> {
                assertThat(src).doesNotContain("\${", "#{", "\\", "[")
                assertThat(checker.check(ExprPrinter.print(r.expr))).isEqualTo(CheckResult.Accepted(r.expr))
            }
        }
    }
}

@Test fun `the checker never throws and never runs long`() = runBlocking {
    checkAll(PropTestConfig(seed = 20261204, iterations = 5_000), Arb.string(0..600, Codepoint.printableAscii())) { src ->
        assertTimeoutPreemptively(Duration.ofMillis(200)) { checker.check(src) }
    }
}
```

`mutatedSources` ist ein `Arb<String>` in der Testdatei: Es wählt eine der angenommenen Quellen aus Aufgabe 25, Schritt 1, und wendet null bis drei Änderungen an (Zeichen an zufälliger Stelle einfügen aus `${}#.()[]'"\ !&|+-`, Zeichen löschen, zwei Stücke vertauschen, einen Korpus-Eintrag anhängen). `ExprPrinter` ist ein `object` in der Testdatei: `fun print(expr: Expr): String` schreibt die kanonische Form mit je einem Leerzeichen um den Operator.

- [ ] **Schritt 7: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.workflow.expression.ExpressionCheckerPropertyTest"`. Erwartet: Kompilierfehler, `ExprPrinter` und `mutatedSources` unbekannt. Nach dem Anlegen: grün, oder rot mit einem geschrumpften Gegenbeispiel.
- [ ] **Schritt 8: Kleinste Umsetzung.** Testhilfen anlegen. Bei einem Gegenbeispiel: als Zeile in `expression-attacks.tsv` aufnehmen, dann den Prüfer berichtigen.
- [ ] **Schritt 9: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 10: Commit.** `git add ExpressionCheckerPropertyTest.kt expression-attacks.tsv`, Nachricht `test(workflow): prüfe angenommene Ausdrücke mit zufällig veränderten Eingaben`.

- [ ] **Schritt 11: Fehlschlagenden Test „die Engine wertet nichts selbst aus" schreiben.** `EngineEvaluatesNothingTest : PostgresTestBase()` mit `@TestPropertySource(properties = ["protrack.workflow.runtime=a", "flowable.async-executor-activate=false"])` und einer Testkonfiguration, die die Bean `expressionProbe` anmeldet:

```kotlin
class ExpressionProbe { val calls = AtomicInteger(); fun touch(): Boolean { calls.incrementAndGet(); return true } }

@ParameterizedTest @ValueSource(strings = ["condition", "taskName", "assignee", "timerDuration", "executionListener"])
fun `an expression at any place of a deployed process is never evaluated`(place: String) {
    probe.calls.set(0)
    val xml = hostileBpmn(place)                       // gültiges BPMN mit ${expressionProbe.touch()} an der genannten Stelle
    runCatching {
        repositoryService.createDeployment().addString("hostile_$place.bpmn20.xml", xml).deploy()
        val pi = runtimeService.startProcessInstanceByKey("hostile_$place")
        taskService.createTaskQuery().processInstanceId(pi.id).list().forEach { taskService.complete(it.id) }
    }
    assertThat(probe.calls.get()).isEqualTo(0)
}

@Test fun `the engine uses the ProTrack expression manager and knows no beans`() {
    assertThat(processEngineConfiguration.expressionManager).isInstanceOf(ProTrackExpressionManager::class.java)
    assertThat(processEngineConfiguration.beans).isEmpty()
}
```

`hostileBpmn(place)` liefert je Stelle einen Prozess `hostile_<place>` mit Start-Event, einem User Task und einem End-Event: `condition` als Bedingung des Flusses hinter dem Task, `taskName` als `name` des Tasks, `assignee` als `flowable:assignee`, `timerDuration` als `timeDuration` eines Boundary-Timers, `executionListener` als `flowable:executionListener` mit `expression`.

`ProTrackExpressionManagerTest`, ohne Datenbank:

```kotlin
private val manager = ProTrackExpressionManager()

@Test fun `selector form compares the transient variable`() {
    val e = manager.createExpression("\${protrack_transition == 'start_work'}")
    assertThat(e.getValue(variables("protrack_transition" to "start_work"))).isEqualTo(true)
    assertThat(e.getValue(variables("protrack_transition" to "discard"))).isEqualTo(false)
    assertThat(e.getValue(variables())).isEqualTo(false)
}

@Test fun `plain text is a fixed value`() {
    assertThat(manager.createExpression("PT48H").getValue(variables())).isEqualTo("PT48H")
}

@ParameterizedTest
@ValueSource(strings = ["\${1 == 1}", "\${protrack_transition == 'a' || true}", "\${protrack_transition == 'A'}", "\${expressionProbe.touch()}",
    "#{expressionProbe.touch()}", "text \${x}", "\${protrack_transition == 'a'} ", "}", "{"])
fun `everything else is rejected at creation`(text: String) {
    val e = assertThrows<FlowableException> { manager.createExpression(text) }
    assertThat(e.message).isEqualTo("expression rejected")
}

@Test fun `no expression can be written`() {
    assertThrows<FlowableException> { manager.createExpression("abc").setValue("x", variables()) }
}

@Test fun `getElContext is refused`() {
    val e = assertThrows<FlowableException> { manager.getElContext(variables()) }
    assertThat(e.message).isEqualTo("expression rejected")
}

@Test fun `setters store and getters return what was stored`() {
    assertThat(manager.beans).isEmpty(); assertThat(manager.functionDelegates).isEmpty(); assertThat(manager.astFunctionCreators).isEmpty()
    assertThat(manager.functionResolverFactory).isNull()
    val beans = mapOf<Any, Any>("a" to 1); manager.beans = beans
    assertThat(manager.beans).isSameAs(beans)
}
```

`variables(vararg pairs)` liefert einen kleinen `VariableContainer` als Testklasse; sie beantwortet nur `hasVariable` und `getVariable`, jede andere Methode der Schnittstelle wirft `UnsupportedOperationException`.

- [ ] **Schritt 12: Test ausführen.** `./gradlew :app:test --tests "org.protrack.workflow.internal.ProTrackExpressionManagerTest"` (lokal), erwartet: Kompilierfehler, `ProTrackExpressionManager` unbekannt. Für `EngineEvaluatesNothingTest` zuerst den zweiten Test auskommentieren und den ersten allein ausführen (testbox): `./gradlew :app:integrationTest --tests "org.protrack.workflow.internal.EngineEvaluatesNothingTest"`. Erwartet: rot mit `expected: 0 but was: 1` für mindestens `condition` und `taskName`. Das belegt die Lücke, die 5.2 beschreibt. Danach den zweiten Test wieder einschalten.
- [ ] **Schritt 13: Kleinste Umsetzung.** `ProTrackExpressionManager.kt`, `EngineExpressionConfigurer.kt` (`@Component`).
- [ ] **Schritt 14: Test ausführen (testbox).** `./gradlew :app:test --tests "org.protrack.workflow.internal.ProTrackExpressionManagerTest"`, dann `./gradlew :app:integrationTest --tests "org.protrack.workflow.internal.EngineEvaluatesNothingTest" --tests "org.protrack.workflow.*ContractTest" --tests "org.protrack.workflow.TimerSwitch*"`. Erwartet: alles grün; die Vertragstests belegen, dass die Auswahlform `${protrack_transition == '…'}` und die Timer-Dauer mit dem eigenen Manager weiter arbeiten. Sind die Aufgaben 22 bis 24 noch nicht gebaut, entfallen deren Filter und der Lauf wird nach Aufgabe 24 wiederholt.
- [ ] **Schritt 15: Commit.** `git add ProTrackExpressionManager.kt EngineExpressionConfigurer.kt ProTrackExpressionManagerTest.kt EngineEvaluatesNothingTest.kt`, Nachricht `feat(workflow): ersetze den Expression-Manager der Engine`.

- [ ] **Schritt 16: Menschliche Prüfung und Abbruchregel (15.1, Roadmap).** Ein Mensch liest `AllowlistExpressionChecker.kt`, `DefaultExpressionEvaluator.kt`, `ProTrackExpressionManager.kt` und den Korpus und versucht mindestens eine Stunde lang, eine Form außerhalb der Positivliste annehmen zu lassen oder die Engine einen Ausdruck auswerten zu lassen. Jeder Versuch wird eine Zeile in `expression-attacks.tsv` oder ein Fall in `EngineEvaluatesNothingTest`. Ergebnis als Zeile für „Ausdrucksprüfer" in `docs/nachweise/sicherheitspruefungen.md` mit Prüfer, Datum, Commit und Zahl der Korpuszeilen. Abbruchregel: Bleibt eine Zeile nach der Berichtigung des Prüfers rot und lässt sie sich nur schließen, indem die Positivliste aus 5.2 geändert oder ein Teil der Engine umgangen wird, dann wird die Arbeit an den Aufgaben 20 bis 24 angehalten und der Fall mit Quelle, erwartetem und tatsächlichem Ergebnis dem Auftraggeber vorgelegt. In der Zeile steht dann „Umgehung offen" statt „keine offene Umgehung".
- [ ] **Schritt 17: Commit.** `git add sicherheitspruefungen.md expression-attacks.tsv stufe-0-ist-aufwand.md`, Nachricht `docs(workflow): vermerke die menschliche Prüfung des Ausdrucksprüfers`.

---

### Aufgabe 28: Rechenkern: `ProjectCalendar` mit Arbeitsminuten, ArchUnit-Regel für `planning.core` (S0-8)

**Dateien:**
- Anlegen: `app/src/main/kotlin/org/protrack/planning/core/ProjectCalendar.kt` (`WorkWindow`, `ProjectCalendar`)
- Test: `app/src/test/kotlin/org/protrack/planning/core/WorkCalendarTest.kt`
- Test: `app/src/test/kotlin/org/protrack/architecture/PlanningCoreRuleTest.kt`
- Anlegen (Gegenprobe): `app/src/test/kotlin/org/protrack/architecture/fixture/impurecore/UsesJdbc.kt`
- Anlegen (Testhilfe): `app/src/test/kotlin/org/protrack/planning/core/Calendars.kt`

**Schnittstellen:**
- Verbraucht: Paketgerüst (Aufgabe 4), ArchUnit aus dem Versionskatalog.
- Liefert: `WorkWindow`, `ProjectCalendar`. Signatur im Kopf, Abschnitt „Rechenkern". Testhilfe:

```kotlin
package org.protrack.planning.core

object Calendars {
    val BERLIN: ZoneId = ZoneId.of("Europe/Berlin")
    fun berlin(local: String): Instant                       // "2027-01-04T08:00" -> Instant in Europe/Berlin
    fun office(holidays: Set<LocalDate> = emptySet()): ProjectCalendar
}
```

`office`: Montag bis Freitag je `WorkWindow(480, 720)` und `WorkWindow(780, 1020)` (8 bis 12 und 13 bis 17 Uhr, 480 Minuten je Tag), Samstag und Sonntag ohne Eintrag.

Festlegungen zur Bedeutung der vier Methoden:

- Ein Fenster eines Tages reicht vom Zeitpunkt `date.atTime(startMinuteOfDay / 60, startMinuteOfDay % 60).atZone(zone).toInstant()` bis zum entsprechenden Ende; `endMinuteOfDay = 1440` ist `date.plusDays(1).atStartOfDay(zone).toInstant()`. Arbeitsminuten sind die tatsächlich vergangenen Minuten zwischen diesen beiden Zeitpunkten.
- Ein Datum hat kein Fenster, wenn es in `holidays` steht; sonst gilt `week[Wochentag]` oder kein Fenster.
- `nextWorkStart(at)`: `at`, wenn `at` in einem Fenster liegt (Beginn eingeschlossen, Ende ausgeschlossen); sonst der Beginn des nächsten Fensters.
- `addWorkMinutes(from, 0) == from`, auch außerhalb der Arbeitszeit. Für `minutes > 0` der früheste Zeitpunkt, bis zu dem ab `from` genau `minutes` Arbeitsminuten vergangen sind (Freitag 17 Uhr, nicht Montag 8 Uhr).
- `subtractWorkMinutes(from, 0) == from`. Für `minutes > 0` der späteste Zeitpunkt `t` mit `workMinutesBetween(t, from) == minutes` (Montag 8 Uhr, nicht Freitag 17 Uhr).
- `workMinutesBetween(from, to)`: Arbeitsminuten in `[from, to)`; für `from > to` der negative Wert von `workMinutesBetween(to, from)`.
- `minutes < 0` und Zeitpunkte mit Sekunden- oder Nanosekundenanteil führen zu `IllegalArgumentException`.
- `WorkWindow` verlangt `0 <= startMinuteOfDay < endMinuteOfDay <= 1440`. `ProjectCalendar` verlangt je Tag aufsteigende, sich nicht überlappende Fenster. Beides sonst `IllegalArgumentException` im `init`.
- Hat `week` an keinem Wochentag ein Fenster, werfen `nextWorkStart`, `addWorkMinutes` und `subtractWorkMinutes` (für `minutes > 0`) sofort `IllegalStateException`.
- Die Methoden gehen tageweise vor, nie minutenweise.

- [ ] **Schritt 1: Fehlschlagenden Test für die ArchUnit-Regel mit Gegenprobe schreiben.** `PlanningCoreRuleTest`, gewöhnlicher Jupiter-Test mit `ClassFileImporter`. `UsesJdbc.kt`: `class UsesJdbc(val ds: javax.sql.DataSource)`.

```kotlin
@Test fun `the rule rejects a class that uses JDBC`() {
    val classes = ClassFileImporter().importPackages("org.protrack.architecture.fixture.impurecore")
    val result = PlanningCoreRule.pure("org.protrack.architecture.fixture.impurecore").evaluate(classes)
    assertThat(result.hasViolation()).isTrue()
    assertThat(result.failureReport.toString()).contains("UsesJdbc").contains("javax.sql.DataSource")
}

@Test fun `planning core depends only on the Kotlin and Java standard library`() {
    val classes = ClassFileImporter().withImportOption(ImportOption.DoNotIncludeTests()).importPackages("org.protrack.planning.core")
    assertThat(classes).isNotEmpty()
    PlanningCoreRule.pure("org.protrack.planning.core").check(classes)
}
```

- [ ] **Schritt 2: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.architecture.PlanningCoreRuleTest"`. Erwartet: Kompilierfehler, `PlanningCoreRule` unbekannt.
- [ ] **Schritt 3: Kleinste Umsetzung.** `object PlanningCoreRule` in der Testdatei mit `fun pure(pkg: String): ArchRule`: Klassen in `pkg..` dürfen nur von Klassen in `pkg..`, `java..`, `kotlin..` und `org.jetbrains.annotations..` abhängen.
- [ ] **Schritt 4: Test ausführen (lokal).** Gleicher Befehl. Erwartet: der erste Test grün; der zweite rot bei `assertThat(classes).isNotEmpty()`, weil das Paket noch keine Klasse hat. Er wird in Schritt 9 grün.

- [ ] **Schritt 5: Fehlschlagenden Kalendertest schreiben (Prüfschwerpunkt 4).** `WorkCalendarTest`. `cal = Calendars.office()`. Alle Zeiten liegen im Jahr 2027 und stehen im Test als `berlin("2027-…")`; der 4. Januar 2027 ist ein Montag. `add`, `sub`, `next`, `between` stehen für die vier Methoden.

| Testname | Aufruf | Erwartet |
|---|---|---|
| `a full work day ends at closing time, one minute more lands on the next morning` | `add(01-04T08:00, 480)` | `01-04T17:00` |
| | `add(01-04T08:00, 481)` | `01-05T08:01` |
| | `add(01-04T11:30, 60)` | `01-04T13:30` |
| `adding skips the weekend` | `add(01-08T16:00, 120)` | `01-11T09:00` |
| `adding skips a holiday` | mit `office(holidays = setOf(2027-01-06))`: `add(01-05T16:00, 120)` | `01-07T09:00` |
| `zero minutes change nothing, even outside work time` | `add(01-09T10:00, 0)`, `sub(01-09T10:00, 0)` | beide `01-09T10:00` |
| `nextWorkStart keeps a work instant and moves everything else to the next window` | `next(01-04T09:15)` | `01-04T09:15` |
| | `next(01-04T07:00)` | `01-04T08:00` |
| | `next(01-04T12:00)` | `01-04T13:00` |
| | `next(01-04T17:00)` | `01-05T08:00` |
| | `next(01-09T10:00)` | `01-11T08:00` |
| `subtracting goes back over the weekend and lands on a window start` | `sub(01-11T09:00, 120)` | `01-08T16:00` |
| | `sub(01-11T08:00, 480)` | `01-08T08:00` |
| `work minutes between two instants, in both directions` | `between(01-08T16:00, 01-11T09:00)` | `120` |
| | `between(01-11T09:00, 01-08T16:00)` | `-120` |
| | `between(01-08T17:00, 01-11T08:00)` | `0` |
| `office hours are unaffected by the switch` | `add(03-26T16:00, 120)` | `03-29T09:00` |
| | `between(03-26T08:00, 03-29T17:00)` | `960` |
| `a calendar without work time fails fast instead of searching forever` | `none = ProjectCalendar(Calendars.BERLIN, emptyMap(), emptySet())`; in `assertTimeoutPreemptively(Duration.ofSeconds(1))`: `none.add(01-04T08:00, 1)`, `none.next(01-04T08:00)`, `none.sub(01-04T08:00, 1)` | je `IllegalStateException` |
| `invalid windows, negative minutes and instants with seconds are refused` | `WorkWindow(600, 600)`, `WorkWindow(-1, 60)`, `WorkWindow(0, 1441)`; `ProjectCalendar(Calendars.BERLIN, mapOf(DayOfWeek.MONDAY to listOf(WorkWindow(480, 720), WorkWindow(700, 800))), emptySet())`; `add(01-04T08:00, -1)`; `add(berlin("2027-01-04T08:00").plusSeconds(30), 1)` | je `IllegalArgumentException` |

- [ ] **Schritt 6: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.planning.core.WorkCalendarTest"`. Erwartet: Kompilierfehler, `ProjectCalendar`, `WorkWindow`, `Calendars` unbekannt.
- [ ] **Schritt 7: Kleinste Umsetzung.** `ProjectCalendar.kt`, `Calendars.kt`.
- [ ] **Schritt 8: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 9: Regel am echten Paket (lokal).** Befehl aus Schritt 2. Erwartet: beide Tests grün. Gegenprobe mit Rücknahme: in `ProjectCalendar.kt` `import org.springframework.stereotype.Component` und `@Component` an `ProjectCalendar` setzen; erwartet rot mit `org.springframework.stereotype.Component` im Bericht; zurücknehmen.
- [ ] **Schritt 10: Commit.** `git add ProjectCalendar.kt WorkCalendarTest.kt Calendars.kt PlanningCoreRuleTest.kt UsesJdbc.kt stufe-0-ist-aufwand.md`, Nachricht `feat(planning): rechne Arbeitsminuten nach dem Projektkalender`.

Nicht in Stufe 0: Ausnahmen und Fenster in der Umstellungsstunde (Stufe 2, S2-1).

---

### Aufgabe 29: Rechenkern: `computePlan` mit Vorwärts- und Rückwärtsrechnung und Zykluserkennung (S0-8)

**Dateien:**
- Anlegen: `app/src/main/kotlin/org/protrack/planning/core/PlanModel.kt` (`DependencyType`, `PlanTask`, `PlanDependency`, `PlanInput`, `PlannedTask`, `PlanResult`)
- Anlegen: `app/src/main/kotlin/org/protrack/planning/core/PlanCalculator.kt` (`computePlan`)
- Test: `app/src/test/kotlin/org/protrack/planning/core/PlanCalculatorTest.kt`

**Schnittstellen:**
- Verbraucht: `ProjectCalendar` (Aufgabe 28), `Calendars`.
- Liefert: `computePlan` und die Typen des Rechenkerns. Signatur im Kopf, Abschnitt „Rechenkern".

Festlegungen zum Verfahren (6.1, 6.2):

1. **Eingabeprüfung in dieser Reihenfolge**, erste Verletzung gewinnt: doppelte Aufgaben-ID → `Invalid(DUPLICATE_TASK, id)`; `durationMin < 0` → `Invalid(NEGATIVE_DURATION, id)`; Abhängigkeit nennt unbekannte Aufgabe → `Invalid(UNKNOWN_TASK, unbekannte ID)`; Art ungleich `FS` → `Invalid(UNSUPPORTED_DEPENDENCY_TYPE, Nachfolger)`; `lagMin < 0` → `Invalid(NEGATIVE_LAG, Nachfolger)`; `calendar.week` hat an keinem Wochentag ein Fenster → `Invalid(CALENDAR_WITHOUT_WORK_TIME, null)`. Innerhalb einer Regel gilt die Reihenfolge der Eingabe.
2. **Zyklus:** `Cycle(path)`, wobei für jedes `i` eine Abhängigkeit `path[i] → path[(i + 1) % path.size]` existiert und `path[0]` das Zyklusmitglied mit dem kleinsten Index in `tasks` ist. Eine Abhängigkeit einer Aufgabe auf sich selbst ergibt `Cycle(listOf(id))`.
3. **Leere Aufgabenliste:** `Planned(emptyList(), projectStart)`.
4. **Vorwärts**, in topologischer Reihenfolge: `driven(t) = max(projectStart, max über Vorgänger p von addWorkMinutes(p.end, lagMin))`. `start = nextWorkStart(driven)` bei `durationMin > 0`, sonst `start = driven`. `end = addWorkMinutes(start, durationMin)`. Ein Meilenstein nach einer Aufgabe, die Freitag um 17 Uhr endet, steht also auf Freitag 17 Uhr.
5. `Planned.projectEnd` ist das größte `end`.
6. **Rückwärts:** Bezugspunkt ist `input.projectEnd ?: Planned.projectEnd`. `lateEnd(t) = min über Nachfolger s von subtractWorkMinutes(s.lateStart, lagMin)`, ohne Nachfolger der Bezugspunkt. `lateStart = subtractWorkMinutes(lateEnd, durationMin)`.
7. **Puffer:** `totalFloatMin = workMinutesBetween(start, lateStart)`. `critical = totalFloatMin <= 0`.
8. Doppelte Abhängigkeiten zwischen demselben Paar sind erlaubt; es gilt die strengere.
9. Topologische Sortierung und Zyklussuche sind iterativ. Ein Netz mit 50 000 Aufgaben in einer Kette darf keinen `StackOverflowError` auslösen.
10. Zwei Zeitpunkte mit `workMinutesBetween == 0` (Freitag 17 Uhr und Montag 8 Uhr) sind für die Rechnung gleichwertig. Tests vergleichen `lateEnd` deshalb über `totalFloatMin`.

Hilfen in der Testdatei: `id(n) = UUID(0, n.toLong())`, `task(n, dur)`, `dep(a, b, lag = 0, type = FS)`, `plan(tasks, deps, projectEnd = null) = computePlan(PlanInput(Calendars.office(), berlin("2027-01-04T08:00"), projectEnd, tasks, deps))`, `planned(result) = (result as PlanResult.Planned)`. In den Tabellen steht `n:d` für `task(n, d)`, `a→b` für `dep(a, b)`, `t1` für die erste Aufgabe des Ergebnisses; Zeiten wie in Aufgabe 28.

- [ ] **Schritt 1: Fehlschlagenden Test für gültige Netze schreiben.** `PlanCalculatorTest`:

| Testname | Eingabe | Zusicherung |
|---|---|---|
| `a chain of two days - forward dates, zero float, both critical` | `1:480`, `2:480`; `1→2` | IDs `[id(1), id(2)]`; `t1` von `01-04T08:00` bis `01-04T17:00`; `t2` von `01-05T08:00` bis `01-05T17:00`; `projectEnd == 01-05T17:00`; Puffer `[0, 0]`; `critical` `[true, true]`; `lateStart` gleich `start` bei beiden |
| `a short parallel task has float and is not critical` | `1:480`, `2:480`, `3:120`; `1→2` | `t3.start == 01-04T08:00`; `t3.totalFloatMin == 840` (960 Minuten Projekt minus 120 Minuten Dauer); nicht kritisch |
| `lag is counted in work minutes across the weekend` | `1:2400`, `2:60`; `1→2` mit `lag = 480` | `t1.end == 01-08T17:00` (Freitag); `t2.start == 01-12T08:00` (Versatz ein Arbeitstag: Montag; Start Dienstag) |
| `lag across a holiday` | Kalender `office(holidays = setOf(2027-01-06))`; `1:960`, `2:60`; `1→2` mit `lag = 60` | `t2.start == 01-07T09:00` |
| `a milestone has duration zero and stays at the end of its predecessor` | `1:2400`, `2:0`; `1→2` | `t2.start == t2.end == 01-08T17:00`; `t2.totalFloatMin == 0` |
| `a project start outside work time moves the first task to the next window` | `projectStart = 01-09T10:00`; `1:60` | `t1.start == 01-11T08:00` |
| `a later project end gives float, an earlier one gives negative float` | `1:480`, `2:480`; `1→2`; `projectEnd = 01-06T17:00` | Puffer `[480, 480]`, `critical` `[false, false]`, `Planned.projectEnd == 01-05T17:00` |
| | dasselbe mit `projectEnd = 01-04T17:00` | Puffer `[-480, -480]`, `critical` `[true, true]` |
| `no tasks - the project ends where it starts` | keine Aufgaben | `PlanResult.Planned(emptyList(), berlin("2027-01-04T08:00"))` |
| `output order follows input order, not dependency order` | Aufgaben in der Reihenfolge `2:60`, `1:60`; `1→2` | IDs `[id(2), id(1)]`; `tasks[0].start == 01-04T09:00` |
| `duplicate dependencies between one pair - the larger lag wins` | `1:60`, `2:60`; `1→2` mit `lag = 0` und `1→2` mit `lag = 120` | `t2.start == 01-04T11:00` |
| `a chain of 50 000 tasks is calculated without stack overflow` | `n:60` für n = 1 … 50 000; `n→n+1` | Puffer der letzten Aufgabe `0`; `Calendars.office().workMinutesBetween(projectStart, projectEnd) == 3_000_000` |

- [ ] **Schritt 2: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.planning.core.PlanCalculatorTest"`. Erwartet: Kompilierfehler, `computePlan` und `PlanInput` unbekannt.
- [ ] **Schritt 3: Kleinste Umsetzung.** `PlanModel.kt`, `PlanCalculator.kt` mit den Regeln 3 bis 10 für gültige, zyklenfreie Netze.
- [ ] **Schritt 4: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 5: Commit.** `git add PlanModel.kt PlanCalculator.kt PlanCalculatorTest.kt`, Nachricht `feat(planning): rechne Termine und Puffer vorwärts und rückwärts`.

- [ ] **Schritt 6: Fehlschlagenden Test für ungültige Eingaben und Zyklen schreiben.** In `PlanCalculatorTest`. `R` steht für `PlanResult.Invalid.Reason`.

| Testname | Eingabe | Zusicherung |
|---|---|---|
| `invalid inputs are reported with reason and task` | `1:60`, `1:30` | `Invalid(R.DUPLICATE_TASK, id(1))` |
| | `1:-1` | `Invalid(R.NEGATIVE_DURATION, id(1))` |
| | `1:60`; `1→9` | `Invalid(R.UNKNOWN_TASK, id(9))` |
| | `1:60`, `2:60`; `1→2` mit `lag = -1` | `Invalid(R.NEGATIVE_LAG, id(2))` |
| `dependency types other than FS are not calculated in stage 0` | parametrisiert mit `SS`, `FF`, `SF`: `1:60`, `2:60`; `dep(1, 2, type = type)` | `Invalid(R.UNSUPPORTED_DEPENDENCY_TYPE, id(2))` |
| `a calendar without work time is invalid and returns at once` | Kalender `ProjectCalendar(Calendars.BERLIN, emptyMap(), emptySet())`; `1:60`; in `assertTimeoutPreemptively(Duration.ofSeconds(1))` | `Invalid(R.CALENDAR_WITHOUT_WORK_TIME, null)` |
| `cycles are reported as a path starting at the earliest task of the input` | `1:60`, `2:60`; `1→2`, `2→1` | `Cycle(listOf(id(1), id(2)))` |
| | `1:60`; `1→1` | `Cycle(listOf(id(1)))` |
| | vier Aufgaben; `1→2`, `2→3`, `3→4`, `4→2` | `Cycle(listOf(id(2), id(3), id(4)))` |
| `a cycle at the end of a chain of 50 000 tasks is found without stack overflow` | Kette wie oben, dazu `50000→49999` | `Cycle(listOf(id(49_999), id(50_000)))` |

- [ ] **Schritt 7: Test ausführen (lokal).** Gleicher Befehl. Erwartet: jeder neue Fall ist rot, mit einer Ausnahme oder mit `Planned` statt `Invalid` oder `Cycle`.
- [ ] **Schritt 8: Kleinste Umsetzung.** Regeln 1 und 2 in `PlanCalculator.kt`; die Zyklussuche ist iterativ (Regel 9).
- [ ] **Schritt 9: Test ausführen (lokal).** Gleicher Befehl, dazu `./gradlew :app:test --tests "org.protrack.architecture.PlanningCoreRuleTest"`. Erwartet: beide grün.
- [ ] **Schritt 10: Commit.** `git add PlanCalculator.kt PlanCalculatorTest.kt stufe-0-ist-aufwand.md`, Nachricht `feat(planning): erkenne Zyklen und ungültige Eingaben`.

Nicht in Stufe 0: manueller Planungsmodus und negativer Versatz (Stufe 2, S2-1; Stufe 3, S3-1).

---

### Aufgabe 30: Rechenkern: Property-Tests (keine Zyklen, Vorgänger vor Nachfolger, Idempotenz) (S0-8)

**Dateien:**
- Test: `app/src/test/kotlin/org/protrack/planning/core/PlanProperties.kt`
- Test: `app/src/test/kotlin/org/protrack/planning/core/PlanGenerators.kt`
- Test: `app/src/test/kotlin/org/protrack/planning/core/PlanCalculatorPropertyTest.kt`
- Ändern nur bei rotem Test: `app/src/main/kotlin/org/protrack/planning/core/PlanCalculator.kt`

**Schnittstellen:**
- Verbraucht: `computePlan` (Aufgabe 29), Kotest Property und `kotlinx-coroutines-core` aus dem Versionskatalog.
- Liefert (nur Testcode):

```kotlin
package org.protrack.planning.core

typealias Calculator = (PlanInput) -> PlanResult

object PlanGenerators {
    val CONFIG = PropTestConfig(seed = 20261204, iterations = 300)
    /** Calendars.office(), projectStart = berlin("2027-01-04T08:00"). 1 bis 60 Aufgaben, Dauer 0 bis 2 400,
     *  Abhängigkeiten nur von kleinerem zu größerem Index, Versatz 0 bis 960, Reihenfolge der Aufgaben gemischt. */
    val acyclicNet: Arb<PlanInput>
    /** Ein acyclicNet mit mindestens zwei Aufgaben und einer zusätzlichen Abhängigkeit, die einen Zyklus schließt. */
    val cyclicNet: Arb<PlanInput>
}

object PlanProperties {
    suspend fun cyclesAreReportedWithAValidPath(calc: Calculator)
    suspend fun predecessorsComeBeforeSuccessors(calc: Calculator)
    suspend fun recalculationIsIdempotent(calc: Calculator)
}
```

Die Eigenschaften nutzen `checkAll(PlanGenerators.CONFIG, …)` und `assertThat` von AssertJ, damit eine Verletzung als `AssertionError` erscheint:

- `cyclesAreReportedWithAValidPath` (über `cyclicNet`): Das Ergebnis ist `Cycle`; für jedes `i` existiert die Abhängigkeit `path[i] → path[(i + 1) % size]`; keine ID kommt doppelt vor.
- `predecessorsComeBeforeSuccessors` (über `acyclicNet`): Das Ergebnis ist `Planned` und enthält jede Aufgabe genau einmal in Eingabereihenfolge. Für jede Aufgabe gilt `workMinutesBetween(start, end) == durationMin`. Für jede Abhängigkeit gilt `workMinutesBetween(pred.end, succ.start) >= lagMin`. Kein Start liegt vor `projectStart`.
- `recalculationIsIdempotent` (über `acyclicNet`): Dieselbe Eingabe ein zweites Mal gerechnet ergibt dasselbe Ergebnis.

- [ ] **Schritt 1: Fehlschlagenden Test schreiben, der zeigt, dass jede Eigenschaft einen fehlerhaften Rechner erkennt.** `PlanCalculatorPropertyTest`:

```kotlin
private val real: Calculator = ::computePlan

private val ignoresDependencies: Calculator = { computePlan(it.copy(dependencies = emptyList())) }
private val neverSeesCycles: Calculator = { PlanResult.Planned(emptyList(), it.projectStart) }
private fun driftsOnSecondCall(): Calculator {
    var calls = 0
    return { input -> if (calls++ % 2 == 0) computePlan(input) else computePlan(input.copy(tasks = input.tasks.map { it.copy(durationMin = it.durationMin + 1) })) }
}

@Test fun `each property fails for a calculator with the matching defect`() = runBlocking<Unit> {
    assertThrows<AssertionError> { PlanProperties.cyclesAreReportedWithAValidPath(neverSeesCycles) }
    assertThrows<AssertionError> { PlanProperties.predecessorsComeBeforeSuccessors(ignoresDependencies) }
    assertThrows<AssertionError> { PlanProperties.recalculationIsIdempotent(driftsOnSecondCall()) }
}

@Test fun `cycles are reported with a valid path`() = runBlocking { PlanProperties.cyclesAreReportedWithAValidPath(real) }
@Test fun `predecessors come before successors`() = runBlocking { PlanProperties.predecessorsComeBeforeSuccessors(real) }
@Test fun `recalculation is idempotent`() = runBlocking { PlanProperties.recalculationIsIdempotent(real) }
```

- [ ] **Schritt 2: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.planning.core.PlanCalculatorPropertyTest"`. Erwartet: Kompilierfehler, `PlanProperties` und `PlanGenerators` unbekannt. Zwischenstand: beide Objekte mit leeren Eigenschaften; dann ist der erste Test rot, weil keine Eigenschaft einen `AssertionError` wirft. Das ist der rote Schritt der Eigenschaften.
- [ ] **Schritt 3: Kleinste Umsetzung.** `PlanGenerators.kt` und `PlanProperties.kt`.
- [ ] **Schritt 4: Test ausführen (lokal).** Gleicher Befehl. Erwartet: Der erste Test ist grün. Die drei Tests gegen `real` sind grün oder nennen ein geschrumpftes Gegenbeispiel.
- [ ] **Schritt 5: Gegenbeispiele beheben.** Je Gegenbeispiel zuerst einen Test mit festen Werten in `PlanCalculatorTest` ergänzen (rot), dann `PlanCalculator.kt` ändern (grün). Eigenschaft und Generator werden nicht abgeschwächt.
- [ ] **Schritt 6: Test ausführen (lokal).** `./gradlew :app:test --tests "org.protrack.planning.core.*"`. Erwartet: grün.
- [ ] **Schritt 7: Ganze Suite (testbox).** `./ci.sh`. Erwartet: grün.
- [ ] **Schritt 8: Commit.** `git add PlanProperties.kt PlanGenerators.kt PlanCalculatorPropertyTest.kt stufe-0-ist-aufwand.md` und gegebenenfalls `PlanCalculator.kt`, `PlanCalculatorTest.kt`, Nachricht `test(planning): prüfe den Rechenkern mit Property-Tests`.

Nicht in Stufe 0: drei weitere Eigenschaften (Eingabereihenfolge, Puffer nie negativ, eigene Eigenschaft „immer geplant") samt ihren fehlerhaften Rechnern `reversesOutput`, `dependsOnOrder`, `negativeFloat` (Stufe 2, S2-1).

---

### Aufgabe 31: Netzlimit messen und ADR 0004 (S0-8)

**Dateien:**
- Anlegen: `perf/src/main/kotlin/org/protrack/perf/data/PlanNetworkGenerator.kt`
- Anlegen: `perf/src/main/kotlin/org/protrack/perf/load/NetLimitMeasurement.kt`
- Anlegen: `perf/src/main/kotlin/org/protrack/perf/eval/NetLimitEvaluator.kt`
- Ändern: `perf/build.gradle.kts` (Aufgaben `measureNetLimit`, `evaluateNetLimit`)
- Anlegen: `perf/scripts/measure-netlimit.sh`
- Test: `perf/src/test/kotlin/org/protrack/perf/data/PlanNetworkGeneratorTest.kt`
- Test: `perf/src/test/kotlin/org/protrack/perf/eval/NetLimitEvaluatorTest.kt`
- Test: `perf/src/test/kotlin/org/protrack/perf/load/NetLimitMeasurementTest.kt`
- Test: `perf/src/test/kotlin/org/protrack/perf/eval/NetLimitResultsTest.kt`
- Anlegen (Rohergebnisse): `perf/results/netzlimit-<N>/<jjjj-mm-tt>/rechenkern-<S|M>-<cold|warm>-<1..3>.json`
- Anlegen: `docs/adr/0004-netzlimit.md`

**Schnittstellen:**
- Verbraucht: `computePlan`, `PlanInput`, `ProjectCalendar` (Aufgaben 28 bis 30); `MeasurementResult`, `OperationStats`, `LatencyRecorder`, `ResultWriter`, `FileHash` (Aufgabe 11; Signatur im Kopf, Abschnitt „Messdateien"); `perf/budgets.json` mit `profiles.S.operations["planning.recalculate"].p95Ms` und `decidedAt`, `BudgetsFrozenTest` (Aufgabe 15).
- Liefert:

```kotlin
package org.protrack.perf.data

object PlanNetworkGenerator {
    /** taskCount Aufgaben und genau taskCount * 3 / 2 Abhängigkeiten (FS), zyklenfrei, für gleiche Argumente gleich. */
    fun generate(taskCount: Int, seed: Long): PlanInput
}
```

```kotlin
package org.protrack.perf.eval

object NetLimitEvaluator {
    val SIZES = listOf(1_000, 2_000, 5_000, 10_000, 20_000, 50_000)
    /** Größtes N aus SIZES, bei dem jede Datei mit hardwareProfile S und networkTasks <= N das Budget im p95 hält. null, wenn schon 1 000 es verletzt. */
    fun netLimit(results: List<MeasurementResult>, budgetP95Ms: Double): Int?
    /** Leere Liste, wenn jede Größe aus SIZES für beide Profile, beide Zustände und die Läufe 1 bis 3 genau eine Datei hat; sonst je Lücke ein Text. */
    fun completeness(results: List<MeasurementResult>): List<String>
    /** Tabelle je N, Profil und Zustand; letzte Zeile "Netzlimit: <N> Aufgaben" oder "Netzlimit: unter 1000 Aufgaben". */
    fun report(results: List<MeasurementResult>, budgetP95Ms: Double): String
}
```

`object NetLimitMeasurement` in `org.protrack.perf.load` mit `data class Args(val profile: String, val state: String, val run: Int, val tasks: Int, val warmUp: Duration)`, `fun parse(args: Array<String>): Args`, `fun run(args: Args, resultsRoot: Path, budgets: Path): Path` (Pfad der geschriebenen Datei) und `@JvmStatic fun main(args: Array<String>)`.

Festlegungen zur Messung:

- **Netz:** Kalender Montag bis Freitag 8 bis 12 und 13 bis 17 Uhr in `Europe/Berlin` mit 10 Feiertagen je Jahr. Die feste Liste im Generator: 1. und 6. Januar, 1. Mai, 15. August, 3. Oktober, 1. November, 24., 25., 26. und 31. Dezember, für jedes Jahr von 2027 bis 2226. `projectStart = 2027-01-04T07:00:00Z`. Aufgabe `i` hat die ID `UUID(0, i)` und eine Dauer gleichverteilt aus 0 bis 2 400 Minuten in Schritten von 60. Jede Aufgabe `i >= 1` erhält einen Vorgänger aus den höchstens 50 vorhergehenden Indizes; die übrigen Abhängigkeiten bis zur Zahl `taskCount * 3 / 2` verbinden ein zufälliges Paar mit Abstand 1 bis 50, jedes Paar höchstens einmal. Versatz gleichverteilt aus 0, 60, 480. Zufall nur aus `java.util.Random(seed)`. Die Messung nutzt `seed = 1`.
- **Ein Lauf** ist ein Aufruf von `NetLimitMeasurement` in einer neuen JVM für eine Größe N. Zustand `cold`: keine Vorläufe, 30 gemessene Aufrufe von `computePlan` ab dem ersten. Zustand `warm`: 120 Sekunden lang `computePlan` auf demselben Netz ohne Aufzeichnung, dann 30 gemessene Aufrufe. Ein Aufruf, der nicht `Planned` liefert, zählt als Fehler.
- **Profile** nach Messregel 2, ohne PostgreSQL: S mit `-XX:ActiveProcessorCount=1 -Xmx1536m`, M mit `-XX:ActiveProcessorCount=2 -Xmx3g`.
- **Inhalt der Datei:** `suite = "rechenkern"`, `task = "S0-8"`, `dataset = { name: "net", seed: 1, openWorkItems: 0, networkTasks: N }`, eine Operation `planning.recalculate`, `gauges` leer. `environment`: `host` = Rechnername, `cpuLimit` = `1` oder `2`, `memoryLimit` = `1536m` oder `3g`, `budgetsSha256` = `FileHash.sha256(budgets)`. Die übrigen Pflichtfelder füllt der Lauf wie `PerfMain` in Aufgabe 14.
- **Umfang:** 6 Größen × 2 Profile × 2 Zustände × 3 Läufe = 72 Dateien.
- **Ablage:** `ResultWriter.write(result, resultsRoot.resolve("netzlimit-$N"))`. Das ergibt `perf/results/netzlimit-<N>/<datum>/rechenkern-<profil>-<zustand>-<lauf>.json`.
- **Gradle-Aufgaben:** `measureNetLimit` und `evaluateNetLimit` sind `JavaExec`-Aufgaben mit `systemProperty("protrack.repo.root", rootDir.absolutePath)` und `workingDir = rootDir`. `measureNetLimit` setzt die JVM-Optionen des Profils. Aufruf: `./gradlew :perf:measureNetLimit -Pprofile=S -Pstate=cold -Prun=1 -Ptasks=5000`. `main` liest `System.getProperty("protrack.repo.root") ?: error("protrack.repo.root is not set")` und ruft `run(parse(args), <repo>/perf/results, <repo>/perf/budgets.json)`.
- **Skript:** `perf/scripts/measure-netlimit.sh` prüft zuerst, dass `git status --porcelain -- . ':!perf/results'` leer ist und `./gradlew :perf:test --tests "org.protrack.perf.eval.BudgetsFrozenTest"` grün ist (ADR 0002 angenommen, Datum gleich `decidedAt`). Dann ruft es `measureNetLimit` für alle 72 Kombinationen in der Reihenfolge Profil, Zustand, Lauf, Größe auf und bricht beim ersten Fehler ab. Mit `--dry-run` gibt es je Zeile einen Befehl aus und führt nichts aus.
- **Auswertung:** `./gradlew :perf:evaluateNetLimit` liest alle Dateien der Suite `rechenkern` unter `perf/results/` und das Budget aus `perf/budgets.json` und schreibt `NetLimitEvaluator.report` auf die Standardausgabe. Zeilenform der Tabelle: `| N | Profil | Zustand | p95 max | p99 max | Budget p95 | hält |`, je Zeile das schlechteste p95 und p99 der drei Läufe.
- **G2:** Der Ausgang ist günstig, wenn das Netzlimit mindestens `DatasetProfile.ARCH_1M.hotProjectNetworkTasks` (5 000) beträgt.

- [ ] **Schritt 1: Fehlschlagenden Test für den Netzgenerator schreiben.** `PlanNetworkGeneratorTest`:

| Testname | Zusicherung |
|---|---|
| `net has n tasks and one and a half times as many dependencies` | parametrisiert mit n = 1 000 und 5 000, `net = generate(n, 1)`: `tasks.size == n`; `dependencies.size == n * 3 / 2`; die Paare `(predecessor, successor)` sind paarweise verschieden; alle Arten `FS`; alle `lagMin` aus `{0, 60, 480}`; `projectStart == Instant.parse("2027-01-04T07:00:00Z")` |
| `the calendar has ten holidays in every year` | `holidays.size == 2_000`; `holidays.count { it.year == 2027 } == 10`; `LocalDate.parse("2027-10-03")` ist enthalten |
| `same arguments give the same net, another seed gives another` | `generate(1_000, 1) == generate(1_000, 1)`; `generate(1_000, 2) != generate(1_000, 1)` |
| `the net can be planned and every task except the first has a predecessor` | `computePlan(generate(2_000, 1))` ist `Planned` mit 2 000 Aufgaben; 1 999 verschiedene Nachfolger |
| `the largest net ends inside the holiday range` | `(computePlan(generate(50_000, 1)) as PlanResult.Planned).projectEnd` liegt vor `2227-01-01T00:00:00Z` |

- [ ] **Schritt 2: Test ausführen (lokal).** `./gradlew :perf:test --tests "org.protrack.perf.data.PlanNetworkGeneratorTest"`. Erwartet: Kompilierfehler, `PlanNetworkGenerator` unbekannt.
- [ ] **Schritt 3: Kleinste Umsetzung.** `PlanNetworkGenerator.kt`. Ist nur der letzte Test rot, wird der Jahresbereich der Feiertage verlängert und die Zahl im zweiten Test angepasst; das Netz bleibt.
- [ ] **Schritt 4: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 5: Commit.** `git add PlanNetworkGenerator.kt PlanNetworkGeneratorTest.kt`, Nachricht `feat(perf): erzeuge deterministische Netze für die Messung des Rechenkerns`.

- [ ] **Schritt 6: Fehlschlagenden Test für die Auswertung schreiben (Schwelle vor Messung).** `NetLimitEvaluatorTest`. `r(n, profile, state, run, p95)` baut ein `MeasurementResult` der Suite `rechenkern` mit einer Operation `planning.recalculate`, deren `p95` und `p99` gleich `p95` sind. `all(p95: (Int) -> Double)` liefert die 72 Ergebnisse aller Kombinationen. Budget in allen Fällen `100.0`.

| Testname | Eingabe | Zusicherung |
|---|---|---|
| `the limit is the largest size whose every S run keeps the budget` | `all { n -> n / 100.0 }` | `netLimit == 10_000` (10 000 hält mit 100 ms, 20 000 nicht) |
| `a single slow S run of a size ends the limit below it` | `all { 10.0 }`, darin `(5_000, S, cold, 2)` mit `500.0` | `2_000` |
| `a larger size that holds does not rescue a smaller one that fails` | `all { n -> if (n == 2_000) 500.0 else 10.0 }` | `1_000` |
| `M runs do not decide the limit` | `all { 10.0 }`, darin jeder M-Lauf mit `900.0` | `50_000` |
| `no limit if the smallest size fails` | `all { 500.0 }` | `null` |
| `completeness names every missing or duplicate run` | `all { 10.0 }` | `completeness` leer |
| | ohne `(20_000, M, warm, 3)` | genau `"missing: tasks=20000 profile=M state=warm run=3"` |
| | mit einem zweiten `(1_000, S, cold, 1)` | genau `"duplicate: tasks=1000 profile=S state=cold run=1"` |
| `the report lists the worst run per size and ends with the limit` | `report(all { n -> n / 100.0 }, 100.0)` | enthält die Zeile `\| 20000 \| S \| cold \| 200.0 \| 200.0 \| 100.0 \| nein \|`; die letzte Zeile ist `Netzlimit: 10000 Aufgaben`; für `all { 500.0 }` ist sie `Netzlimit: unter 1000 Aufgaben` |

- [ ] **Schritt 7: Test ausführen (lokal).** `./gradlew :perf:test --tests "org.protrack.perf.eval.NetLimitEvaluatorTest"`. Erwartet: Kompilierfehler, `NetLimitEvaluator` unbekannt.
- [ ] **Schritt 8: Kleinste Umsetzung.** `NetLimitEvaluator.kt`.
- [ ] **Schritt 9: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 10: Commit.** `git add NetLimitEvaluator.kt NetLimitEvaluatorTest.kt`, Nachricht `feat(perf): werte das Netzlimit gegen das Budget aus ADR 0002 aus`.

- [ ] **Schritt 11: Fehlschlagenden Test für Messlauf und Skript schreiben.** `NetLimitMeasurementTest`. `budgets` ist eine Datei im `@TempDir` mit dem Inhalt `{}`. `JsonMapper` ist `tools.jackson.databind.json.JsonMapper`.

| Testname | Aufruf | Zusicherung |
|---|---|---|
| `a cold run writes one result file with 30 samples and the budget hash and refuses to overwrite it` | `run(Args("S", "cold", 1, 1_000, Duration.ZERO), root, budgets)` | Pfad relativ zu `root` passt auf `netzlimit-1000/\d{4}-\d{2}-\d{2}/rechenkern-S-cold-1\.json`; `suite == "rechenkern"`, `task == "S0-8"`, `dataset.name == "net"`, `dataset.networkTasks == 1000`; `environment.budgetsSha256 == FileHash.sha256(budgets)` mit 64 Zeichen, `cpuLimit == "1"`, `memoryLimit == "1536m"`; genau eine Operation `planning.recalculate` mit `samples == 30` und `errors == 0`; derselbe Aufruf ein zweites Mal wirft |
| `a warm run computes for the warm-up time first and keeps exactly 30 samples` | `run(Args("S", "warm", 1, 1_000, Duration.ofMillis(50)), root, budgets)` | der Aufruf dauert mindestens 50 ms; `state == "warm"`; `samples == 30` |

`arguments set the warm-up to 120 seconds for warm runs only`, Fälle von `NetLimitMeasurement.parse`:

| Argumente | Ergebnis |
|---|---|
| `--profile=M --state=warm --run=2 --tasks=20000` | `Args("M", "warm", 2, 20_000, Duration.ofSeconds(120))` |
| `--profile=S --state=cold --run=1 --tasks=1000` | `warmUp == Duration.ZERO` |
| `--profile=S --state=hot --run=1 --tasks=1000` | `IllegalArgumentException` |
| `--profile=S --state=cold --run=4 --tasks=1000` | `IllegalArgumentException` |
| `--profile=L --state=cold --run=1 --tasks=1000` | `IllegalArgumentException` |
| `--profile=S --state=cold --run=1` (ein Argument fehlt) | `IllegalArgumentException` |

`the script checks the freeze first and then lists all 72 runs`: Der Test startet `bash perf/scripts/measure-netlimit.sh --dry-run` im Verzeichnis `protrack.repo.root`. Zusicherungen: Exit-Code 0; die erste Zeile beginnt mit `git status --porcelain`; die zweite enthält `BudgetsFrozenTest`; danach folgen genau 72 Zeilen, die mit `./gradlew :perf:measureNetLimit` beginnen; die erste davon endet auf `-Pprofile=S -Pstate=cold -Prun=1 -Ptasks=1000`, die letzte auf `-Pprofile=M -Pstate=warm -Prun=3 -Ptasks=50000`.

- [ ] **Schritt 12: Test ausführen (lokal).** `./gradlew :perf:test --tests "org.protrack.perf.load.NetLimitMeasurementTest"`. Erwartet: Kompilierfehler, `NetLimitMeasurement` unbekannt. Mit einem `NetLimitMeasurement`, dessen Methoden `TODO()` aufrufen: alle Fälle rot, der Skriptfall, weil die Datei fehlt.
- [ ] **Schritt 13: Kleinste Umsetzung.** `NetLimitMeasurement.kt`, die Aufgaben `measureNetLimit` und `evaluateNetLimit` in `perf/build.gradle.kts`, `perf/scripts/measure-netlimit.sh`. Im Vorlauf rechnet `run` dasselbe Netz wiederholt und verwirft die Zeiten.
- [ ] **Schritt 14: Test ausführen (lokal).** Gleicher Befehl. Erwartet: grün.
- [ ] **Schritt 15: Commit.** `git add NetLimitMeasurement.kt NetLimitMeasurementTest.kt perf/build.gradle.kts measure-netlimit.sh`, Nachricht `feat(perf): miss computePlan je Netzgröße, Profil und Zustand`.

- [ ] **Schritt 16: Fehlschlagenden Test über die echten Rohergebnisse schreiben.** `NetLimitResultsTest` liest unter `protrack.repo.root` alle Dateien der Suite `rechenkern` in `perf/results/`, das Budget aus `perf/budgets.json` und `docs/adr/0004-netzlimit.md`.

```kotlin
@Test fun `all 72 runs exist exactly once`() = assertThat(NetLimitEvaluator.completeness(results)).isEmpty()
@Test fun `no run has errors`() = assertThat(results.flatMap { it.operations }.sumOf { it.errors }).isEqualTo(0)
@Test fun `ADR 0004 states the limit the evaluator computes and the limits of the measurement`() {
    val limit = NetLimitEvaluator.netLimit(results, budgetP95Ms)
    assertThat(adr).contains("Netzlimit: ${limit ?: "unter 1000"} Aufgaben")
    assertThat(adr).contains("Alle Messungen stammen von einem einzigen Rechner.")
}
```

- [ ] **Schritt 17: Test ausführen (lokal).** `./gradlew :perf:test --tests "org.protrack.perf.eval.NetLimitResultsTest"`. Erwartet: rot; `completeness` nennt 72 fehlende Läufe und `0004-netzlimit.md` fehlt.
- [ ] **Schritt 18: Vorbedingung der Messung prüfen (Messregeln 1 und 4).** `perf/budgets.json` enthält unter `profiles.S.operations["planning.recalculate"]` ein `p95Ms` größer 0, `decidedAt` ist ein Datum, und ADR 0002 ist angenommen. Sonst wird nicht gemessen; Aufgabe 15 ist dann nicht abgeschlossen.
- [ ] **Schritt 19: Messung ausführen (testbox).** `perf/scripts/measure-netlimit.sh`. Dauer etwa zwei Stunden (36 warme Läufe mit je 120 Sekunden Vorlauf). Die 72 Dateien werden von `testbox` zurückgeholt (`rsync -a testbox:work/protrack/perf/results/ perf/results/`) und nicht bearbeitet. Bricht ein Lauf ab, wird nur dieser Lauf mit `./gradlew :perf:measureNetLimit …` wiederholt; eine bereits geschriebene Datei bleibt.
- [ ] **Schritt 20: Rohergebnisse einchecken.** `git add perf/results/netzlimit-1000 perf/results/netzlimit-2000 perf/results/netzlimit-5000 perf/results/netzlimit-10000 perf/results/netzlimit-20000 perf/results/netzlimit-50000`, Nachricht `perf(planning): lege die Rohergebnisse der Netzlimit-Messung ab`. Dieser Commit enthält keine andere Datei.
- [ ] **Schritt 21: Auswerten und ADR 0004 schreiben.** `./gradlew :perf:evaluateNetLimit` (lokal). `docs/adr/0004-netzlimit.md` mit dem Kopf aus dem Kopf, Abschnitt „ADR" (`Aufgabe: S0-8`, Status `vorgeschlagen`, bis ein Mensch geprüft hat) und diesem Inhalt:
  - **Kontext:** 6.2 verlangt ein hartes Netzlimit je Projekt; Definition des Netzlimits aus dem Kopf, Abschnitt „Rechenkern"; Budget `planning.recalculate` aus ADR 0002 mit Zahl und Datum.
  - **Entscheidung:** die letzte Zeile der Auswertung unverändert (`Netzlimit: <N> Aufgaben` oder `Netzlimit: unter 1000 Aufgaben`). Dazu der Satz, dass ein Projekt mit mehr Aufgaben im Netz als Ganzes in den asynchronen Modus wechselt (6.2).
  - **Belege:** die Tabelle aus `evaluateNetLimit` unverändert, Commit der Rohergebnisse, Pfade `perf/results/netzlimit-*/`, Rechnername, JVM-Version, die Werte für Profil M und für kalte Läufe zur Einordnung.
  - **Folgen:** Ausgang von G2: günstig, wenn das Limit mindestens 5 000 beträgt (heißes Projekt des Lastprofils), sonst ungünstig mit der Folge aus der Roadmap (asynchroner Modus wird Alltag, S2-3 wird zuerst dafür entworfen). Dazu der Absatz „Grenzen der Messung" wörtlich aus dem Kopf, Abschnitt „ADR", mit der Datenträgerart. Stufe 2 wiederholt die Messung mit Abhängigkeitsarten und Einschränkungen.
  - Das Budget wird in diesem ADR nicht geändert. Hält schon N = 1 000 das Budget nicht, steht das so im ADR und geht als ungünstiger Ausgang in G2 und G3.
- [ ] **Schritt 22: Test ausführen (lokal).** `./gradlew :perf:test --tests "org.protrack.perf.eval.NetLimitResultsTest" --tests "org.protrack.perf.eval.BudgetsFrozenTest"`. Erwartet: grün; `BudgetsFrozenTest` belegt, dass jede der 72 Dateien nicht vor `decidedAt` gemessen ist und den Hash der heutigen `perf/budgets.json` trägt. Danach `./ci.sh` (testbox), erwartet grün, darunter `ResultFilesTest` aus Aufgabe 11 über die 72 neuen Dateien. Den Abschnitt G2 des Nachweisberichts schreibt Aufgabe 17 aus denselben Dateien.
- [ ] **Schritt 23: Commit.** `git add 0004-netzlimit.md NetLimitResultsTest.kt stufe-0-ist-aufwand.md`, Nachricht `docs(adr): halte das Netzlimit für die synchrone Rechnung fest (ADR 0004)`.
## Gruppe D: Oberfläche, GANTT-Spike, Lizenzauftrag (Aufgaben 32 bis 39)

Regeln, die für alle Aufgaben dieser Gruppe gelten und nur hier stehen:

- **Neue Hauptversionen.** Importpfade, Konfigurations- und Ereignisnamen der Web-Pakete stammen aus `exports` und den `.d.ts`-Dateien unter `web/node_modules/<paket>/`, nicht aus dem Gedächtnis. Nennt eine Aufgabe einen solchen Namen ohne Fundstelle, ist er eine Erwartung; der Test der Aufgabe entscheidet.
- **Node-APIs ohne Typen.** `@types/node` steht nicht in der Versionstabelle und wird nicht eingebaut. Dateien, die `node:fs`, `node:crypto`, `node:child_process`, `node:os` oder `process` brauchen, liegen nur unter `web/perf/node/`. Der Ordner ist von `tsc` ausgenommen. Alle anderen Dateien lesen Dateien über `import.meta.glob` oder `?raw`.
- **Vitest-Umgebung.** Standard ist `jsdom`. Tests unter `web/perf/node/` und Tests, die die ESLint-API aufrufen, beginnen mit `// @vitest-environment node`.
- **Testbox.** `pnpm --dir web run ci`, `run e2e` und `run perf:gantt` laufen nur über `tb-run`. Davor steht dort immer `pnpm --dir web install --frozen-lockfile && pnpm --dir web exec playwright install chromium`; die Schritte nennen das als „Vorlauf".
- **Signaturen.** Was im Kopf unter „GANTT-Adapter", „Übersetzung" und „Messdateien" steht, wird hier nicht wiederholt.
- **Ist-Aufwand.** Der letzte Commit jeder Aufgabe enthält ihre Zeile `| <Nr.> | <Kürzel S0-x> | <Personentage> | <Datum> |` in `docs/nachweise/stufe-0-ist-aufwand.md`.

---

### Aufgabe 32: `web/`-Gerüst mit pnpm, Vite, TypeScript, ESLint, Prettier, Vitest, Playwright und Skript `ci` (S0-3)

**Dateien:**

- Anlegen: `web/package.json` (nach dem Kopf, Abschnitt „web/package.json"; das Skript `peers` und der Vorsatz `pnpm run peers && ` in `ci` erst ab Schritt 13), `web/pnpm-lock.yaml` (erzeugt), `web/.nvmrc` (`26.14.0`), `web/.gitignore` (`node_modules`, `dist`, `test-results`, `playwright-report`), `web/.prettierrc.json`, `web/.prettierignore`, `web/tsconfig.json`, `web/vite.config.ts`, `web/eslint.config.js`, `web/playwright.config.ts`, `web/index.html`, `web/src/main.tsx`, `web/src/App.tsx`, `web/src/test/setup.ts`, `web/scripts/check-peers.sh`
- Test: `web/src/App.test.tsx`, `web/src/lintConfig.test.ts`, `web/src/tsconfigStrict.test.ts`, `web/e2e/smoke.spec.ts`

**Schnittstellen:**

- Verbraucht: Repository aus Aufgabe 1.
- Liefert:
  - `web/src/App.tsx`: `export function App(props: { children?: ReactNode }): JSX.Element` (Typen aus `react` importiert). Rendert genau ein `<main>` und darin `props.children`.
  - Skripte des Kopfes (`peers` ab Schritt 13). `./ci.sh` (Aufgabe 6) ruft `pnpm --dir web run ci`.
  - Vitest sammelt `src/**/*.test.{ts,tsx}` und `perf/**/*.test.ts`, Playwright `e2e/**/*.spec.ts`.

Festgelegte Werte der Konfiguration:

| Datei | Inhalt, der nicht frei ist |
|---|---|
| `tsconfig.json` | `noEmit: true`, `target` und `lib` `ES2023` plus `DOM`, `DOM.Iterable`; `module: ESNext`, `moduleResolution: bundler`, `jsx: react-jsx`, `resolveJsonModule: true`, `verbatimModuleSyntax: true`, `skipLibCheck: true`, `types: ["vite/client"]`; `include: ["src", "e2e", "perf/*.ts", "*.config.ts"]`, `exclude: ["perf/node", "dist"]`. `strict: true` kommt erst in Schritt 10 dazu. |
| `vite.config.ts` | `defineConfig` aus `vitest/config`; Plugin `react()` ohne Optionen; `test.environment: 'jsdom'`, `test.setupFiles: ['src/test/setup.ts']`, `test.include` wie oben, `test.globals: false`; `preview.host: '127.0.0.1'`, `preview.port: 4173`, `preview.strictPort: true` |
| `src/test/setup.ts` | importiert `@testing-library/jest-dom/vitest` (Erwartung) und ruft nach jedem Test `cleanup()` aus `@testing-library/react` |
| `eslint.config.js` | Flat Config; `@eslint/js` empfohlen, `typescript-eslint` empfohlen (ohne Typinformation), `eslint-plugin-react-hooks` empfohlen; `globals.browser` für `src/**`, `globals.node` für `perf/node/**`, `scripts/**` und `*.config.*`; ignoriert `dist`, `test-results`, `playwright-report` |
| `.prettierrc.json` | `{ "singleQuote": true, "printWidth": 100 }` |
| `.prettierignore` | `dist`, `pnpm-lock.yaml`, `test-results`, `playwright-report` |
| `playwright.config.ts` | `testDir: 'e2e'`, ein Projekt `chromium`, `use.baseURL: 'http://127.0.0.1:4173'`, `use.locale: 'de-DE'`, `use.timezoneId: 'Europe/Berlin'`, `workers: 1`, `retries: 0`, `webServer.command: 'pnpm run build && pnpm exec vite preview'`, `webServer.url` gleich `baseURL`, `webServer.reuseExistingServer: false`. Kein `process`. |
| `index.html` | `<html lang="de">`, leeres `<title></title>`, im `<body>` nur `<div id="root"></div>` und das Modul-Skript `/src/main.tsx`. Kein sichtbarer Text. |

Schritte:

- [ ] **1. Werkzeuge prüfen.** `node --version` und `pnpm --version` ergeben lokal und auf der Testbox die Versionen des Kopfes; sonst Werkzeug installieren, nicht den Plan ändern.
- [ ] **2. Paketbeschreibung und Installation.** `web/package.json`, `web/.nvmrc`, `web/.gitignore` anlegen. `pnpm --dir web install`. Erwartet: `web/pnpm-lock.yaml` entsteht, keine Zeile mit `peer` in der Ausgabe. Bei einer Peer-Warnung: Stopp, Paket und Wortlaut in ADR 0001 zu Verträglichkeitsfrage 5 eintragen und vorlegen; keine Version eigenmächtig ändern.
- [ ] **3. Fehlschlagender Komponententest.** `web/vite.config.ts`, `web/tsconfig.json` (ohne `strict`) und `web/src/test/setup.ts` nach der Tabelle, dann `web/src/App.test.tsx`:

```tsx
import { render, screen } from '@testing-library/react';
import { expect, test } from 'vitest';
import { App } from './App';

test('App rendert genau eine main-Landmarke mit ihren Kindern', () => {
  render(
    <App>
      <span data-testid="child" />
    </App>,
  );
  expect(screen.getAllByRole('main')).toHaveLength(1);
  expect(screen.getByRole('main')).toContainElement(screen.getByTestId('child'));
});
```

- [ ] **4. Test ausführen.** `pnpm --dir web exec vitest run src/App.test.tsx`. Erwartet rot: `Failed to resolve import "./App"`.
- [ ] **5. Kleinste Umsetzung.** `web/src/App.tsx` nach „Liefert".
- [ ] **6. Test ausführen.** Derselbe Befehl, grün (1 Test).
- [ ] **7. Commit.** `git add web/package.json web/pnpm-lock.yaml web/.nvmrc web/.gitignore web/vite.config.ts web/tsconfig.json web/src/test/setup.ts web/src/App.tsx web/src/App.test.tsx` und `git commit -m "build(web): lege Gerüst mit Vite, Vitest und App-Rahmen an"`.
- [ ] **8. Fehlschlagende Tests für Lint und Strenge.** `web/src/lintConfig.test.ts` (Umgebung `node`) prüft mit `new ESLint().lintText(code, { filePath })` die gemeldeten `ruleId`:

| Test | Code | Datei | Erwartung |
|---|---|---|---|
| `ungenutzte Variable ist ein Fehler` | `const unused = 1;\nexport {};\n` | `src/probe.ts` | enthält `@typescript-eslint/no-unused-vars` |
| `Hook in einer Bedingung ist ein Fehler` | Komponente `Probe(p: { on: boolean })` mit `if (p.on) { useState(0); }` | `src/Probe.tsx` | enthält `react-hooks/rules-of-hooks` |
| `sauberer Code hat keine Meldung` | `export const one = 1;\n` | `src/clean.ts` | `[]` |

  `web/src/tsconfigStrict.test.ts`:

```ts
import { expect, test } from 'vitest';

test('strictNullChecks ist aktiv', () => {
  // @ts-expect-error null ist kein number
  const n: number = null;
  expect(n).toBeNull();
});
```

- [ ] **9. Tests ausführen.** `pnpm --dir web exec vitest run src/lintConfig.test.ts` und `pnpm --dir web run lint` sind rot, weil ESLint keine `eslint.config.js` findet. `pnpm --dir web run typecheck` ist dagegen schon ohne `"strict"` grün, weil TypeScript 6.0.3 ohne Einstellung strikt prüft (`getStrictOptionValue`: `compilerOptions.strict !== false`; Commit `4cdf5e5`; Fremdprüfung Welle 1, Kleinfrage 3). Die frühere Annahme dieses Schritts war falsch. `tsconfigStrict.test.ts` ist damit ein Prüftest, erwartet grün. Gegenprobe mit Rücknahme: `"strict": false` in `web/tsconfig.json` setzen; dann ist `typecheck` rot mit `TS2578 Unused '@ts-expect-error' directive` in `tsconfigStrict.test.ts`. Danach die Gegenprobe zurücknehmen. `"strict": true` kommt in Schritt 10 trotzdem ausdrücklich dazu.
- [ ] **10. Kleinste Umsetzung.** `web/eslint.config.js`, `web/.prettierrc.json`, `web/.prettierignore` nach der Tabelle; `"strict": true` in `web/tsconfig.json`; `web/index.html` und `web/src/main.tsx` (`createRoot(document.getElementById('root')!).render(<StrictMode><App /></StrictMode>)`).
- [ ] **11. Tests ausführen.** `pnpm --dir web exec vitest run src/lintConfig.test.ts src/tsconfigStrict.test.ts`, dann `pnpm --dir web run lint && pnpm --dir web run typecheck && pnpm --dir web run build`. Alles grün; `web/dist/index.html` existiert.
- [ ] **12. Commit.** `git add web/eslint.config.js web/.prettierrc.json web/.prettierignore web/tsconfig.json web/index.html web/src/main.tsx web/src/lintConfig.test.ts web/src/tsconfigStrict.test.ts` und `git commit -m "build(web): richte ESLint, Prettier und strikte Typprüfung ein"`.
- [ ] **13. Peer-Prüfung mit Gegenprobe (Verträglichkeitsfrage 5; Gegenprobe zur Abweichung TypeScript).** `web/scripts/check-peers.sh`. Vertrag: `sh scripts/check-peers.sh [verzeichnis]` (Standard `.`) führt dort `pnpm install --frozen-lockfile` aus, schreibt die Ausgabe nach `<verzeichnis>/node_modules/.peers.log` und endet mit 1, wenn sie `peer` enthält (Großschreibung egal) oder die Installation scheitert. Danach ruft das Skript `pnpm peers check` auf und endet mit 1, wenn dieser Befehl scheitert, sonst mit 0. Grund: pnpm 12.26.0 löst bei `--frozen-lockfile` nicht neu auf und meldet unerfüllte Peers dabei nicht (Befund in Commit `ad3e5d0`; die Gegenprobe mit TypeScript 7.0.2 schlug erst über `pnpm peers check` fehl, Commit `f4320bd`). Ob die Suche nach `peer` in der Ausgabe bleibt (Gefahr von Fehlalarmen), ist Kleinfrage 2 der Fremdprüfung Welle 1 und eine Entscheidung des Auftraggebers. In `package.json`: `"peers": "sh scripts/check-peers.sh"`; `ci` beginnt neu mit `pnpm run peers && `. Gegenprobe zuerst: `T=$(mktemp -d) && cp web/package.json "$T/" && sed -i 's/"typescript": "6.0.3"/"typescript": "7.0.2"/' "$T/package.json" && (cd "$T" && pnpm install --lockfile-only); sh web/scripts/check-peers.sh "$T"; echo $?`. Erwartet `1` und im Protokoll eine Peer-Meldung von `typescript-eslint` zu `typescript`. Danach `rm -rf "$T"`. Dann `pnpm --dir web run peers`, erwartet 0.
- [ ] **14. Commit.** `git add web/scripts/check-peers.sh web/package.json` und `git commit -m "build(web): prüfe Peer-Abhängigkeiten im ci-Skript"`.
- [ ] **15. Fehlschlagender Ende-zu-Ende-Test.** `web/e2e/smoke.spec.ts`:

```ts
import { expect, test } from '@playwright/test';

test('Seite lädt ohne Konsolenfehler und zeigt die main-Landmarke', async ({ page }) => {
  const problems: string[] = [];
  page.on('console', (m) => {
    if (m.type() === 'error' || m.type() === 'warning') problems.push(m.text());
  });
  page.on('pageerror', (e) => problems.push(String(e)));
  await page.goto('/');
  await expect(page.getByRole('main')).toHaveCount(1);
  await expect(page.locator('html')).toHaveAttribute('lang', 'de');
  expect(problems).toEqual([]);
});
```

- [ ] **16. Test ausführen (Testbox).** Vorlauf, dann `pnpm --dir web run e2e`. Erwartet rot: `Project(s) "chromium" not found`.
- [ ] **17. Kleinste Umsetzung.** `web/playwright.config.ts` nach der Tabelle.
- [ ] **18. Test ausführen (Testbox).** Vorlauf, dann `pnpm --dir web run ci`. Erwartet grün: Peer-Prüfung, Lint, Typprüfung, 5 Vitest-Tests, Build, 1 Playwright-Test.
- [ ] **19. Commit.** `git add web/playwright.config.ts web/e2e/smoke.spec.ts` und `git commit -m "test(web): füge Playwright-Rauchtest und vollständiges ci-Skript hinzu"`.
- [ ] **20. Beleg in ADR 0001 und Commit.** In `docs/adr/0001-versionskombination.md` unter „Belege" eine Zeile mit Datum und Commit: `pnpm install --frozen-lockfile` ohne Peer-Meldung, `pnpm run ci` grün auf testbox; Gegenprobe mit der neuesten TypeScript-Version endet mit der Peer-Meldung von `typescript-eslint`. Fehlt das ADR noch (Aufgabe 3 offen), steht die Zeile in der Commit-Nachricht, und Aufgabe 3 übernimmt sie. `git add docs/adr/0001-versionskombination.md docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "docs(adr): belege TypeScript mit den Web-Paketen"`.

---

### Aufgabe 33: Übersetzungsgerüst mit i18next, Katalog Deutsch und Fehler bei fehlendem Schlüssel (S0-3)

**Dateien:**

- Anlegen: `web/src/i18n/index.ts`, `web/src/i18n/i18next.d.ts`, `web/src/locales/de/common.json`, `web/src/locales/de/gantt.json`, `web/src/test/renderWithI18n.tsx`
- Ändern: `web/src/App.tsx`, `web/src/main.tsx`, `web/src/App.test.tsx`, `web/e2e/smoke.spec.ts`
- Test: `web/src/i18n/i18n.test.ts`, `web/src/i18n/catalog.test.ts`

**Schnittstellen:**

- Verbraucht: `App` und Testaufbau aus Aufgabe 32; `i18next` und `react-i18next`.
- Liefert:
  - `web/src/i18n/index.ts`: `initI18n` (Signatur im Kopf, Abschnitt „Übersetzung") und `export const NAMESPACES = ['common', 'gantt'] as const`. Jeder Aufruf erzeugt eine eigene Instanz (`createInstance()`), keine globale.
  - Fehlender Schlüssel: `t()` wirft `Error` mit `missing translation key: <namensraum>:<schlüssel>`. Nur bei `import.meta.env.PROD` schreibt es sie mit `console.error` und liefert den Schlüssel. Erwartetes Mittel: `saveMissing: true` mit `missingKeyHandler`, sonst `parseMissingKeyHandler`.
  - Einstellungen: `lng: locale`, `fallbackLng: false`, `ns: NAMESPACES`, `defaultNS: 'common'`, Kataloge statisch importiert als `resources`, `interpolation.escapeValue: false`, `returnNull: false`.
  - `web/src/i18n/i18next.d.ts`: erweitert `CustomTypeOptions` um `defaultNS: 'common'` und `resources: { common: typeof common; gantt: typeof gantt }`.
  - `web/src/test/renderWithI18n.tsx`: `export async function renderWithI18n(ui: React.ReactElement): Promise<RenderResult>`; ruft `initI18n('de')` und rendert `ui` im `I18nextProvider`.
  - Katalog: `common.json` = `{ "app": { "title": "ProTrack" } }`, `gantt.json` = `{ "chart": { "label": "Projektplan" } }`.
  - `App` zeigt `<h1>{t('common:app.title')}</h1>` vor den Kindern. `main.tsx` wartet auf `initI18n('de')`, setzt `document.title = i18n.t('common:app.title')` und rendert `App` im `I18nextProvider`.

Schritte:

- [ ] **1. Fehlschlagende Tests.** `web/src/i18n/i18n.test.ts`:

```ts
import { expect, test } from 'vitest';
import { initI18n, NAMESPACES } from './index';

test('initI18n liefert eine deutsche Instanz mit beiden Namensräumen', async () => {
  const i18n = await initI18n('de');
  expect(i18n.language).toBe('de');
  expect(NAMESPACES).toEqual(['common', 'gantt']);
  expect(i18n.t('common:app.title')).toBe('ProTrack');
  expect(i18n.t('gantt:chart.label')).toBe('Projektplan');
});

test('jeder Aufruf liefert eine eigene Instanz', async () => {
  expect(await initI18n('de')).not.toBe(await initI18n('de'));
});

test('ein fehlender Schlüssel wirft und fällt nicht still auf den Schlüsseltext zurück', async () => {
  const i18n = await initI18n('de');
  expect(() => i18n.t('common:app.doesNotExist' as never)).toThrow('missing translation key: common:app.doesNotExist');
  expect(() => i18n.t('gantt:app.title' as never)).toThrow('missing translation key: gantt:app.title');
});

test('unbekannter Schlüssel ist ein Typfehler', async () => {
  const i18n = await initI18n('de');
  // @ts-expect-error Schlüssel steht nicht im Katalog
  expect(() => i18n.t('common:app.titel')).toThrow();
});
```

  `web/src/i18n/catalog.test.ts`, ohne Import von `./index`, damit der Fehlschlag die fehlenden Kataloge nennt:

```ts
import { expect, test } from 'vitest';

const EXPECTED = ['../locales/de/common.json', '../locales/de/gantt.json'];
const files = import.meta.glob('../locales/de/*.json', { eager: true, import: 'default' }) as Record<
  string,
  Record<string, Record<string, unknown>>
>;

test('je Namensraum genau eine Katalogdatei, keine weitere', () => {
  expect(Object.keys(files)).toEqual(expect.arrayContaining(EXPECTED));
  expect(Object.keys(files)).toHaveLength(EXPECTED.length);
});

test('Schlüssel haben die Form bereich.name in camelCase, Werte sind nichtleere Texte', () => {
  const segment = /^[a-z][a-zA-Z0-9]*$/;
  for (const [file, catalog] of Object.entries(files)) {
    expect(Object.keys(catalog).length, file).toBeGreaterThan(0);
    for (const [area, entries] of Object.entries(catalog)) {
      expect(area, file).toMatch(segment);
      for (const [name, value] of Object.entries(entries)) {
        expect(name, `${file}:${area}`).toMatch(segment);
        expect(typeof value, `${file}:${area}.${name}`).toBe('string');
        expect((value as string).trim(), `${file}:${area}.${name}`).not.toBe('');
      }
    }
  }
});
```

- [ ] **2. Tests ausführen.** `pnpm --dir web exec vitest run src/i18n`. Erwartet rot: `i18n.test.ts` mit `Failed to resolve import "./index"`, `catalog.test.ts` im ersten Test, weil keine Katalogdatei gefunden wird (`expected [] to deeply equal ArrayContaining […]`).
- [ ] **3. Kleinste Umsetzung.** Beide Kataloge und `web/src/i18n/index.ts` nach „Liefert". Noch ohne `i18next.d.ts`.
- [ ] **4. Tests ausführen.** Derselbe Befehl grün (6 Tests). Einmalige Probe: in `gantt.json` vorübergehend `"chart": { "Label": "" }`, rot mit `expected 'Label' to match /^[a-z][a-zA-Z0-9]*$/`; zurücknehmen. `pnpm --dir web run typecheck` ist rot: `Unused '@ts-expect-error' directive` in `i18n.test.ts`.
- [ ] **5. Kleinste Umsetzung.** `web/src/i18n/i18next.d.ts` nach „Liefert".
- [ ] **6. Tests ausführen.** `pnpm --dir web run typecheck` grün.
- [ ] **7. Commit.** `git add web/src/i18n/index.ts web/src/i18n/i18next.d.ts web/src/i18n/i18n.test.ts web/src/i18n/catalog.test.ts web/src/locales/de/common.json web/src/locales/de/gantt.json` und `git commit -m "feat(web): führe Übersetzungsgerüst mit Katalog Deutsch ein"`.
- [ ] **8. Fehlschlagender Test für die Oberfläche.** In `web/src/App.test.tsx` heißt der Test neu `App zeigt den Titel aus dem Katalog und ihre Kinder in der main-Landmarke`. Er rendert mit `await renderWithI18n(…)` aus `./test/renderWithI18n` statt mit `render` und erhält die Zusicherung:

```tsx
  expect(screen.getByRole('heading', { level: 1, name: 'ProTrack' })).toBeInTheDocument();
```

  In `web/e2e/smoke.spec.ts` vor `expect(problems)` ergänzen:

```ts
  await expect(page.getByRole('heading', { level: 1, name: 'ProTrack' })).toBeVisible();
  await expect(page).toHaveTitle('ProTrack');
```

- [ ] **9. Test ausführen.** `pnpm --dir web exec vitest run src/App.test.tsx`. Erwartet rot: `Failed to resolve import "./test/renderWithI18n"`.
- [ ] **10. Kleinste Umsetzung.** `web/src/test/renderWithI18n.tsx`; `App.tsx` und `main.tsx` nach „Liefert".
- [ ] **11. Tests ausführen.** `pnpm --dir web exec vitest run` grün (11 Tests). Auf der Testbox: Vorlauf, dann `pnpm --dir web run ci`, grün.
- [ ] **12. Commit.** `git add web/src/App.tsx web/src/main.tsx web/src/App.test.tsx web/src/test/renderWithI18n.tsx web/e2e/smoke.spec.ts docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "feat(web): zeige Titel aus dem Katalog"`.

---

### Aufgabe 34: Prüfung „kein fester Text im Code" für `web/src` (S0-3)

**Dateien:**

- Anlegen: `web/src/i18n/check/hardcodedText.ts`
- Test: `web/src/i18n/check/hardcodedText.test.ts`, `web/src/i18n/check/noHardcodedText.test.ts`

**Schnittstellen:**

- Verbraucht: `typescript` (Compiler-API, nur im Test geladen), `jsdom`, Kataloge aus Aufgabe 33.
- Liefert:

```ts
export type HardcodedTextRule = 'jsx-text' | 'jsx-expression' | 'jsx-attribute';

export interface HardcodedTextFinding {
  file: string;
  line: number; // 1-basiert
  rule: HardcodedTextRule;
  text: string;
}

export const TEXT_ATTRIBUTES: readonly string[]; // 'alt', 'title', 'placeholder', 'label', 'aria-label', 'aria-description', 'aria-placeholder', 'aria-roledescription', 'aria-valuetext'
export const ALLOWED_FILES: readonly string[]; // genau ['/src/gantt/sampleData.ts']

export function findHardcodedText(file: string, source: string): HardcodedTextFinding[];
export function findHardcodedTextInHtml(file: string, html: string): HardcodedTextFinding[];
```

Regeln. „Text" ist jede Zeichenfolge mit mindestens einem Buchstaben (`/\p{L}/u`).

| Regel | Befund, wenn |
|---|---|
| `jsx-text` | ein JSX-Textknoten Text enthält |
| `jsx-expression` | in einem JSX-Ausdruck, der Kind eines Elements ist, ein Zeichenketten- oder Template-Literal mit Text steht. Durchsucht werden auch die Zweige von `?:`, `&&`, `\|\|`, `??`, nicht aber Argumente eines Funktionsaufrufs (`t('common:app.title')` ist erlaubt). |
| `jsx-attribute` | ein Attribut aus `TEXT_ATTRIBUTES` ein Literal mit Text trägt, direkt oder in `{…}` |

`findHardcodedTextInHtml` meldet `jsx-text` für Text in `<title>` und `<body>` und `jsx-attribute` für `TEXT_ATTRIBUTES`. Nicht geprüft werden Testdateien, `/src/test/`, `/src/locales/` und `ALLOWED_FILES` (erzeugte Testdaten).

Schritte:

- [ ] **1. Fehlschlagender Test mit absichtlichen Verletzungen.** `web/src/i18n/check/hardcodedText.test.ts`. Erster Test wörtlich:

```ts
test('Text als JSX-Kind wird gemeldet, mit Zeile und Wortlaut', () => {
  const findings = findHardcodedText('/src/Probe.tsx', 'export const P = () => (\n  <p>Speichern</p>\n);\n');
  expect(findings).toEqual([{ file: '/src/Probe.tsx', line: 2, rule: 'jsx-text', text: 'Speichern' }]);
});
```

  Weitere Tests. Jede Quelle ist die Rückgabe einer Komponente `P`; erwartet ist die Liste der Regeln der Befunde:

| Test | Quelle → Regeln |
|---|---|
| `Literal als JSX-Ausdruck wird gemeldet, auch in Zweigen` | `<p>{'Speichern'}</p>`, ``<p>{`Speichern`}</p>`` und `<p>{p.ok && 'Fertig'}</p>` → je `['jsx-expression']`; `<p>{p.ok ? 'Ja' : 'Nein'}</p>` → zweimal `jsx-expression` |
| `Textattribute werden gemeldet` | `<img alt="Logo" />`, `<button aria-label={'Schließen'} />`, `<input placeholder="Suche" />` → je `['jsx-attribute']` |
| `erlaubte Formen ergeben keinen Befund` | `<p>{p.t('common:app.title')}</p>`, `<p>{p.n} / 100 %</p>`, `<div className="row" data-testid="row" id="a" />` → je `[]` |
| `HTML: Text in title und body wird gemeldet, leeres Gerüst nicht` | `<title>ProTrack</title>` → `['jsx-text']`; `<noscript>Bitte JavaScript</noscript>` im `<body>` → 1 Befund; Gerüst aus Aufgabe 32 → `[]` |
| `die Ausnahmeliste enthält genau die erzeugten Testdaten` | `ALLOWED_FILES` gleich `['/src/gantt/sampleData.ts']` |

- [ ] **2. Test ausführen.** `pnpm --dir web exec vitest run src/i18n/check/hardcodedText.test.ts`. Erwartet rot: `Failed to resolve import "./hardcodedText"`.
- [ ] **3. Kleinste Umsetzung.** `web/src/i18n/check/hardcodedText.ts` mit `ts.createSourceFile(file, source, ts.ScriptTarget.Latest, true, ts.ScriptKind.TSX)` und `new JSDOM(html)`.
- [ ] **4. Test ausführen.** Derselbe Befehl, grün (6 Tests).
- [ ] **5. Commit.** `git add web/src/i18n/check/hardcodedText.ts web/src/i18n/check/hardcodedText.test.ts` und `git commit -m "test(web): erkenne feste Texte in JSX und Attributen"`.
- [ ] **6. Prüfung über den ganzen Quellbaum, zuerst mit Verletzung.** `web/src/i18n/check/noHardcodedText.test.ts`:

```ts
import indexHtml from '../../../index.html?raw';
const sources = import.meta.glob('/src/**/*.{ts,tsx}', { eager: true, query: '?raw', import: 'default' }) as Record<string, string>;
const checked = Object.entries(sources).filter(
  ([file]) => !/\.test\.tsx?$/.test(file) && !file.startsWith('/src/test/') && !file.startsWith('/src/locales/') && !ALLOWED_FILES.includes(file),
);

test('die Prüfung sieht die Quelldateien der Anwendung', () => {
  expect(checked.map(([file]) => file)).toEqual(expect.arrayContaining(['/src/App.tsx', '/src/main.tsx']));
});
test('web/src enthält keinen festen Text', () => {
  expect(checked.flatMap(([file, source]) => findHardcodedText(file, source))).toEqual([]);
});
test('index.html enthält keinen festen Text', () => {
  expect(findHardcodedTextInHtml('/index.html', indexHtml)).toEqual([]);
});
```

  Vor dem ersten Lauf in `web/src/App.tsx` die Überschrift vorübergehend auf `<h1>ProTrack</h1>` ändern.
- [ ] **7. Test ausführen.** `pnpm --dir web exec vitest run src/i18n/check/noHardcodedText.test.ts`. Erwartet rot: Befund `{ file: '/src/App.tsx', rule: 'jsx-text', text: 'ProTrack' }`.
- [ ] **8. Verletzung zurücknehmen und Tests ausführen.** `git checkout web/src/App.tsx`. Derselbe Befehl grün (3 Tests), dann `pnpm --dir web run lint && pnpm --dir web run typecheck && pnpm --dir web run test` grün; die Prüfung läuft damit in `./ci.sh`.
- [ ] **9. Commit.** `git add web/src/i18n/check/noHardcodedText.test.ts docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "test(web): brich den Build bei festem Text in web/src"`.

Nicht in Stufe 0: Prüfung von Objektliteralen (Spaltenköpfe) (Stufe 1, S1-6a).

---

### Aufgabe 35: ADR 0005 – Schwelle für „bedienbar" mit Zahlen je `gantt.*`-Operation, datiert vor dem Spike; Wächtertest `thresholdsFrozen.test.ts` zuerst (S0-9)

Vorbedingung: Aufgabe 32. Die Annahme des ADR ist die Entscheidung E5 des Auftraggebers.

**Dateien:**

- Anlegen: `docs/adr/0005-gantt-schwelle-bedienbar.md`, `web/perf/gantt-thresholds.json`
- Test: `web/perf/node/thresholdsFrozen.test.ts`, `web/perf/node/thresholdsSampling.test.ts` (Nachtrag 2026-12-07)

**Schnittstellen:**

- Verbraucht: ADR-Vorlage (Kopf, „ADR"); Operationsnamen `gantt.*` und Hash-Schlüssel `thresholdsSha256` (Kopf, „Messdateien"); Vitest aus Aufgabe 32.
- Liefert: den Wächtertest, den die Aufgaben 37 und 38 ausführen, und `web/perf/gantt-thresholds.json`, die einzige maschinenlesbare Quelle der Schwelle. `perf/budgets.json` enthält die `gantt.*`-Operationen nicht.

```json
{
  "schemaVersion": 1,
  "adr": "0005",
  "decidedAt": "2026-12-08",
  "dataset": { "name": "gantt-5000", "tasks": 5000, "links": 7500, "seed": 1 },
  "runs": { "cold": 3, "warm": 3 },
  "maxInvalidSeries": 2,
  "idleFrameMs": { "min": 16.0, "max": 17.5 },
  "operations": {
    "gantt.initial_render": { "minSamples": 20, "p95Ms": 2000, "maxMs": 3000 },
    "gantt.scroll_frame": {
      "minSamples": 1800,
      "p50Ms": 18,
      "p95Ms": 34,
      "p99Ms": 51,
      "maxMs": 100
    },
    "gantt.drag_frame": { "minSamples": 1000, "p50Ms": 18, "p95Ms": 34, "p99Ms": 51, "maxMs": 100 },
    "gantt.drag_drop": { "minSamples": 20, "p95Ms": 200, "maxMs": 500 }
  }
}
```

`maxInvalidSeries` begrenzt, wie oft je Bibliothek eine Messreihe wegen ungültigen Messaufbaus (Leerlauf außerhalb `idleFrameMs`) wiederholt werden darf; eine Messreihe mit gültigem Aufbau wird nie wiederholt. `decidedAt` ist das Datum der Annahme. Die Zahlen sind ein Vorschlag nach Messregel 4; der Auftraggeber darf sie vor der Annahme ändern, danach niemand mehr. Bestätigter Fehler aus der Fremdprüfung Welle 1: Bei `minSamples` 10 je Lauf ist das 95. Perzentil nach Nearest Rank der 10. von 10 Werten (`ceil(0,95 · 10) = 10`, `percentile` in Aufgabe 38), also das Maximum. `p95Ms` 2000 begrenzt dann schon das Maximum, und `maxMs` 3000 greift nie. **Vorschlag, Entscheidung des Auftraggebers vor der Annahme:** `minSamples` für `gantt.initial_render` auf mindestens 20 anheben oder dort das 90. Perzentil verwenden. **Nachtrag 2026-12-07 (Spur e5):** Der Vorschlag 20 ist eingearbeitet, in der Schwellendatei, im ADR (auch „Je Lauf 20 Ladevorgänge"), in Aufgabe 38 (Ablauf Punkt 4, `evaluate.test.ts`) und im Block oben; 20 ist die kleinste Zahl, bei der Rang `ceil(0,95 · n)` kleiner als n ist. Der Auftraggeber bestätigt das mit der Annahme (E5) oder wählt stattdessen das 90. Perzentil. Neuer Prüftest `web/perf/node/thresholdsSampling.test.ts` (grün unabhängig von der Annahme): (1) für jede Operation der Schwellendatei liegt der Nearest-Rank-Rang von `p95Ms` und, wo vorhanden, `p99Ms` bei `minSamples` unter `minSamples`; (2) der Satz „Je Lauf <n> Ladevorgänge" im ADR nennt `minSamples` von `gantt.initial_render`. Die übrigen Befunde der Fremdprüfung stehen im ADR unter „Offene Punkte zur Annahme", je mit Empfehlung; dort steht auch, was nach der Annahme zu tun ist.

**Nachtrag 2026-12-08 (Spur e5, Annahme E5):** Der Auftraggeber hat ADR 0005 im Chat „mit allen Empfehlungen" angenommen (eingetragen durch Claude). Der Block oben ist die eingefrorene Schwellendatei (SHA-256 `5d3e6c5dae70f86b938996dcfcfe12f4dcc81a91940a18ce0869a9536fd9cd38`, auch im ADR unter „Belege"). Übernommen: `maxMs` 100 bei `gantt.scroll_frame` und `gantt.drag_frame`; neues Feld `p50Ms` 18 nur bei diesen beiden (wie `p99Ms` fehlt es bei den anderen Operationen); neue Operation `gantt.drag_drop` mit `minSamples` 20, `p95Ms` 200, `maxMs` 500 (Messung in Aufgabe 38, Ablauf Punkt 6); keine Schwellen für Auf- und Zuklappen und Zoom (Prüfpunkt Stufe 2); Endpunkt von `gantt.initial_render` unverändert, Beschreibung im Kopf („Messdateien") angeglichen; unter „Folgen" die Regel nach `maxInvalidSeries` („Stopp und Vorlage; die Abbruchregel greift nicht"); „kalt" gilt nur für die erste Darstellung; eine Schwelle für kalt und warm; `idleFrameMs` bis 17.5; keine Änderung zur Zahl der Abhängigkeiten; `minSamples` 20 statt 90. Perzentil. Der Abschnitt „Offene Punkte zur Annahme" ist gestrichen. Die ADR-Tabelle hat die neue Spalte `p50Ms`: `| <operation> | <minSamples> | <p50Ms oder -> | <p95Ms> | <p99Ms oder -> | <maxMs> |` (gilt statt der Zeilenform in Schritt 3). `thresholdsSampling.test.ts` prüft jetzt auch den Rang von `p50Ms` und, als dritter Test, dass die Tabelle im ADR genau die Zeilen aus der Schwellendatei enthält. `thresholdsFrozen.test.ts` hat einen fünften Test `die Schwellendatei hat den bei der Annahme in ADR 0005 festgehaltenen Hash`: Das ADR trifft `/^- SHA-256 der Schwellendatei: ([0-9a-f]{64})$/m`, und der SHA-256 der Bytes der Schwellendatei gleicht diesem Wert. Damit ist die Datei schon vor der ersten Messdatei eingefroren (der vierte Test greift erst mit Messdateien). Beide neuen Prüfungen sind vor der Änderung von ADR und Schwellendatei rot gesehen worden.

Schritte:

- [ ] **1. Fehlschlagender Wächtertest.** `web/perf/node/thresholdsFrozen.test.ts` (Umgebung `node`). Er liest mit `readFileSync` relativ zum Elternverzeichnis von `web/` und ruft kein `git` auf. Vier Tests in dieser Folge:

| Test | Zusicherung |
|---|---|
| `ADR 0005 ist angenommen` | ADR trifft `/^- Status: angenommen$/m` |
| `Geprüft von ist gefüllt` | ADR trifft `/^- Geprüft von: \S.+$/m` und nicht `/Geprüft von: \(Name/` |
| `das Datum des ADR ist decidedAt` | `decidedAt` der Schwellendatei gleicht dem Datum aus `/^- Datum: (\d{4}-\d{2}-\d{2})$/m` |
| `keine GANTT-Messdatei ist älter als decidedAt, jede trägt den Hash der heutigen Schwelle` | je Datei `perf/results/*/gantt-*.json`: `new Date(startedAt).toISOString().slice(0, 10) >= decidedAt`, und `environment.thresholdsSha256` gleicht `createHash('sha256').update(<Bytes der Schwellendatei>).digest('hex')` |

- [ ] **2. Test ausführen.** `pnpm --dir web exec vitest run perf/node/thresholdsFrozen.test.ts`. Erwartet rot: `ENOENT … 0005-gantt-schwelle-bedienbar.md`.
- [ ] **3. ADR und Schwellendatei schreiben.** `web/perf/gantt-thresholds.json` nach „Liefert" mit `"decidedAt": "JJJJ-MM-TT"`. `docs/adr/0005-gantt-schwelle-bedienbar.md` mit dem ADR-Kopf (`Aufgabe: S0-9`, `Status: vorgeschlagen`) und diesem Inhalt:
  - **Kontext:** Die Roadmap verlangt, dass die GANTT-Darstellung 5 000 Arbeitspakete anzeigt und eine vorab festgelegte Schwelle für Scrollen und Ziehen hält. Die Schwelle steht fest, bevor `web/src/gantt/GanttChart.tsx` entsteht.
  - **Entscheidung, Begriffe:** „Bedienbar" heißt: Alle folgenden Bedingungen gelten in jedem der 6 Läufe (3 kalt, 3 warm), nicht im Mittel.
  - **Entscheidung, Zahlen:** die Werte der Schwellendatei in Worten. `gantt.initial_render` läuft von `performance.timeOrigin` bis zum zweiten Bild, nachdem der erste Balken und die erste Tabellenzeile im Dokument stehen. `gantt.scroll_frame` und `gantt.drag_frame` sind der Abstand zweier aufeinanderfolgender Bilder (`requestAnimationFrame`); 34 ms heißt höchstens ein ausgelassenes Bild bei 60 Hz.
  - **Entscheidung, Funktion:** Nach dem Scrollen an das Ende ist die Zeile des letzten Arbeitspakets (`AP 5000`) sichtbar. Ein Ziehen meldet genau ein `onTaskMove` für den gezogenen Balken. Kein Lauf hat `errors > 0`.
  - **Entscheidung, Messaufbau:** Rechner `testbox`, Chromium aus `@playwright/test`, ohne Kopf, Fenster 1920 × 1080, Skalierung 1, keine Drosselung, gebaute Anwendung über `vite preview`. Datensatz `makeSampleProject(5000, 1)` mit 7 500 Abhängigkeiten, alle Container aufgeklappt. Kalt: je Ladevorgang ein neuer Browser-Prozess mit leerem Cache. Warm: derselbe Browser-Prozess nach 120 Sekunden Vorlauf derselben Last. Je Lauf 20 Ladevorgänge und die Mindestzahl an Bildern aus `minSamples`. Ein Lauf ist ungültig, wenn der Bildabstand im Leerlauf (Median über 120 Bilder) außerhalb `idleFrameMs` liegt. Am Ende des Abschnitts stehen alle Zahlen als Tabelle mit genau diesen Zeilen, ohne Tausendertrennung und mit Punkt als Dezimalzeichen; `ganttAcceptance.test.ts` (Aufgabe 38) vergleicht sie mit der Schwellendatei: `| <operation> | <minSamples> | <p95Ms> | <p99Ms oder -> | <maxMs> |` je Operation, `| idleFrameMs | <min> | <max> |`, `| maxInvalidSeries | <zahl> |`.
  - **Belege:** leer bis Aufgabe 38; Verweis auf `web/perf/gantt-thresholds.json`.
  - **Folgen:** Hält SVAR React Gantt die Schwelle nicht, gilt die Abbruchregel der Roadmap: andere Bibliothek hinter demselben Adapter, Zeitbox eine Woche (5 Arbeitstage ab dem Tag des roten Abnahmetests). Die Schwelle wird dabei nicht geändert.
- [ ] **4. Test ausführen.** Derselbe Befehl. Erwartet rot: `expected … to match /^- Status: angenommen$/m`.
- [ ] **5. Annahme durch den Auftraggeber (E5).** Der Auftraggeber oder die in E1 benannte Person liest das ADR, ändert die Zahlen bei Bedarf in beiden Dateien gleich, trägt den Namen bei „Geprüft von" ein, setzt `Status: angenommen` und das Tagesdatum bei `Datum` und in `decidedAt`. Ein KI-Agent nimmt das ADR nicht an. Erledigt am 2026-12-08: Annahme durch den Auftraggeber im Chat („Annehmen mit allen Empfehlungen"); Claude hat die Entscheidung in seinem Auftrag eingetragen (`Geprüft von: MR (Auftraggeber) (Annahme im Chat, eingetragen durch Claude)`, `Datum` und `decidedAt` 2026-12-08, E5 in `docs/vorlagen/entscheidungen-vor-beginn.md`).
- [ ] **6. Test ausführen.** Derselbe Befehl, grün (5 Tests seit dem Nachtrag 2026-12-08, vorher 4), dazu `thresholdsSampling.test.ts` grün (3 Tests). Erledigt am 2026-12-08 auf `spur/e5`, über `testbox`: `pnpm lint`, `pnpm typecheck` und `pnpm test` vollständig grün. Stand nach Welle 1: ADR und Schwellendatei sind mit Commit `e5a6787` vor Schritt 5 eingecheckt, mit `Status: vorgeschlagen`, leerem „Geprüft von" und `decidedAt` `JJJJ-MM-TT`. Bis zur Annahme sind drei der vier Tests rot. Weil Vitest auch `perf/**/*.test.ts` sammelt (`web/vite.config.ts`), sind damit auch `pnpm --dir web run test`, `./ci.sh fast`, `./ci.sh` und `tb-ci` rot. Ein KI-Agent ändert dafür weder den Test noch das ADR. Welle 2 wertet nur diesen Fehlschlag als erwartet. `web/src/gantt/GanttChart.tsx` darf noch nicht existieren (`test ! -e web/src/gantt/GanttChart.tsx`); sonst Stopp und Meldung an den Auftraggeber.
- [ ] **7. Commit.** `git add docs/adr/0005-gantt-schwelle-bedienbar.md web/perf/gantt-thresholds.json web/perf/node/thresholdsFrozen.test.ts docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "docs(adr): lege Schwelle für bedienbares GANTT fest (ADR 0005)"`.

---

### Aufgabe 36: GANTT-Adapter – `types.ts`, `makeSampleProject`, Import-Sperre für die Bibliothek (S0-9)

**Dateien:**

- Anlegen: `web/src/gantt/types.ts` (Inhalt wörtlich aus dem Kopf, Abschnitt „GANTT-Adapter"), `web/src/gantt/sampleData.ts`
- Ändern: `web/eslint.config.js`
- Test: `web/src/gantt/sampleData.test.ts`, `web/src/gantt/importBoundary.test.ts`

**Schnittstellen:**

- Verbraucht: Gerüst aus Aufgabe 32.
- Liefert:
  - `web/src/gantt/types.ts` ohne `import`-Zeile und `makeSampleProject` (Signaturen im Kopf, Abschnitt „GANTT-Adapter").
  - ESLint: `no-restricted-imports` sperrt die Muster `@svar-ui/*` und `wx-react-gantt` in allen Dateien. Für `src/gantt/GanttChart.tsx` gilt nur die Sperre von `wx-react-gantt`.

Festlegungen für die Testdaten:

- Zufall nur aus einem eigenen Generator mit Startwert `seed` (mulberry32, in der Datei). Kein `Math.random`, kein `Date.now`.
- `tasks[i].id` ist `t<i+1>`, `tasks[i].title` ist `AP <i+1>`, `links[j].id` ist `l<j+1>`.
- Die Reihenfolge von `tasks` ist die Anzeigereihenfolge: Elternteil vor Kind, Gliederungsnummern aufsteigend, Tiefe höchstens 4.
- `kind` ist `container` genau dann, wenn die Aufgabe Kinder hat. Ein Container reicht vom frühesten Anfang bis zum spätesten Ende seiner Kinder.
- `milestone`: `durationMin` 0, `start` gleich `end`. `task`: `durationMin` von 60 bis 4 800, `end` gleich `start` plus `durationMin` Minuten. Ab 50 Aufgaben gibt es mindestens einen Meilenstein und ein Kind.
- Zeitstempel in UTC mit `Z`, alle `start` im Jahr 2027, frühester `2027-01-04T07:00:00Z`.
- Abhängigkeiten nur zwischen Aufgaben, die kein Container sind; der Vorgänger steht in `tasks` vor dem Nachfolger; je Paar höchstens eine; ab 50 Aufgaben kommen alle vier Arten vor. Anzahl `Math.floor(taskCount * 1.5)` für `taskCount` ab 20, sonst höchstens so viele.

Der Test prüft die vier Eigenschaften, an denen die Messung hängt. Die übrigen Festlegungen belegt `gantt.spec.ts` (Aufgabe 37) am Bild.

Schritte:

- [ ] **1. Fehlschlagender Test.** `web/src/gantt/sampleData.test.ts`:

```ts
import { expect, test } from 'vitest';
import { makeSampleProject } from './sampleData';

const big = makeSampleProject(5000, 1);
const index = new Map(big.tasks.map((t, i) => [t.id, i]));

test('Anzahl: 5 000 Arbeitspakete mit fortlaufenden Kennungen', () => {
  expect(big.tasks).toHaveLength(5000);
  expect(index.size).toBe(5000);
  expect(big.tasks[0]).toMatchObject({ id: 't1', title: 'AP 1', parentId: null });
  expect(big.tasks[4999]).toMatchObject({ id: 't5000', title: 'AP 5000' });
  expect(makeSampleProject(0, 1)).toEqual({ tasks: [], links: [] });
});

test('Determinismus: gleiche Argumente ergeben dieselben Daten, anderer Startwert andere', () => {
  expect(makeSampleProject(5000, 1)).toEqual(big);
  expect(makeSampleProject(5000, 2)).not.toEqual(big);
});

test('Elternteil steht vor dem Kind und ist ein Container', () => {
  expect(big.tasks.some((t) => t.parentId !== null)).toBe(true);
  for (const [i, t] of big.tasks.entries()) {
    if (t.parentId === null) continue;
    expect(index.get(t.parentId)!).toBeLessThan(i);
    expect(big.tasks[index.get(t.parentId)!].kind).toBe('container');
  }
});

test('Zahl der Abhängigkeiten: 1,5 je Arbeitspaket, je Paar eine, Vorgänger zuerst', () => {
  expect(big.links).toHaveLength(7500);
  expect(makeSampleProject(20, 1).links).toHaveLength(30);
  expect(new Set(big.links.map((l) => `${l.predecessorId}>${l.successorId}`)).size).toBe(7500);
  for (const l of big.links) expect(index.get(l.predecessorId)!).toBeLessThan(index.get(l.successorId)!);
});
```

- [ ] **2. Test ausführen.** `pnpm --dir web exec vitest run src/gantt/sampleData.test.ts`. Erwartet rot: `Failed to resolve import "./sampleData"`.
- [ ] **3. Kleinste Umsetzung.** `web/src/gantt/types.ts` wörtlich aus dem Kopf; `web/src/gantt/sampleData.ts` nach den Festlegungen.
- [ ] **4. Test ausführen.** Derselbe Befehl grün (4 Tests), dazu `pnpm --dir web exec vitest run src/i18n/check/noHardcodedText.test.ts` grün (`sampleData.ts` steht in `ALLOWED_FILES`) und `pnpm --dir web run typecheck` grün.
- [ ] **5. Commit.** `git add web/src/gantt/types.ts web/src/gantt/sampleData.ts web/src/gantt/sampleData.test.ts` und `git commit -m "feat(web): lege GANTT-Adaptertypen und deterministische Testdaten an"`.
- [ ] **6. Fehlschlagender Test für die Import-Sperre.** `web/src/gantt/importBoundary.test.ts` (Umgebung `node`). `restricted(code, filePath)` ist wahr, wenn `new ESLint().lintText` eine Meldung liefert, deren `ruleId` auf `no-restricted-imports` endet.

| Test | Import | Datei | `restricted` |
|---|---|---|---|
| `SVAR-Import ist außerhalb von GanttChart.tsx gesperrt` | `import { Gantt } from '@svar-ui/react-gantt'` | `src/App.tsx`, `src/gantt/sampleData.ts`, `src/gantt/types.ts` | `true` |
| | `import '@svar-ui/react-gantt/all.css'` | `src/main.tsx` | `true` |
| | `import { x } from '@svar-ui/gantt-store'` | `src/App.tsx` | `true` |
| `GanttChart.tsx darf SVAR importieren` | `import { Gantt } from '@svar-ui/react-gantt'` | `src/gantt/GanttChart.tsx` | `false` |
| `das abgekündigte GPL-Paket ist überall gesperrt` | `import { Gantt } from 'wx-react-gantt'` | `src/App.tsx`, `src/gantt/GanttChart.tsx` | `true` |

  Vierter Test, `types.ts importiert nichts, also auch keinen Typ der Bibliothek`: Die Quelle (`./types.ts?raw`) trifft weder `/^\s*import\s/m` noch `/svar|wx-/i`.
- [ ] **7. Test ausführen.** `pnpm --dir web exec vitest run src/gantt/importBoundary.test.ts`. Erwartet rot im ersten und dritten Test: `expected false to be true`.
- [ ] **8. Kleinste Umsetzung.** `web/eslint.config.js` um die Regel nach „Liefert" ergänzen.
- [ ] **9. Test ausführen.** Derselbe Befehl grün (4 Tests), dann `pnpm --dir web run lint` grün.
- [ ] **10. Commit.** `git add web/eslint.config.js web/src/gantt/importBoundary.test.ts docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "build(web): sperre Importe der GANTT-Bibliothek außerhalb des Adapters"`.

---

### Aufgabe 37: `GanttChart` mit SVAR React Gantt hinter dem Adapter, Meldung von `onTaskMove` (S0-9)

**Dateien:**

- Anlegen: `web/src/gantt/GanttChart.tsx`, `web/src/gantt/GanttSpikePage.tsx`, `web/e2e/ganttSelectors.ts`
- Ändern: `web/src/main.tsx`, `web/src/locales/de/gantt.json`
- Test: `web/perf/node/svarLicense.test.ts`, `web/e2e/gantt.spec.ts`

**Schnittstellen:**

- Verbraucht: `GanttChartProps`, `GanttTaskMove`, `makeSampleProject` (Aufgabe 36); `initI18n`, Namensraum `gantt` (Aufgabe 33); ADR 0005, Schwellendatei und `thresholdsFrozen.test.ts` (Aufgabe 35); `@svar-ui/react-gantt`.
- Liefert:
  - `web/src/gantt/GanttChart.tsx`: `GanttChart` (Signatur im Kopf, Abschnitt „GANTT-Adapter"). Einzige Datei mit SVAR-Import (Komponente und Stylesheet). Wurzelelement `<div data-testid="gantt-chart" role="region" aria-label={t('gantt:chart.label')}>`.
  - Verhalten: Tabelle links mit den Spalten Nr., Titel, Anfang, Ende (Köpfe aus dem Katalog); Zeitachse rechts mit Balken, Meilensteinen, Containern und Abhängigkeitslinien; alle Container aufgeklappt. Datumswerte formatiert der Adapter mit `Intl.DateTimeFormat(props.locale, …)`: `dateStyle: 'medium'` in der Tabelle, `month: 'long', year: 'numeric'` in der Monatszeile der Zeitachse.
  - `onTaskMove`: Endet das Ziehen eines Balkens, ruft der Adapter `onTaskMove({ id, start, end })` genau einmal, mit ISO-8601-Zeitstempeln in UTC. `start` ist der neue Anfang aus der Bibliothek, `end` ist `start` plus `durationMin` der Aufgabe aus `props.tasks`; die Dauer hängt so nicht an der Rasterung der Bibliothek. Der Adapter rechnet nicht: kein Aufruf für andere Aufgaben, keine Verschiebung von Nachfolgern, keine Anpassung von Containern. Bei `readOnly` gibt es keinen Aufruf, und der Balken bleibt, wo er war.
  - `web/src/gantt/GanttSpikePage.tsx`: `export function GanttSpikePage(): JSX.Element`. Liest aus `window.location.search`: `tasks` (ganze Zahl 0 bis 20 000, Standard 50), `seed` (Standard 1), `readOnly` (`1` setzt `readOnly`). Zeigt `GanttChart` mit `makeSampleProject(tasks, seed)` und `locale="de"` sowie `<output data-testid="move-count">` (Zahl der Aufrufe) und `<output data-testid="last-move">` (letzter `GanttTaskMove` als JSON). `main.tsx` rendert `<App><GanttSpikePage /></App>`.
  - `web/e2e/ganttSelectors.ts`, einzige Stelle in Tests mit Klassennamen der Bibliothek:

```ts
export const GANTT_SELECTORS: { bar: string; taskBar: string; milestone: string; link: string; gridRow: string; scrollContainerY: string; scrollContainerX: string; scaleCell: string }
```

  `bar` trifft jeden Balken, `taskBar` nur Balken der Art `task`, `milestone` nur Meilensteine. Belegt am Stylesheet `dist/index.css` der festgelegten Version: `.wx-gantt` hat `overflow-y: auto`, `.wx-chart` hat `overflow-x: auto`. Erwartung deshalb `scrollContainerY: '.wx-gantt'`, `scrollContainerX: '.wx-chart'`; am DOM zu bestätigen. Alle anderen Werte werden am DOM abgelesen.
  - Katalog `gantt.json` nach dieser Aufgabe: `{ "chart": { "label": "Projektplan" }, "column": { "outlineNumber": "Nr.", "title": "Titel", "start": "Anfang", "end": "Ende" } }`.

Fragen des Spikes. Die Antworten stehen in ADR 0006 (Aufgabe 38):

| Nr. | Frage | Test |
|---|---|---|
| F1 | Läuft die Bibliothek mit React 19 ohne Fehler und Warnungen in der Konsole, auch im `StrictMode`? | `gantt.spec.ts`, Test 1 |
| F2 | Enthält der MIT-Kern Hierarchie, Meilensteine, Abhängigkeitslinien aller vier Arten und das Ziehen eines Balkens? | `gantt.spec.ts`, Tests 2 bis 4. Ob die vier Arten an den richtigen Balkenenden ansetzen, prüft der menschliche Prüfer am Bild und vermerkt es in ADR 0006. |
| F3 | Lassen sich alle sichtbaren Texte der Bibliothek durch Katalogtexte und `Intl` ersetzen? | `gantt.spec.ts`, Test 5 |
| F4 | Sind das Paket und alle `@svar-ui`-Abhängigkeiten MIT, und gelangt weder `wx-react-gantt` noch ein PRO-Paket in die Sperrdatei? | `svarLicense.test.ts` |
| F5 | Hält die Darstellung mit 5 000 Arbeitspaketen die Schwelle aus ADR 0005? | Aufgabe 38 |

Abbruchregel für F1 bis F4: Bleibt ein Test rot, weil die Funktion im MIT-Kern fehlt oder die Bibliothek mit React nicht läuft, endet die Aufgabe. Der Befund kommt mit Testname und Fehlermeldung in ADR 0006, `Status: vorgeschlagen`. Dann gilt: andere Bibliothek hinter demselben Adapter, Zeitbox 5 Arbeitstage ab dem Datum des Befunds. Die Ersatzbibliothek braucht vorher eine an der Registry belegte neueste Version, eine Lizenz aus MIT, Apache-2.0 oder BSD und die Zustimmung des Auftraggebers im ADR. `types.ts`, `sampleData.ts`, `gantt.spec.ts` und die Messung aus Aufgabe 38 bleiben unverändert; es ändern sich nur `GanttChart.tsx`, `ganttSelectors.ts`, `package.json` und die Muster der Import-Sperre.

Schritte:

- [ ] **1. Wächtertest aus Aufgabe 35 ausführen.** `pnpm --dir web exec vitest run perf/node/thresholdsFrozen.test.ts`. Erwartet grün (5 Tests). Rot = Stopp, zuerst Aufgabe 35.
- [ ] **2. Schnittstelle der Bibliothek an der festgelegten Version prüfen und eintragen.** Fundstelle: `web/node_modules/@svar-ui/react-gantt/types/index.d.ts` und `exports` in `package.json`. Belegt ist bisher nur: Die Eigenschaft der Bibliothek heißt `readonly` (klein); der Adapter bildet `props.readOnly` darauf ab. `peerDependencies` sind `react >=18`, `react-dom >=18`. Vor Schritt 8 stehen hier im Plan, mit Name und Signatur aus der Typdatei: (a) Komponente und Importpfad des Stylesheets; (b) Eigenschaften für Aufgaben, Abhängigkeiten, Spalten und Zeitskalen; (c) Ereignis oder Rückruf am Ende des Ziehens mit den Feldern für Kennung und neuen Anfang; (d) Kennzeichen für Meilenstein und Container im Aufgabenformat. Der Eintrag kommt in den Commit von Schritt 5.

  **Eintrag 2026-12-08 (Spur g7, `@svar-ui/react-gantt` 2.8.4).** Fundstellen: `types/index.d.ts` des Pakets; die Typen der Daten re-exportiert es aus `@svar-ui/gantt-store` 2.8.4 (`dist/index.d.mts`), die Spaltenform stammt aus `@svar-ui/grid-store` 2.7.7.
  - (a) Komponente `export declare const Gantt: ForwardRefExoticComponent<{ columns?: false | IColumnConfig[]; readonly?: boolean; … } & Omit<IConfig, 'columns'> & GanttActions<TMethodsConfig> & RefAttributes<IApi>>`. Thema: `Willow: FC<{ fonts?: boolean; children?: ReactNode }>`. `exports`: `"."`, `"./style.css"` (`dist/index.css`, nur die Gantt-eigenen Regeln) und `"./all.css"` (`dist-full/index.css`, mit Grid, Kern und Thema). Der Adapter importiert `@svar-ui/react-gantt/all.css`, wie die Anleitung des Pakets (`readme.md`).
  - (b) Aus `IConfig`: `tasks?: ITask[]`, `links?: any[]` (Form `ILink { id?: TID; type: TLinkType; source: TID; target: TID; lag?: number }`, `TLinkType = "s2s" | "s2e" | "e2s" | "e2e"`; FS = `e2s`, SS = `s2s`, FF = `e2e`, SF = `s2e`), `scales?: IScaleConfig[]` mit `IScaleConfig = { unit: TLengthUnit; step: number; format?: ((date: Date, next?: Date) => string) | string; css?: (date: Date) => string }`, `lengthUnit?: TLengthUnit`, `durationUnit?: "day" | "hour"`, `cellWidth?`, `cellHeight?`, `scaleHeight?`. Spalten über `columns?: false | IColumnConfig[]`, je Spalte unter anderem `id?: string`, `header?: string | …`, `width?`, `flexgrow?`, `align?`, `treetoggle?: boolean`, `template?: (value: any, row: IRow, col: IColumn) => string`.
  - (c) Ereignisse heißen `on` + Name der Aktion ohne Bindestrich (`GanttActions`). Während des Ziehens feuert `drag-task` (`{ id: TID; left?: number; width?: number; top?: number; inProgress?: boolean; segmentIndex?: number }`), am Ende genau ein `update-task` (`{ id: TID; task: Partial<ITask>; diff?: number; inProgress?: boolean; segmentIndex?: number; eventSource?: string; … }`), also Rückruf `onUpdateTask`. Kennung ist `id`, der neue Anfang `task.start` (`Date`), nachdem der Speicher die Verschiebung `diff` (in Einheiten von `lengthUnit`) angewandt hat (Quelltext `dist/index.mjs`, Handler `update-task`; `dist/index.es.js`, Ende des Ziehens). Bleibt die Verschiebung unter einer halben Zelle, feuert statt `update-task` nur `drag-task` mit `inProgress: false`. Ein Ziehen unter 20 Pixel beginnt nicht.
  - (d) `ITask { id?: TID; text?: string; start?: Date | null; end?: Date | null; duration?: number | null; progress?: number; type?: "task" | "summary" | "milestone" | string; parent?: TID; open?: boolean; … }`. Meilenstein ist `type: "milestone"`, Container ist `type: "summary"`; `open: true` klappt auf.

  **Eintrag 2026-12-08 (Abbruchregel nach ADR 0006, Spur g7, `dhtmlx-gantt` 10.1.1, MIT).** Fundstellen: `codebase/dhtmlxgantt.d.ts` und `codebase/dhtmlxgantt.es.js` des Pakets, `README.md` (Abschnitt „Community vs PRO"), `AGENTS.md`. Das Paket hat keine Laufzeitabhängigkeiten und kein Feld `exports`; `peerDependencies` gibt es nicht.
  - (a) Keine React-Komponente (`ReactGantt` ist PRO). Fabrik `Gantt.getGanttInstance(settings?: GanttInitializationConfig): GanttStatic`, je Instanz `init(container: string | HTMLElement)`, `parse(data)`, `destructor(): void`. Stylesheet `dhtmlx-gantt/codebase/dhtmlxgantt.css`. Dazu die Hilfe `escapeHTML(value: string): string`; Vorlagen (`templates.*`, Spalte `template`) liefern HTML, und die Vorgabe `task_text` gibt `task.text` ungeschützt zurück.
  - (b) `config.columns: GridColumn[]` (`name`, `label`, `width`, `tree`, `template: (task) => string`), `config.scales` mit `{ unit, step, format: (date: Date) => string }`, `config.smart_rendering` (Vorgabe `true`), `config.readonly`, `config.duration_unit`, `config.row_height`, `config.min_column_width`, `config.start_date`/`end_date`. Abhängigkeiten `{ id, source, target, type, lag }` mit `type` `"0"` FS, `"1"` SS, `"2"` FF, `"3"` SF.
  - (c) Ereignis `onAfterTaskDrag(id: string | number, mode: string, e: Event)`, über `attachEvent`; es feuert einmal am Ende eines Ziehens, nachdem `updateTask` gelaufen ist; `mode` ist `config.drag_mode.move` beim Verschieben. Der neue Anfang ist `getTask(id).start_date`. Ein Container (`type: "project"`) lässt sich mit `config.drag_project` `false` (Vorgabe) nicht ziehen.
  - (d) Aufgabe `{ id, text, start_date: Date, end_date: Date, progress: 0..1, type: "task" | "project" | "milestone", parent, open }`; Wurzel ist `parent` `0`.
- [ ] **3. Prüftest zur Lizenz (F4), erwartet grün; rot ist ein Befund.** `web/perf/node/svarLicense.test.ts` (Umgebung `node`). `REACT_LOCK_LINE` wird in diesem Schritt wörtlich aus `web/pnpm-lock.yaml` kopiert (die Zeile, mit der der Eintrag von `react` beginnt).

```ts
const GPL_PACKAGE = /wx-react-gantt/;
const PRO_PACKAGE = /@svar-ui\/[a-z-]*pro\b/i;
const FOREIGN_SCOPE = /@svar\/|@svar-pro\//;
const REACT_ENTRY = /^  react@\d[^:(]*/gm;
const FORBIDDEN = [GPL_PACKAGE, PRO_PACKAGE, FOREIGN_SCOPE];

test('die Verbotsmuster treffen feste Beispielzeilen und lassen das erlaubte Paket durch', () => {
  expect('wx-react-gantt@1.3.1').toMatch(GPL_PACKAGE);
  expect('@svar-ui/react-gantt-pro@2.8.4').toMatch(PRO_PACKAGE);
  expect('@svar/gantt@1.0.0').toMatch(FOREIGN_SCOPE);
  for (const pattern of FORBIDDEN) expect('@svar-ui/react-gantt@2.8.4').not.toMatch(pattern);
  expect(REACT_LOCK_LINE.match(REACT_ENTRY)).toHaveLength(1);
});

```

  Weitere Tests (`lock` ist der Text von `web/pnpm-lock.yaml`, `pkg` die `package.json` unter `node_modules/@svar-ui/react-gantt`):

| Test | Zusicherung |
|---|---|
| `@svar-ui/react-gantt ist in der festgelegten Version installiert und MIT` | `pkg.version` gleicht dem Eintrag in `dependencies` von `web/package.json`; `pkg.license` ist `'MIT'` |
| `alle @svar-ui-Pakete neben react-gantt sind MIT` | Im Verzeichnis `dirname(realpathSync(…/@svar-ui/react-gantt))` liegt mehr als ein Paket, und jedes hat `license` gleich `'MIT'` |
| `die Sperrdatei enthält weder das GPL-Paket noch ein PRO-Paket` | `lock` trifft kein Muster aus `FORBIDDEN` |
| `React ist genau einmal installiert` | `new Set(lock.match(REACT_ENTRY)).size` ist 1 |

- [ ] **4. Test ausführen, mit Gegenprobe.** `pnpm --dir web exec vitest run perf/node/svarLicense.test.ts`, erwartet grün (5 Tests). Rot ist ein Befund zu F4 (ein zweites React: zu F1) und löst die Abbruchregel aus. Trifft `REACT_ENTRY` die kopierte Zeile nicht, wird das Muster an das Format der Sperrdatei angepasst, nicht die Zusicherung. Gegenprobe mit Rücknahme: `toBe('MIT')` im zweiten Test vorübergehend auf `'Apache-2.0'` setzen, rot mit `expected 'MIT' to be 'Apache-2.0'`; zurücknehmen.
- [ ] **5. Commit.** `git add web/perf/node/svarLicense.test.ts` (dazu der Plan mit dem Eintrag aus Schritt 2) und `git commit -m "test(web): prüfe Lizenz und Herkunft der GANTT-Bibliothek"`.
- [ ] **6. Fehlschlagender Ende-zu-Ende-Test (F1 bis F3).** `web/e2e/ganttSelectors.ts` mit dem Platzhalter `'[data-todo]'` in jedem Feld, dann `web/e2e/gantt.spec.ts`:

```ts
import { expect, test, type Page } from '@playwright/test';
import { makeSampleProject } from '../src/gantt/sampleData';
import { GANTT_SELECTORS as S } from './ganttSelectors';

async function open(page: Page, query: string): Promise<string[]> {
  const problems: string[] = [];
  page.on('console', (m) => {
    if (m.type() === 'error' || m.type() === 'warning') problems.push(m.text());
  });
  page.on('pageerror', (e) => problems.push(String(e)));
  await page.goto(`/${query}`);
  await expect(page.getByTestId('gantt-chart').locator(S.bar).first()).toBeVisible();
  return problems;
}

async function dragFirstTaskBar(page: Page, dx: number): Promise<void> {
  const box = (await page.getByTestId('gantt-chart').locator(S.taskBar).first().boundingBox())!;
  await page.mouse.move(box.x + box.width / 2, box.y + box.height / 2);
  await page.mouse.down();
  await page.mouse.move(box.x + box.width / 2 + dx, box.y + box.height / 2, { steps: 12 });
  await page.mouse.up();
}

test('1 rendert ohne Fehler und Warnungen', async ({ page }) => {
  const problems = await open(page, '?tasks=50&seed=1');
  await expect(page.getByRole('region', { name: 'Projektplan' })).toBeVisible();
  expect(problems).toEqual([]);
});

test('2 zeigt Hierarchie, Meilensteine und Abhängigkeitslinien aller vier Arten', async ({ page }) => {
  const sample = makeSampleProject(50, 1);
  const milestones = sample.tasks.filter((t) => t.kind === 'milestone').length;
  const child = sample.tasks.find((t) => t.parentId !== null)!;
  expect(milestones).toBeGreaterThan(0);
  expect(new Set(sample.links.map((l) => l.type)).size).toBe(4);
  await open(page, '?tasks=50&seed=1');
  const chart = page.getByTestId('gantt-chart');
  await expect(chart.locator(S.gridRow).first()).toContainText('AP 1');
  await expect(chart.locator(S.gridRow).first()).toContainText(/\d{2}\.\d{2}\.2027/);
  expect(await chart.locator(S.taskBar).count()).toBeGreaterThanOrEqual(1);
  await expect(chart.locator(S.gridRow).filter({ hasText: child.outlineNumber }).first()).toContainText(child.title);
  await page.setViewportSize({ width: 1920, height: 4000 }); // alle 50 Zeilen ohne Virtualisierung im Dokument
  expect(await chart.locator(S.milestone).count()).toBe(milestones);
  expect(await chart.locator(S.link).count()).toBe(sample.links.length);
});

test('3 Ziehen meldet genau ein onTaskMove mit unveränderter Dauer', async ({ page }) => {
  await open(page, '?tasks=50&seed=1');
  await expect(page.getByTestId('move-count')).toHaveText('0');
  await dragFirstTaskBar(page, 160);
  await expect(page.getByTestId('move-count')).toHaveText('1');
  const move = JSON.parse((await page.getByTestId('last-move').textContent())!);
  const task = makeSampleProject(50, 1).tasks.find((t) => t.id === move.id)!;
  expect(task.kind).toBe('task');
  expect(move.start).toMatch(/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}(\.\d{3})?Z$/);
  expect(Date.parse(move.start)).toBeGreaterThan(Date.parse(task.start));
  expect(Date.parse(move.end) - Date.parse(move.start)).toBe(task.durationMin * 60_000);
});

test('4 readOnly: Ziehen meldet nichts', async ({ page }) => {
  await open(page, '?tasks=50&seed=1&readOnly=1');
  await dragFirstTaskBar(page, 160);
  await expect(page.getByTestId('move-count')).toHaveText('0');
});

test('5 Spaltenköpfe und Zeitachse sind deutsch, kein Text der Bibliothek bleibt stehen', async ({ page }) => {
  await open(page, '?tasks=50&seed=1');
  const chart = page.getByTestId('gantt-chart');
  for (const header of ['Nr.', 'Titel', 'Anfang', 'Ende']) {
    await expect(chart.getByText(header, { exact: true }).first()).toBeVisible();
  }
  await expect(chart.locator(S.scaleCell).filter({ hasText: 'Januar 2027' }).first()).toBeVisible();
  await expect(chart).not.toContainText(/Task name|Start date|Duration|January/);
});
```

- [ ] **7. Test ausführen (Testbox).** Vorlauf, dann `pnpm --dir web run e2e`. Erwartet rot in allen fünf neuen Tests: Zeitüberschreitung in `open`, weil unter `gantt-chart` kein Balken sichtbar wird.
- [ ] **8. Kleinste Umsetzung.** `GanttChart.tsx` und `GanttSpikePage.tsx` nach „Liefert" und mit den Namen aus Schritt 2; `main.tsx` und `gantt.json` anpassen; `GANTT_SELECTORS` am DOM ablesen und eintragen. Die Abbildung `GanttTask` nach Bibliotheksformat und zurück steht in `GanttChart.tsx` und wird nicht exportiert.
- [ ] **9. Tests ausführen.** Lokal `pnpm --dir web run lint && pnpm --dir web run typecheck && pnpm --dir web run test` grün; darin bleiben `importBoundary.test.ts` und `noHardcodedText.test.ts` grün. Auf der Testbox: Vorlauf, dann `pnpm --dir web run ci`, grün (6 Playwright-Tests).
- [ ] **10. Menschliche Sichtprüfung.** Der Prüfer öffnet `pnpm --dir web run dev` mit `?tasks=200`, zieht einen Balken und vermerkt im Commit-Text, dass Tabelle, Balken, Meilensteine und Linien erkennbar sind.
- [ ] **11. Commit.** `git add web/src/gantt/GanttChart.tsx web/src/gantt/GanttSpikePage.tsx web/src/main.tsx web/src/locales/de/gantt.json web/e2e/ganttSelectors.ts web/e2e/gantt.spec.ts docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "feat(web): zeige GANTT mit SVAR React Gantt hinter dem Adapter"`.

---

### Aufgabe 38: Messung mit 5 000 Arbeitspaketen (erste Darstellung, Scrollen, Ziehen) und ADR 0006 (S0-9)

**Dateien:**

- Anlegen: `web/perf/result.ts`, `web/perf/stats.ts`, `web/perf/evaluate.ts`, `web/perf/node/resultWriter.ts`, `web/perf/node/gantt.perf.ts`, `web/playwright.perf.config.ts`, `docs/adr/0006-gantt-bibliothek.md`, `perf/results/<jjjj-mm-tt>/gantt-browser-{cold,warm}-{1,2,3}.json` (erzeugt)
- Ändern: `docs/adr/0005-gantt-schwelle-bedienbar.md` (nur Abschnitt „Belege")
- Test: `web/perf/stats.test.ts`, `web/perf/evaluate.test.ts`, `web/perf/node/resultWriter.test.ts`, `web/perf/node/ganttAcceptance.test.ts`

**Schnittstellen:**

- Verbraucht: Feldtabelle, Dateinamen und Hash-Schlüssel aus dem Kopf, Abschnitt „Messdateien"; `ResultFilesTest` (Aufgabe 11); Schwellendatei, ADR 0005 und `thresholdsFrozen.test.ts` (Aufgabe 35); `GanttSpikePage`, `GANTT_SELECTORS` (Aufgabe 37).
- Liefert:

```ts
// web/perf/result.ts – Feldnamen wie `MeasurementResult` (Aufgabe 11), Feldtabelle im Kopf
export interface OperationStats { /* Felder von operations[] */ }
export interface MeasurementResult { /* Felder der Tabelle; suite 'gantt', task 'S0-9', hardwareProfile 'browser', dataset.name 'gantt-5000', gauges: [] */ }

// web/perf/stats.ts
export function percentile(samples: readonly number[], p: number): number; // Nearest Rank: Rang ceil(p / 100 * n) der sortierten Stichprobe
export function operationStats(name: string, samplesMs: readonly number[], errors: number): OperationStats;

// web/perf/evaluate.ts
export interface GanttThresholds { /* Form von web/perf/gantt-thresholds.json */ }
export type ViolationMetric = 'runs' | 'dataset' | 'idleFrame' | 'errors' | 'samples' | 'p50' | 'p95' | 'p99' | 'max';
export interface GanttViolation { state: 'cold' | 'warm' | null; run: number | null; operation: string | null; metric: ViolationMetric; actual: number; limit: number }
export interface GanttVerdict { pass: boolean; violations: GanttViolation[] }
export function evaluateGantt(results: readonly MeasurementResult[], thresholds: GanttThresholds): GanttVerdict;
export function groupSeries(results: readonly MeasurementResult[], thresholds: GanttThresholds): { valid: MeasurementResult[][]; invalid: MeasurementResult[][] };

// web/perf/node/resultWriter.ts
export function resultsRoot(env: Record<string, string | undefined>, repoRoot: string): string;
export function writeResult(result: MeasurementResult, resultsRoot: string): string; // liefert den Pfad; wirft, wenn die Datei existiert
```

  - `resultsRoot` liest nur `GANTT_RESULTS_ROOT` (Fälle in Schritt 1). `gantt.perf.ts` bestimmt das Ziel nur über diese Funktion.
  - `evaluateGantt` prüft in dieser Folge: Zahl der Läufe je Zustand genau gleich `thresholds.runs` (sonst ein Befund `runs`, dann Ende); je Lauf Datensatz, Leerlauf, dann je Operation der Schwelle Stichprobenzahl, Fehler, `p50` (nur wo die Schwelle `p50Ms` nennt; Nachtrag 2026-12-08), `p95`, `p99` (nur wo die Schwelle es nennt), `max`. `GanttThresholds` hat dafür `p50Ms?: number` neben `p99Ms?: number`. Eine fehlende Operation ergibt genau einen Befund `samples` mit `actual: 0`.
  - `groupSeries`: Eine Messreihe sind alle Läufe mit demselben `gitCommit`. Sie ist ungültig, wenn `evaluateGantt` für sie einen Befund `idleFrame` liefert, sonst gültig. Jede gültige Messreihe zählt, nicht nur die jüngste: Eine Messung, die die Schwelle verletzt, lässt sich nicht durch eine Wiederholung ersetzen.
  - Messdateien mit `dataset = { name: 'gantt-5000', seed: 1, openWorkItems: 5000, networkTasks: 5000 }`, `gauges: []` und `environment` mit `host`, `cpuLimit: 'none'`, `memoryLimit: 'none'`, `thresholdsSha256`, `library` (`<paket>@<version>` aus `package.json`), `browser` (Name und Version), `viewport: '1920x1080'`, `headless: 'true'`, `idleFrameMs` (Median als Text), `loadAvg1`.
  - `web/playwright.perf.config.ts`: `testDir: 'perf/node'`, `testMatch: '*.perf.ts'`, `workers: 1`, `retries: 0`, `timeout: 900_000`, `use.viewport: { width: 1920, height: 1080 }`, `use.deviceScaleFactor: 1`, Sprache, Zeitzone und `webServer` wie `playwright.config.ts`. Kein `process`.

Ablauf in `gantt.perf.ts`. Sechs Tests in dieser Folge: `cold-1`, `cold-2`, `cold-3`, `warm-1`, `warm-2`, `warm-3`. Die Laufnummer in der Datei ist die Nummer des Tests; ein zweiter Versuch am selben Tag scheitert am Überschreibschutz.

1. Einmal vor dem ersten der sechs Tests (`test.beforeAll`): Abbruch mit Fehler, wenn `git status --porcelain -- . ":(exclude)perf/results"` nicht leer ist. Der Ordner `perf/results` ist ausgenommen, weil die Läufe dort nacheinander ihre Dateien ablegen. `gitCommit` ist `git rev-parse HEAD`, `thresholdsSha256` der SHA-256 der Bytes von `web/perf/gantt-thresholds.json`.
2. Ein Init-Skript (`page.addInitScript`) legt `window.__perf` an: Es hält die Zeit des zweiten `requestAnimationFrame` fest, nachdem `GANTT_SELECTORS.bar` und `GANTT_SELECTORS.gridRow` erstmals im Dokument stehen (`initialRenderMs` ab `performance.timeOrigin`), und sammelt zwischen `startFrames()` und `stopFrames()` die Abstände aufeinanderfolgender `requestAnimationFrame`-Zeitstempel. Für `gantt.drag_drop` (Nachtrag 2026-12-08) hält es je Ablage den Zeitstempel (`event.timeStamp`) des letzten `pointerup` am `document` (Erfassung in der Capture-Phase) und die Zeit des zweiten `requestAnimationFrame` fest, nachdem sich der Text von `[data-testid="move-count"]` geändert hat (`MutationObserver`); die Stichprobe ist die Differenz. Produktivcode enthält keine Messhilfe.
3. Leerlauf: 120 Bilder auf `about:blank`, Median nach `environment.idleFrameMs`.
4. Erste Darstellung, 20 Stichproben mit `/?tasks=5000&seed=1` (`minSamples` aus ADR 0005; bis 2026-12-07 standen hier 10). Kalt: je Stichprobe `chromium.launch()` und neuer Kontext. Warm: ein Browser, davor 120 Sekunden Vorlauf (Punkte 5 und 6 in Schleife, nicht aufgezeichnet), dann 20 × `page.reload()`.
5. Scrollen auf der letzten geladenen Seite. Senkrecht: je Bild `scrollTop += 60` am Element `GANTT_SELECTORS.scrollContainerY`, bis das Ende erreicht ist und mindestens 1 500 Bildabstände gesammelt sind (bei Bedarf zurück an den Anfang und weiter). Waagerecht: danach je Bild `scrollLeft += 60` am Element `GANTT_SELECTORS.scrollContainerX`, bis 300 weitere Bildabstände gesammelt sind. Gezählt werden Abstände, nicht Bilder: n Bilder einer Erfassung ergeben n − 1 Abstände, und `minSamples` 1800 zählt Abstände (Nachtrag 2026-12-07, Fremdprüfung Runde 4). Je `errors + 1`, wenn am Ende des senkrechten Durchgangs `AP 5000` in keiner Zeile sichtbar ist, wenn sich `scrollTop` im senkrechten Durchgang nicht geändert hat oder wenn `scrollLeft` nach dem waagerechten Durchgang nicht größer als 0 ist.
6. Ziehen und Ablegen: nach `scrollTop = 0` zwanzig Balken nacheinander (`GANTT_SELECTORS.taskBar`, die ersten 20 Treffer; einen nicht sichtbaren Balken vorher mit `scrollIntoViewIfNeeded()` in den sichtbaren Bereich holen); je Balken eine eigene Erfassung der Bildabstände: Maustaste drücken, 60 Bewegungen um je 2 Pixel nach rechts, nach jeder Bewegung ein Bild abwarten, loslassen. Das ergibt je Balken 59 Abstände für `gantt.drag_frame` (zusammen 1180, `minSamples` 1000) und eine Stichprobe für `gantt.drag_drop` (zusammen 20, `minSamples` 20). `move-count` muss danach innerhalb von 5000 ms um genau 1 gestiegen sein, sonst `errors + 1` bei `gantt.drag_frame` und bei `gantt.drag_drop` (dann keine Stichprobe für `gantt.drag_drop`). Bis 2026-12-07 standen hier fünf Balken mit je 240 Bewegungen; geändert mit der Annahme von ADR 0005 (E5, Nachtrag 2026-12-08).
7. Datei schreiben mit `writeResult(result, resultsRoot(process.env, repoRoot))`.

Schritte:

- [ ] **1. Fehlschlagende Tests für Rechnung, Auswertung und Schreiber.** `web/perf/stats.test.ts`, mit `oneToHundred` = die Zahlen 100 bis 1 absteigend:

| Test | Zusicherung |
|---|---|
| `Perzentil nach Nearest Rank, unabhängig von der Reihenfolge` | `percentile(oneToHundred, p)` ist 95, 99, 50 für p = 95, 99, 50; `percentile([10, 20, 30], 95)` ist 30, mit p = 50 ist es 20; `percentile([7], 99)` ist 7; `percentile([], 95)` wirft `RangeError` |
| `operationStats füllt alle Felder der Messdatei` | `operationStats('gantt.scroll_frame', oneToHundred, 2)` gleich `{ name: 'gantt.scroll_frame', unit: 'ms', samples: 100, errors: 2, min: 1, p50: 50, p95: 95, p99: 99, max: 100 }` |

  `web/perf/evaluate.test.ts`. Die Schwelle `T` steht als feste Konstante im Test mit den Zahlen aus Aufgabe 35 und `decidedAt: '2026-12-10'`; eine geänderte Produktivdatei darf diese Tests nicht mitziehen. Ausgangslage `six()`: je drei Läufe `cold` und `warm` mit `gitCommit: 'a'.repeat(40)`, `idleFrameMs: '16.7'`, Datensatz wie oben und allen Werten genau auf der Schwelle (`gantt.initial_render` 20 Stichproben, p95 2000, max 3000; `gantt.scroll_frame` 1800, p50 18, p95 34, p99 51, max 100; `gantt.drag_frame` 1000, 18, 34, 51, 100; `gantt.drag_drop` 20, p95 200, max 500; Zahlen seit der Annahme am 2026-12-08). Werte ohne Schwelle (`p50` bei `initial_render` und `drag_drop`, `p99` bei beiden) stehen in `six()` weit über jeder Schwelle, zum Beispiel 9999, damit ein Test zeigt, dass sie nicht geprüft werden. Befunde in der Form `<operation oder ->:<metric>`:

| Test | Abwandlung von `six()` | Erwartung |
|---|---|---|
| `genau auf der Schwelle besteht` | keine | `{ pass: true, violations: [] }` |
| `ein einzelner Lauf über der Schwelle lässt alles durchfallen` | `warm`, Lauf 2: `gantt.scroll_frame` p95 34.1 | `pass: false`; `violations` gleich `[{ state: 'warm', run: 2, operation: 'gantt.scroll_frame', metric: 'p95', actual: 34.1, limit: 34 }]` |
| `p99, größter Wert, Stichprobenzahl und Fehler werden je Operation geprüft` | `cold`, Lauf 1: `initial_render` 19 Stichproben und max 3001; `scroll_frame` p99 52; `drag_frame` 1 Fehler; `drag_drop` max 501 | `gantt.drag_drop:max`, `gantt.drag_frame:errors`, `gantt.initial_render:max`, `gantt.initial_render:samples`, `gantt.scroll_frame:p99` |
| `p50 wird nur geprüft, wo die Schwelle es nennt` (Nachtrag 2026-12-08) | `warm`, Lauf 1: `scroll_frame` p50 18.5 (`six()` hat bei `initial_render` und `drag_drop` p50 9999) | `violations` gleich `[{ state: 'warm', run: 1, operation: 'gantt.scroll_frame', metric: 'p50', actual: 18.5, limit: 18 }]` |
| `fehlende Läufe, fehlende Operation, falscher Datensatz und ungültiger Leerlauf fallen durch` | nur fünf Läufe | `-:runs` |
| | `cold`, Lauf 1 ohne `gantt.drag_frame` | `gantt.drag_frame:samples` |
| | `cold`, Lauf 1 ohne `gantt.drag_drop` | `gantt.drag_drop:samples` |
| | `cold`, Lauf 1 mit `openWorkItems: 500`, `networkTasks: 500` | `-:dataset` |
| | `cold`, Lauf 1 mit `idleFrameMs: '33.3'` | `-:idleFrame` |
| `groupSeries trennt nach Commit und nennt nur Reihen mit ungültigem Leerlauf ungültig` | drei Reihen: `a…` unverändert; `b…` mit `idleFrameMs: '33.3'` in einem Lauf; `c…` mit `initial_render` p95 2001 in allen Läufen | `invalid` ist nur `b…`; `valid` sind `a…` und `c…` (die langsame Reihe bleibt gültig und fällt durch) |

  `web/perf/node/resultWriter.test.ts` (Umgebung `node`, `root` aus `mkdtempSync`, `sample(state, run, startedAt)` baut ein gültiges Ergebnis):

| Test | Zusicherung |
|---|---|
| `Dateiname folgt suite-profil-zustand-lauf unter dem Datum von startedAt` | `writeResult(sample('cold', 1, '2026-12-18T09:30:00Z'), root)` liefert `<root>/2026-12-18/gantt-browser-cold-1.json`; der gelesene Inhalt gleicht dem Ergebnis |
| `eine vorhandene Datei wird nie überschrieben` | ein zweites `writeResult` mit `('warm', 1)` am selben Datum wirft mit `/exists/i` |
| `ohne GANTT_RESULTS_ROOT liegt das Ziel im Repository, ein leerer Wert zählt als nicht gesetzt` | `resultsRoot({}, '/repo')` und `resultsRoot({ GANTT_RESULTS_ROOT: '' }, '/repo')` sind `'/repo/perf/results'` |
| `mit GANTT_RESULTS_ROOT ist das Ziel genau dieser Pfad` | `resultsRoot({ GANTT_RESULTS_ROOT: '/tmp/x' }, '/repo')` ist `'/tmp/x'` |

- [ ] **2. Tests ausführen.** `pnpm --dir web exec vitest run perf/stats.test.ts perf/evaluate.test.ts perf/node/resultWriter.test.ts`. Erwartet rot: `Failed to resolve import "./stats"`, `"./evaluate"`, `"./resultWriter"`.
- [ ] **3. Kleinste Umsetzung.** `web/perf/result.ts`, `stats.ts`, `evaluate.ts`, `node/resultWriter.ts` nach „Liefert". `writeResult` schreibt mit dem Dateimodus `wx`.
- [ ] **4. Tests ausführen.** Derselbe Befehl grün, dazu `pnpm --dir web run lint && pnpm --dir web run typecheck`.
- [ ] **5. Commit.** `git add web/perf/result.ts web/perf/stats.ts web/perf/evaluate.ts web/perf/node/resultWriter.ts web/perf/stats.test.ts web/perf/evaluate.test.ts web/perf/node/resultWriter.test.ts` und `git commit -m "feat(perf): werte GANTT-Messdateien gegen die Schwelle aus ADR 0005 aus"`.
- [ ] **6. Fehlschlagender Abnahmetest (Abnahmekriterium der Roadmap).** `web/perf/node/ganttAcceptance.test.ts` (Umgebung `node`; `thresholds` ist die Schwellendatei):

```ts
test('jede Messreihe der Bibliothek mit gültigem Messaufbau hält die Schwelle aus ADR 0005 in allen sechs Läufen', () => {
  const all = ganttResultFiles().map((f) => JSON.parse(readFileSync(f, 'utf8')) as MeasurementResult); // perf/results/*/gantt-browser-*.json
  expect(all.length, 'keine GANTT-Messdatei unter perf/results').toBeGreaterThan(0);
  const newest = all.reduce((a, b) => (a.startedAt > b.startedAt ? a : b));
  const { valid, invalid } = groupSeries(all.filter((r) => r.environment.library === newest.environment.library), thresholds);
  expect(invalid.length, 'Messreihen mit ungültigem Leerlauf').toBeLessThanOrEqual(thresholds.maxInvalidSeries);
  expect(valid.length, 'keine Messreihe mit gültigem Messaufbau').toBeGreaterThan(0);
  for (const series of valid) expect(evaluateGantt(series, thresholds), series[0].gitCommit).toEqual({ pass: true, violations: [] });
});

```

  Zweiter Test, `die Zahlen in ADR 0005 sind die Zahlen der Schwellendatei`: Das ADR enthält je Operation, für `idleFrameMs` und für `maxInvalidSeries` genau die Tabellenzeile, die Aufgabe 35 vorschreibt, gebildet aus den Werten der Schwellendatei (`p50Ms ?? '-'`, `p99Ms ?? '-'`). Nachtrag 2026-12-08: Dieser Vergleich steht seit der Annahme von ADR 0005 als dritter Test in `web/perf/node/thresholdsSampling.test.ts`; der zweite Test entfällt hier, `ganttAcceptance.test.ts` hat nur den Test oben.
- [ ] **7. Test ausführen.** `pnpm --dir web exec vitest run perf/node/ganttAcceptance.test.ts`. Erwartet rot: `keine GANTT-Messdatei unter perf/results: expected 0 to be greater than 0`. Der Test bleibt bis Schritt 12 rot und wird erst mit den Messdateien eingecheckt.
- [ ] **8. Messprogramm.** `web/playwright.perf.config.ts` und `web/perf/node/gantt.perf.ts` nach „Liefert" und dem Ablauf. Probelauf lokal nur zur Fehlersuche: `GANTT_RESULTS_ROOT=/tmp/gantt-probe pnpm --dir web run perf:gantt`. An einer Probedatei prüfen: `environment.thresholdsSha256` gleicht `sha256sum web/perf/gantt-thresholds.json`. Probedateien werden nie eingecheckt.
- [ ] **9. Commit vor der Messung.** `git add web/playwright.perf.config.ts web/perf/node/gantt.perf.ts` und `git commit -m "perf(web): füge Messprogramm für GANTT mit 5 000 Arbeitspaketen hinzu"`. Die Messung läuft auf genau diesem Commit.
- [ ] **10. Messung (Testbox).** Zuerst `ssh testbox tb-status`: Läuft dort ein anderer Auftrag, abwarten. Dann synchronisieren und über `tb-run` mit dem Etikett `protrack:gantt-messung`: Vorlauf, dann `pnpm --dir web run perf:gantt`. Erwartet: sechs bestandene Playwright-Tests und sechs neue Dateien `perf/results/<datum>/gantt-browser-{cold,warm}-{1,2,3}.json` auf der Testbox.
- [ ] **11. Rohergebnisse holen.** `rsync -a testbox:work/protrack/perf/results/ ./perf/results/` (ohne `--delete`), bevor wieder zur Testbox synchronisiert wird. Die Dateien werden nicht bearbeitet.
- [ ] **12. Prüfung gegen das datierte ADR.** `pnpm --dir web exec vitest run perf/node/ganttAcceptance.test.ts perf/node/thresholdsFrozen.test.ts` und `./gradlew :perf:test --tests "org.protrack.perf.result.ResultFilesTest"`. Erwartet grün. Gegenprobe mit Rücknahme für den vierten Wächterfall, der bis hierher keine Datei sah: in `gantt-thresholds.json` vorübergehend `"maxMs": 100` der Operation `gantt.drag_frame` auf `101` setzen, `thresholdsFrozen.test.ts` ist rot im vierten Test (und im fünften, Hash im ADR); `git checkout web/perf/gantt-thresholds.json`.
  - **Rot wegen der Schwelle:** Die Dateien bleiben und werden eingecheckt; Schwellendatei und ADR 0005 bleiben unberührt. Weiter mit Schritt 13, Entscheidung „SVAR React Gantt wird ersetzt"; dann gilt die Abbruchregel aus Aufgabe 37, und die Schritte 10 bis 14 laufen mit der Ersatzbibliothek erneut. Hält auch sie die Schwelle nicht: Stopp und Vorlage beim Auftraggeber.
  - **Rot wegen `errors`:** zählt wie eine verletzte Schwelle. Ein Fehler im Messprogramm selbst wird nur behoben, wenn ein Test in `gantt.spec.ts` ihn belegt; der Fall und die neue Messreihe stehen mit Begründung in ADR 0006, und der Prüfer bestätigt sie dort.
  - **Rot wegen `idleFrame`:** Nur dann ist der Messaufbau ungültig (Rechner belastet oder gedrosselt). Ursache beheben, neu messen; die alten Dateien bleiben und werden eingecheckt. Die neue Messreihe braucht einen neuen Commit (`gitCommit` bestimmt die Reihe); ohne Codeänderung genügt `git commit --allow-empty -m "perf(web): wiederhole GANTT-Messung"`. Nach `maxInvalidSeries` ungültigen Messreihen je Bibliothek: Stopp und Vorlage beim Auftraggeber.
- [ ] **13. ADR 0006 schreiben.** `docs/adr/0006-gantt-bibliothek.md` mit dem ADR-Kopf (`Aufgabe: S0-9`). Kontext: Fragen F1 bis F5. Belege: je Frage Testname und Ergebnis; je Lauf eine Zeile mit `p50`, `p95`, `p99`, `max`, Stichproben und Fehlern je Operation neben der Schwelle; Pfade der Messdateien; Commit der Messung; Version der Bibliothek und von React. Entscheidung: „SVAR React Gantt (MIT-Kern) bleibt hinter dem Adapter" oder „wird ersetzt durch …". Folgen: was der MIT-Kern für Stufe 2 nicht liefert, soweit der Spike es gezeigt hat (nur beobachtete Lücken, keine Vermutungen); danach der Absatz „Grenzen der Messung" wörtlich aus dem Kopf, Abschnitt „ADR", mit der Datenträgerart aus `ssh testbox lsblk -d -o NAME,ROTA,MODEL`. In ADR 0005 unter „Belege" den Verweis auf ADR 0006 und die Messdateien eintragen; kein anderer Abschnitt von ADR 0005 ändert sich.
- [ ] **14. Menschliche Prüfung und Commit.** Der Prüfer vergleicht die Tabelle mit den Dateien, trägt sich ein und setzt `Status: angenommen`. `git add perf/results/<datum>/gantt-browser-{cold,warm}-{1,2,3}.json web/perf/node/ganttAcceptance.test.ts docs/adr/0006-gantt-bibliothek.md docs/adr/0005-gantt-schwelle-bedienbar.md docs/nachweise/stufe-0-ist-aufwand.md` (dazu die Dateien jeder ungültigen Messreihe) und `git commit -m "perf(web): belege GANTT mit 5 000 Arbeitspaketen und entscheide die Bibliothek (ADR 0006)"`.
- [ ] **15. Gesamtlauf (Testbox).** `./ci.sh`. Erwartet grün, einschließlich `thresholdsFrozen.test.ts` und `ResultFilesTest` über die eingecheckten Messdateien.

---

### Aufgabe 39: Auftrag Lizenzprüfung bpmn-js als Dokument (S0-10)

**Dateien:**

- Anlegen: `docs/auftraege/2026-12-lizenzpruefung-bpmn-js.md`, `docs/auftraege/anlagen/bpmn-js-18.33.1-LICENSE.txt`

**Schnittstellen:**

- Verbraucht: Konzept Abschnitt 13 und 20, Roadmap Abschnitt 5 (Gate G4); bpmn-js 18.33.1 (Kopf, „Nicht verwendet in Stufe 0"); Entscheidung E8. Kein Code, keine Abhängigkeit: bpmn-js wird in Stufe 0 nicht eingebaut.
- Liefert: das Auftragsdokument für die juristische Prüfung und den Nachweis, dass sie beauftragt ist (Felder „Beauftragt am", „Beauftragt bei"). Das Ergebnis der Prüfung ist Eingang für G4 und gehört nicht zu Stufe 0.

Der Plan trifft keine juristische Aussage. Das Dokument beschreibt Sachverhalt und Fragen; die Antwort gibt die beauftragte Stelle.

Schritte:

- [ ] **1. Prüfliste zuerst.** Die Abnahme des Dokuments ist dieser Befehl; er muss vor dem Schreiben fehlschlagen (`No such file`):

```bash
f=docs/auftraege/2026-12-lizenzpruefung-bpmn-js.md
for h in "## Auftrag" "## Sachverhalt" "## Fragen" "## Erwartetes Ergebnis" "## Fristen" "## Folgen je Ergebnis" "## Anlagen" "## Stand"; do
  grep -qxF "$h" "$f" || { echo "fehlt: $h"; exit 1; }
done
grep -q "18.33.1" "$f" && grep -q "AGPL-3.0" "$f" && grep -q "diagram-js" "$f" && test -s docs/auftraege/anlagen/bpmn-js-18.33.1-LICENSE.txt && echo ok
```

- [ ] **2. Lizenztext sichern.** Vor dem Schreiben die Version prüfen (`https://registry.npmjs.org/bpmn-js/latest`); weicht sie von 18.33.1 ab, die neue Version in Dokument, Dateiname und Prüfliste verwenden. Den Lizenztext unverändert aus dem veröffentlichten Paket dieser Version nach `docs/auftraege/anlagen/bpmn-js-18.33.1-LICENSE.txt` kopieren (Datei `LICENSE` aus dem Tarball von `registry.npmjs.org`, nicht vom Entwicklungszweig). Abrufdatum und Quelle stehen im Auftragsdokument.
- [ ] **3. Dokument schreiben.** `docs/auftraege/2026-12-lizenzpruefung-bpmn-js.md` mit diesen Abschnitten:
  - **Auftrag:** Juristische Prüfung der Frage aus Gate G4: Ist die Wasserzeichen-Auflage der bpmn-js-Lizenz mit AGPL-3.0 vereinbar? Auftraggeber ist der Auftraggeber von ProTrack.
  - **Sachverhalt:** ProTrack-Kern unter AGPL-3.0 (Entscheidung vom 2026-12-01); Plugin-SDK, API-Beschreibung und Manifest-Schema unter Apache-2.0. Geplante Nutzung: bpmn-js als Workflow-Editor in der Oberfläche ab Stufe 4 (S4-2), ausgeliefert als Teil der Anwendung, die Dritte selbst betreiben und verändern dürfen. bpmn-js 18.33.1; Feld `license` im Paket: `SEE LICENSE IN LICENSE`, kein SPDX-Kennzeichen. Der Lizenztext ist der MIT-Wortlaut mit einem Zusatz: Der Quelltext, der das bpmn.io-Wasserzeichen mit Link auf https://bpmn.io anzeigt, darf nicht entfernt oder geändert werden; das Wasserzeichen muss vollständig sichtbar bleiben und darf nicht überdeckt werden. bpmn-js hängt von diagram-js ab; das Konzept führt diagram-js als MIT. Quellen mit Abrufdatum: Anlage, https://forum.bpmn.io/t/license-questions/85.
  - **Fragen:** (1) Darf bpmn-js mit dieser Auflage in ein Werk aufgenommen werden, das als Ganzes unter AGPL-3.0 verbreitet wird? (2) Ist die Auflage eine weitere Beschränkung im Sinn der AGPL-3.0, die Empfänger entfernen dürften, und was folgt daraus für ProTrack und für Betreiber, die ProTrack verändern? (3) Welche Hinweis- und Kennzeichnungspflichten entstehen bei Auslieferung als Quelltext, als gebautes Paket und beim Betrieb als Dienst? (4) Ändert sich die Antwort, wenn der Editor als getrennt ladbares Modul unter eigener Lizenzangabe ausgeliefert wird? (5) Bestätigt die Prüfung, dass diagram-js ohne diese Auflage nutzbar ist, sodass der Ausweichweg trägt?
  - **Erwartetes Ergebnis:** Schriftliche Stellungnahme mit einer der drei Antworten „vereinbar", „vereinbar unter Bedingungen" (Bedingungen benannt) oder „nicht vereinbar", je Frage begründet.
  - **Fristen:** Beauftragung in Stufe 0. Das Ergebnis soll zum Ende von Stufe 3a vorliegen, damit der Ausweichweg planbar bleibt; es muss vor Beginn von Stufe 4 vorliegen. Fehlt es, beginnt Stufe 4 nicht, und Version 1.0 verschiebt sich um die Wartezeit (Roadmap, Abschnitt 5).
  - **Folgen je Ergebnis:** Vereinbar: S4-2 wie geplant. Nicht vereinbar: Editor auf diagram-js selbst bauen; S4-2 wächst grob auf das Doppelte, nicht belastbar geschätzt; der Listen-Editor bleibt unberührt. Unter Bedingungen: Die Bedingungen werden als ADR vor Stufe 4 bewertet.
  - **Anlagen:** `anlagen/bpmn-js-18.33.1-LICENSE.txt`; Konzept Abschnitt 13; Roadmap Abschnitt 5.
  - **Stand:** Tabelle mit den Feldern „Beauftragt am", „Beauftragt bei", „Zugesagte Frist", „Ergebnis liegt vor am", „Ergebnis (Verweis)". Alle Felder zunächst leer.
- [ ] **4. Prüfliste ausführen.** Befehl aus Schritt 1, erwartet `ok`.
- [ ] **5. Commit.** Zeile `| 39 | S0-10 | <Personentage> | <Datum> |` in `docs/nachweise/stufe-0-ist-aufwand.md` eintragen. `git add docs/auftraege/2026-12-lizenzpruefung-bpmn-js.md docs/auftraege/anlagen/bpmn-js-18.33.1-LICENSE.txt docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "docs: erstelle Auftrag zur Lizenzprüfung von bpmn-js (S0-10)"`. So hängt die Kalibrierung (Aufgabe 40) nicht an E8.
- [ ] **6. Beauftragen (Mensch, E8).** Der Auftraggeber wählt die prüfende Stelle, versendet das Dokument mit Anlage und trägt „Beauftragt am", „Beauftragt bei" und „Zugesagte Frist" ein. Abnahme von S0-10: `grep -E "^\| Beauftragt am \| [0-9]{4}-[0-9]{2}-[0-9]{2} \|" docs/auftraege/2026-12-lizenzpruefung-bpmn-js.md` findet eine Zeile. `git add docs/auftraege/2026-12-lizenzpruefung-bpmn-js.md` und `git commit -m "docs: vermerke Beauftragung der Lizenzprüfung bpmn-js"`. Ein KI-Agent füllt diese Felder nicht.
## Abschluss von Stufe 0

### Aufgabe 40: Kalibrierung und Vorlage zu G5 (Roadmap Abschnitt 2, Gate G5)

**Dateien:**

- Anlegen: `docs/nachweise/stufe-0-kalibrierung.md`, `docs/vorlagen/g5-zeitrahmen.md`
- Ändern: `docs/nachweise/stufe-0-ist-aufwand.md` (eigene Zeile)

**Schnittstellen:**

- Verbraucht: `docs/nachweise/stufe-0-ist-aufwand.md` (Zeilen der Aufgaben 1 bis 39); `docs/nachweise/stufe-0-nachweisbericht.md` mit den Zeilen `Ergebnis G1: …`, `Ergebnis G2: …`, `Ergebnis G3: …` (Aufgabe 17); ADR 0003, 0004, 0006; `docs/vorlagen/entscheidungen-vor-beginn.md` (Aufgabe 1); Roadmap Abschnitte 2, 5, 6 und 9; Absatz „Grenzen der Messung" aus dem Abschnitt „ADR" des Plans.
- Liefert: den Vergleich von Ist-Aufwand und Schätzung, die neu gerechneten Spannen der Stufen 1 bis 4 und die Vorlage, in der der Auftraggeber Zeitrahmen und Teamgröße festlegt. Kein Code.

Festlegungen (Entscheidungen dieses Plans; der Auftraggeber kann eine andere Rechenregel vorgeben, sie steht dann im Dokument):

- **Einheit:** 5 Personentage sind 1 PW. Zahlen mit einer Nachkommastelle.
- **Herkunft der Personentage (Vorschlag, Entscheidung des Auftraggebers):** Welle 1 hat nur die Laufzeit des KI-Agenten erfasst (Globale Vorgaben, Ist-Aufwand). Vorschlag: Die Kalibrierung weist Agentenlaufzeit und menschlichen Prüfaufwand je Paket getrennt aus und rechnet `r` mit ihrer Summe. Grund: Die Roadmap setzt die menschliche Prüfung ohne Beschleunigung an (Abschnitt 2) und erwartet dort den Engpass (Abschnitt 6, Grund 3); ohne den Prüfaufwand wäre der Ist-Aufwand zu klein.
- **Schätzung je Paket:** Größenklasse der Roadmap mit Zuschlag, untere Grenze × 1,15, obere × 1,25. K: 1,15–2,5 PW, Mitte 1,825. M: 2,3–6,25 PW, Mitte 4,275. Gerechnet wird mit diesen Werten; die Tabelle zeigt sie auf eine Nachkommastelle gerundet (K 1,2–2,5; M 2,3–6,3). Pakete und Klassen: S0-1 K, S0-2 M, S0-3 K, S0-4 M, S0-5 K, S0-6a M, S0-6b M, S0-7 K, S0-8 M, S0-9 K. S0-10 und Aufgabe 40 werden genannt, aber nicht in die Summe gerechnet (die Roadmap rechnet S0-10 nicht ein). Stufe 0 gesamt: 17–44 PW.
- **Zwei Gruppen:** Routine (S0-2, S0-3) und Nicht-Routine (alle anderen). Je Gruppe das Verhältnis `r` = Summe Ist ÷ Summe der Mitten, auf zwei Nachkommastellen. Die Trennung folgt dem Satz der Roadmap, dass Stufe 0 wenig über die Wirkung der KI auf Routinearbeit sagt.
- **Neue Spanne je Stufe 1 bis 4:** untere Grenze = alte untere Grenze × kleineres `r`, auf ganze PW abgerundet; obere Grenze = alte obere Grenze × max(größeres `r`, 1), auf ganze PW aufgerundet. Die obere Grenze sinkt also nicht (Roadmap, Abschnitt 9: Spannen nicht verengen, bevor Ist-Werte vorliegen). Alte Spannen: Stufe 1 47–115, Stufe 2 28–64, Stufe 3 45–105, Stufe 4 36–84 PW.
- **Gates:** G1 mit Ausgang Variante B: 2 bis 5 PW Mehraufwand, verteilt auf S1-3, S4-1 und S4-3; im Dokument als eigene Zeile, hälftig auf Stufe 1 und Stufe 4 gerechnet. G2 ungünstig: unbeziffert, als Hinweis zu S2-1 und S2-3 („am oberen Rand oder darüber"). G3 verletzt: Stufe 0 ist nicht abgeschlossen; die Kalibrierung nennt den Stand als vorläufig, und der Auftraggeber entscheidet zuerst nach Roadmap Abschnitt 5.
- **Kalenderspannen:** je Stufe und Teamgröße (2, 3, 5 Personen) nach Roadmap Abschnitt 6: untere Aufwandsgrenze ÷ obere Kapazität, obere ÷ untere, nach außen auf ganze Wochen gerundet, mindestens die Untergrenze der längsten Kette. Kapazitäten und Untergrenzen werden unverändert aus der Roadmap übernommen.
- Die Kalibrierung ändert weder Roadmap noch Konzept. Sie ist eine Vorlage.

Schritte:

- [ ] **1. Prüfliste zuerst.** Die Abnahme der beiden Dokumente ist dieser Befehl; er muss vor dem Schreiben fehlschlagen (`No such file`):

```bash
k=docs/nachweise/stufe-0-kalibrierung.md
v=docs/vorlagen/g5-zeitrahmen.md
for h in "## Ist-Aufwand je Paket" "## Vergleich mit der Schätzung" "## Rechenregel" "## Neue Spannen der Stufen 1 bis 4" "## Ausgang der Gates G1 bis G3" "## Kalenderspannen" "## Grenzen der Messung" "## Grenzen der Kalibrierung"; do
  grep -qxF "$h" "$k" || { echo "fehlt in Kalibrierung: $h"; exit 1; }
done
for p in S0-1 S0-2 S0-3 S0-4 S0-5 S0-6a S0-6b S0-7 S0-8 S0-9; do
  grep -qE "^\| $p \| (K|M) \| [0-9]+,[0-9] \| [0-9]+,[0-9]–[0-9]+,[0-9] \| (unter|in|über) \|$" "$k" || { echo "Zeile fehlt oder falsche Form: $p"; exit 1; }
done
for s in 1 2 3 4; do
  grep -qE "^\| Stufe $s \| [0-9]+–[0-9]+ \| [0-9]+–[0-9]+ \|" "$k" || { echo "neue Spanne fehlt: Stufe $s"; exit 1; }
done
grep -q "nicht übertragbar" "$k" || { echo "Absatz Grenzen der Messung fehlt"; exit 1; }
! grep -q "JJJJ\|TODO\|XX" "$k" || { echo "Platzhalter in Kalibrierung"; exit 1; }
for h in "## Kalibrierung" "## Zu bestätigen vor G5" "## Zeitrahmen und Teamgröße" "## Stand"; do
  grep -qxF "$h" "$v" || { echo "fehlt in Vorlage: $h"; exit 1; }
done
test "$(grep -cE '^\| B[1-7] \|' "$v")" = 7 || { echo "Vorlage braucht die Zeilen B1 bis B7"; exit 1; }
echo ok
```

- [ ] **2. Prüfliste ausführen.** Erwartet: `grep: docs/nachweise/stufe-0-kalibrierung.md: No such file or directory` und `fehlt in Kalibrierung: ## Ist-Aufwand je Paket`, Exit-Code 1.
- [ ] **3. Eingänge prüfen.** `docs/nachweise/stufe-0-ist-aufwand.md` hat je eine Zeile für die Aufgaben 1 bis 39 (entfallene Aufgaben mit 0 Personentagen). Fehlt eine Zeile oder ein Wert: Stopp, die Aufgabe trägt nach; geschätzte Werte werden nicht eingesetzt. Der Nachweisbericht trägt die drei Zeilen `Ergebnis G1`, `Ergebnis G2`, `Ergebnis G3`.
- [ ] **4. Kalibrierung schreiben.** `docs/nachweise/stufe-0-kalibrierung.md` mit diesen Abschnitten:
  - **Ist-Aufwand je Paket:** Tabelle `| Paket | Klasse | Ist (PW) | Schätzung (PW) | Lage |`, je Paket S0-1 bis S0-9 eine Zeile; Ist ist die Summe der Personentage aller Aufgaben mit diesem Paket ÷ 5; Lage ist `unter`, `in` oder `über` der Schätzung. Darunter S0-10 und Aufgabe 40 als Text und die Summe gegen 17–44 PW.
  - **Vergleich mit der Schätzung:** je Gruppe (Routine, Nicht-Routine) Summe Ist, Summe der Mitten, `r`. Zwei bis vier Sätze dazu, welche Pakete die Abweichung tragen. Keine Deutung über die Zahlen hinaus.
  - **Rechenregel:** die Festlegungen oben, wörtlich.
  - **Neue Spannen der Stufen 1 bis 4:** Tabelle `| Stufe | Spanne alt (PW) | Spanne neu (PW) | Rechnung |`, Zeilen `Stufe 1` bis `Stufe 4`, dazu die Summe.
  - **Ausgang der Gates G1 bis G3:** je Gate die Ergebniszeile aus dem Nachweisbericht, der Verweis auf das ADR und die Folge für die Spannen nach den Festlegungen.
  - **Kalenderspannen:** Tabelle je Stufe für 2, 3 und 5 Personen, alt und neu.
  - **Grenzen der Messung:** der Absatz aus dem Abschnitt „ADR" des Plans, wörtlich, mit der Datenträgerart aus ADR 0002.
  - **Grenzen der Kalibrierung:** Stufe 0 besteht überwiegend aus Messungen, Spikes und Entscheidungen; Routinearbeit sind nur S0-2 und S0-3. Die Wirkung der KI auf Routinearbeit wird an S1-1a, S1-1b und S1-5 gemessen; die zweite Kalibrierung nach Stufe 1 löst die Überprüfung des Rahmens aus (Roadmap, Abschnitte 2 und 9). Ein Anteil für Korrekturen aus der Eigennutzung ist nicht eingerechnet.
- [ ] **5. Rechnung gegenprüfen.** Ein zweiter Bearbeiter oder der Prüfer rechnet die Summe der Personentage (`awk -F'|' 'NR>2 {s+=$4} END {print s}' docs/nachweise/stufe-0-ist-aufwand.md`), beide `r` und eine der vier neuen Spannen von Hand nach. Abweichung: berichtigen, nicht runden.
- [ ] **6. Vorlage schreiben.** `docs/vorlagen/g5-zeitrahmen.md` mit diesen Abschnitten:
  - **Kalibrierung:** Verweis auf `docs/nachweise/stufe-0-kalibrierung.md`, die Tabelle der neuen Spannen und der Kalenderspannen, der Ausgang von G1 bis G3 in je einer Zeile.
  - **Zu bestätigen vor G5:** Tabelle `| Nr. | Punkt (Roadmap, Abschnitt 9) | Vorschlag der Roadmap | Bestätigt am | Bestätigt von |` mit genau diesen Zeilen: `B1` Zuordnung der Konzeptteile ohne Stufe (Vorbedingung von G5); `B2` Teilung der drei Pakete in Stufe 1 und die Spanne 47–115 PW; `B3` Vorabversionen 0.1 bis 0.4 für die Stufen 1, 2, 3a, 3b; `B4` Reihenfolge von Budget und Messung (schon mit E3 bestätigt, hier mit Datum übernommen); `B5` Anteil für Korrekturen aus der Eigennutzung: null bis zur zweiten Kalibrierung, oder eine vom Auftraggeber vorgegebene Höhe; `B6` Untergrenze der Kalenderspannen: eine Person je Paket, oder G-Pakete zu zweit; `B7` Überprüfung des Rahmens nach der zweiten Kalibrierung. Die beiden letzten Spalten sind leer.
  - **Zeitrahmen und Teamgröße:** Felder „Teamgröße ab Stufe 1", „Zeitrahmen bis Version 1.0", „Stufe 3 parallel oder nacheinander", alle leer. Dazu der Satz der Roadmap: Der Umfang ist fest; ist der Rahmen zu eng, ändert sich die Teamgröße oder der Rahmen.
  - **Stand:** Tabelle mit den Feldern „Vorgelegt am", „Entschieden am", „Entschieden von". Alle leer.
- [ ] **7. Prüfliste ausführen.** Befehl aus Schritt 1, erwartet `ok`.
- [ ] **8. Commit.** Zeile `| 40 | Kalibrierung | <Personentage> | <Datum> |` in `docs/nachweise/stufe-0-ist-aufwand.md` eintragen. `git add docs/nachweise/stufe-0-kalibrierung.md docs/vorlagen/g5-zeitrahmen.md docs/nachweise/stufe-0-ist-aufwand.md` und `git commit -m "docs: lege Kalibrierung nach Stufe 0 und Vorlage zu G5 vor"`.
- [ ] **9. Entscheiden (Mensch).** Der Auftraggeber bestätigt B1 bis B7, trägt Teamgröße und Zeitrahmen ein und füllt „Stand". Abnahme: `grep -cE "^\| B[1-7] \|.*\| [0-9]{4}-[0-9]{2}-[0-9]{2} \| [^|]+ \|$" docs/vorlagen/g5-zeitrahmen.md` ergibt `7`, und `grep -E "^\| Entschieden am \| [0-9]{4}-[0-9]{2}-[0-9]{2} \|" docs/vorlagen/g5-zeitrahmen.md` findet eine Zeile. `git add docs/vorlagen/g5-zeitrahmen.md` und `git commit -m "docs: vermerke Entscheidung des Auftraggebers zu G5"`. Ein KI-Agent füllt diese Felder nicht. Stufe 1 beginnt erst nach diesem Commit.

### Gates

Reihenfolge der Gates und ihre Belege (Roadmap, Abschnitte 4 und 5):

1. **G4** ist nur beauftragt: Aufgabe 39 kann am ersten Tag laufen. Das Ergebnis gehört nicht zu Stufe 0. Stand 2026-12-06: Aufgabe 39 ist nicht begonnen. Ihre Schritte 1 bis 5 hängen an nichts, Schritt 6 („Beauftragen") hängt an E8, und E8 ist offen.
2. **G2 Netzlimit:** ADR 0004 (Aufgabe 31), gemessen gegen das Budget aus ADR 0002. Abschnitt G2 im Nachweisbericht.
3. **G1 Laufzeit:** ADR 0003 (Aufgabe 17) nach der Regel aus ADR 0002. Belege: die vollständige Vergleichsmessung beider Varianten aus Aufgabe 16 (24 Dateien), die Fehlerfälle aus Aufgabe 23 und die Antwort des Auftraggebers zur Zählweise von Bedingung (3) (E2, `docs/vorlagen/g1-bedingung-3.md`). ADR 0003 nennt alle drei Bedingungen mit Wert, auch wenn (3) allein entscheidet. Abschnitt G1 im Nachweisbericht.
4. **G3 Lastbudgets:** Abschnitt G3 in `docs/nachweise/stufe-0-nachweisbericht.md` (Aufgabe 17): Messwerte aus den Aufgaben 14, 16 und 31 gegen ADR 0002. G3 fällt erst, wenn G1 feststeht, weil die Suite der gewählten Variante zählt.
5. **G5 Zeitrahmen:** Aufgabe 40 liefert die Kalibrierung und die Vorlage. Den Rahmen legt der Auftraggeber fest (Aufgabe 40, Schritt 9); vorher bestätigt er die Zuordnung der Konzeptteile ohne Stufe und die übrigen offenen Punkte aus Roadmap Abschnitt 9.

ADR 0001 (Aufgabe 3) ist Vorbedingung aller Gates; der Auftraggeber nimmt es mit der Tabelle der Abweichungen von der neuesten Version an. ADR 0005 und ADR 0006 (Aufgaben 35 und 38) belegen das Abnahmekriterium zum GANTT und gehören zu keinem Gate. G1, G2, G3 und G5 fallen am Ende von Stufe 0; Stufe 1 beginnt erst nach G1, G3 und G5. Der Nachweisbericht und die ADR 0002, 0003, 0004 und 0006 tragen den Absatz „Grenzen der Messung"; kein Gate-Ergebnis gilt als auf andere Hardware übertragbar.

Vor dem Abschluss ist `docs/vorlagen/entscheidungen-vor-beginn.md` vollständig: Jede Zeile E1 bis E8 trägt Antwort, Datum und Name. **Vorschlag, Entscheidung des Auftraggebers:** Auch E9 trägt Antwort, Datum und Name, weil die Reihenfolge der Welle 1 auf E9 beruht (Aufgaben 11, 18, 25, 28 bis 30 und 32).

Parallel möglich (die Aufteilung der offenen Aufgaben nach Welle 1 steht im Abschnitt „Ausführung in Wellen"): zu zweit Fundament (Aufgaben 1 bis 17) und Spikes (Aufgaben 18 bis 24, 28 bis 31); zu dritt dazu S0-7 (Aufgaben 25 bis 27) und S0-9 mit S0-3 (Aufgaben 32 bis 38). Aufgabe 39 läuft unabhängig. Nicht teilbar ist die Messkette S0-4 → S0-5 → S0-6b (Aufgaben 11 bis 17); die Messung in Aufgabe 31 wartet auf ADR 0002. Aufgabe 40 ist die letzte Aufgabe. Mehr als drei Personen finden in Stufe 0 keine unabhängige Arbeit.
