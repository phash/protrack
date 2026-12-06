# ProTrack – Technisches Konzept, Version 2

Stand: 2026-12-01 · Status: überarbeitet nach Experten-Runde · Arbeitstitel „ProTrack"
Vorgänger: `docs/konzept.md` · Protokoll der Runde: `docs/review/protokoll.md`

## 0. Was sich gegenüber Version 1 geändert hat

| Thema | Version 1 | Version 2 |
|---|---|---|
| Planungseinheit | ganze Arbeitstage | intern Minuten, Kalender mit Arbeitszeitfenstern, Anzeige in Tagen |
| Ist-Daten | nur `percent_done` | Ist-Start, Ist-Ende, Restdauer, Abweichung zur Baseline |
| Ressourcen | Anteil je Person, nur Anzeige | Zuweisung mit Einheiten, Task-Typ im Datenmodell, Personenkalender wirkt bei Einzelzuweisung |
| Terminrechnung | immer synchron in der Transaktion | synchron nur bei direkter Planungsänderung bis zu gemessener Grenze, sonst asynchron; Planrevisionen |
| Projektübergreifend | Änderung schreibt sofort in fremdes Projekt | lose Kopplung mit „ausstehender Auswirkung" und Übernahme |
| Status-Schreibweg | Listener setzt Status | `StatusProjector` als einzige Schreibstelle, geschützte Felder |
| BPMN-Umfang | voller Umfang mit Strukturregeln | reduziertes Profil für 1.0, wiederverwendbare Bausteine statt Call Activities |
| Ausdrücke | Positivliste als Regel | eigener Expression-Manager mit geprüftem Syntaxbaum |
| Workflow-Änderung | automatisches Mitwandern | expliziter Auftrag mit Probelauf und Blocker-Liste |
| Engine-Last | Instanz endet mit End-Status | zusätzlich hartes Zeilenbudget je offenem Ticket, SLA-Scanner statt Timer |
| Plugins | drei Stufen in 1.0 | zwei Stufen in 1.0; WASM-Hooks nach 1.0 |
| Plugin-UI | iframe-Sandbox | eigene Origin, kein `allow-same-origin`, gebundenes Kurzzeit-Token |
| Mitgelieferte Erweiterungen | alle im Prozess | Importer und MIME-Parser als kurzlebiger Kindprozess |
| Freie Felder | Ausdrucksindex je Feld | typisierte Suchtabellen |
| Modulgrenzen | kein Zugriff auf fremde Tabellen | zusätzlich versionierte Leseviews für Abfragen |
| Echtzeit | Änderungen per SSE | SSE sendet nur Invalidierung, Client lädt autorisiert nach |
| Stufen | Großbetrieb und PM-Tiefe am Ende | PM-Tiefe als Stufe 3 vor vollem BPMN-Editor; Lastprofil ab Stufe 0 |

## 1. Absicht

ProTrack ist ein freies, quelloffenes Projektmanagement-Werkzeug zum Selbsthosten. Es deckt zwei
Arbeitswelten in einem System ab:

- **Entwicklung:** Bug-Tracking, feingranulare technische Tasks, Kanban, Scrum mit Backlog und Sprints.
- **Klassisches Projektmanagement:** GANTT, Abhängigkeiten, Meilensteine, Terminplanung, Soll-Ist,
  Auslastung, Portfolio.

**Warum:** In Jira ist Projektmanagement ein Aufsatz. Terminplanung, Abhängigkeiten und GANTT kommen
über Zusatzprodukte und Plugins und wirken zusammengestückelt. ProTrack behandelt Projektmanagement
als Kernfunktion. Es gibt ein einziges Datenmodell für alle Arbeitspakete. Board, Backlog, Sprint,
GANTT und Roadmap sind Sichten auf dieselben Daten.

**Maßstab:** Ein Projektleiter, der MS Project oder OpenProject kennt, darf ProTrack nicht als
„Jira-Klon mit GANTT-Ansicht" erleben. Deshalb gehören Stundenraster, Ist-Daten, Baselines und ein
tragfähiges Zuweisungsmodell in den Kern.

### 1.1 Ziele

1. Ein gemeinsames Arbeitspaket-Modell für Entwicklung und Projektmanagement.
2. Terminplanung im Kern: Abhängigkeiten, kritischer Pfad, Soll-Ist, Baselines, Meilensteine, Auslastung.
3. Feste und frei definierbare Ticket-Typen mit eigenen Feldern.
4. Workflows je Ticket-Typ nach BPMN 2.0, ausgeführt von einer echten Process Engine.
5. Mehrere Projekte mit getrennten Benutzergruppen, Rollen und Rechten.
6. Erweiterbar durch Plugins, die den Kern nicht destabilisieren können.
7. Betrieb von 1 bis 10 000 Benutzern mit derselben Software.
8. Free und Open Source, ohne „Open Core"-Funktionssperren.

### 1.2 Nicht-Ziele (Version 1.0)

- Kostenrechnung, Budgetierung, Zeiterfassung mit Abrechnung.
- Wiki und Dokumentenmanagement.
- Mandantenfähiges SaaS. Eine Instanz gehört einer Organisation.
- Automatischer Ressourcenabgleich (Leveling) und aufwandsgesteuerte Terminrechnung (effort-driven).
  Das Datenmodell ist dafür vorbereitet, die Rechnung folgt nach 1.0.
- Plugin-Code im Kernprozess (WASM-Hooks). Folgt nach 1.0.
- SAML, SCIM, OpenSearch.
- Native Mobile-Apps.

### 1.3 Anti-Ziele

- Projektmanagement als nachträglicher Aufsatz. GANTT und Board dürfen nie auseinanderlaufende Daten zeigen.
- Plugins mit vollem Zugriff auf Kernprozess oder Benutzersitzung.
- Konfigurationshölle. Wer nur ein Kanban-Board will, sieht kein BPMN und keine Schemata.
- Kleininstallation, die mehr braucht als Anwendung plus Datenbank.
- Stille Änderungen an fremden Projektplänen.

## 2. Lösungsweg

Entschieden (Auftraggeber, 2026-12-01): **eigener Kern als modularer Monolith mit eingebetteter
BPMN-Engine** (Kotlin, Spring Boot, Flowable, PostgreSQL). Verworfen: eigene Workflow-Engine in Go oder
Rust (nur BPMN-Teilmenge, hohes Korrektheitsrisiko) und Aufbau auf OpenProject (kein BPMN, Plugins im
Kernprozess, fremdes Datenmodell). Vergleich siehe Version 1, Abschnitt 2.

In der Experten-Runde zusätzlich geprüft und verworfen: einfache Workflows ohne Engine-Instanz über
einen eigenen Zustandsautomaten auszuführen. Zwei Ausführungspfade hätten zwei Semantiken für
Bedingungen, Rechte und Statuswechsel bedeutet. Es bleibt bei einem Pfad (Abschnitt 5.6).

## 3. Architektur

### 3.1 Stil: modularer Monolith

Eine deploybare Anwendung mit hart getrennten Modulen. Gründe:

- Kleininstallation bleibt ein Prozess plus Datenbank.
- 10 000 Benutzer sind für einen horizontal skalierten Monolithen unkritisch (Abschnitt 11).
- Modulgrenzen werden im Build geprüft (Spring Modulith, ArchUnit).
- Eingebettete Engine und Fachdaten teilen eine Datenbank-Transaktion. Statuswechsel und
  Ticket-Änderung sind atomar.

```mermaid
flowchart TB
  subgraph Client
    SPA[Web-App React/TypeScript]
    PUI[Plugin-UI, eigene Origin, Sandbox-iframe]
  end
  subgraph App[ProTrack-Anwendung, zustandslos]
    API[REST-API + SSE-Invalidierung]
    subgraph Module
      ID[identity]
      PRJ[project]
      WI[workitem]
      WF[workflow / Flowable]
      PLAN[planning]
      AG[agile]
      QRY[query / PQL]
      NOT[notification]
      PLG[plugin-host]
      FILE[attachment]
    end
    BUS[Outbox + Worker]
    CHILD[kurzlebige Kindprozesse: Importer, MIME-Parser]
  end
  DB[(PostgreSQL)]
  OBJ[(Dateiablage: lokal oder S3)]
  EXT[externe Plugins / Integrationen]
  SPA --> API
  PUI -- gebundenes Token --> API
  API --> Module
  Module --> BUS
  Module --> DB
  QRY -- Leseviews --> DB
  FILE --> OBJ
  BUS -- Webhooks --> EXT
  EXT -- REST/OAuth2 --> API
  Module --> CHILD
```

### 3.2 Module und Schreibhoheit

| Modul | Besitzt (einzige Schreibstelle) |
|---|---|
| `identity` | Benutzer, Gruppen, Anmeldung, Tokens |
| `project` | Projekte, Vorlagen, Rollen, Berechtigungsschemata, Sichtbarkeitsstufen |
| `workitem` | Identität, Typ, Inhalt, freie Felder, Hierarchie, Verknüpfungen, Kommentare, Historie |
| `workflow` | Workflow-Definitionen, Prozessinstanzen, **Statusprojektion** (`status_id`), offene Nebenaufgaben |
| `planning` | Termine, Dauer, Abhängigkeiten, Kalender, Zuweisungen, Baselines, Planrevisionen |
| `agile` | Boards, Rang, Sprints, Versionen |
| `query` | PQL, gespeicherte Filter, Suchtabellen; liest nur |
| `notification` | Benachrichtigungen, Abos |
| `plugin-host` | Manifest, Rechte, Webhook-Zustellung, UI-Erweiterungspunkte, Plugin-Daten |
| `attachment` | Dateien |

Regeln:

- Module ändern Daten anderer Module nur über deren veröffentlichte Schnittstelle.
- Domain-Events landen in einer Outbox-Tabelle in derselben Transaktion. Daraus speisen sich Webhooks,
  Benachrichtigungen, Suchtabellen, Planungsaufträge und Echtzeit-Invalidierung.
- **Lesen über Modulgrenzen:** Jedes Modul veröffentlicht versionierte SQL-Leseviews. Nur `query` darf
  sie verbinden. So bleiben Listen, Boards und GANTT eine einzige SQL-Abfrage statt vieler Einzelaufrufe.
- Berechtigungen werden in SQL angewendet, vor Sortierung, Paginierung und Aggregation.
- Operative Ansichten lesen vom Primärsystem. Eine Lese-Replik dient nur Berichten.

### 3.3 Konsistenz und Nebenläufigkeit

- Jede änderbare Ressource trägt eine Revision. Schreibende API-Aufrufe senden `If-Match`. Bei Konflikt
  antwortet der Server mit `412`.
- Wiederholbare Kommandos tragen einen Idempotenzschlüssel.
- Webhooks werden mindestens einmal zugestellt, mit stabiler Zustell-ID, ohne globale Reihenfolgegarantie.
- Feste Sperr-Reihenfolge: zuerst Planungssperre des Projekts, dann Engine- und Ticket-Zeilen. Eine
  Status-Transition nimmt nie eine Planungssperre (Abschnitt 6.2).

### 3.4 Technologie-Stack

| Schicht | Wahl | Begründung |
|---|---|---|
| Sprache/Laufzeit | Kotlin auf aktuellem LTS-JDK | Flowable ist eine Java-Bibliothek |
| Framework | Spring Boot 4, Spring Modulith | Flowable 8 setzt Spring Boot 4 voraus |
| Process Engine | Flowable 8 (Apache 2.0), eingebettet, nur Engine | BPMN 2.0, Instanz-Migration, ausgereift |
| Datenbank | PostgreSQL (einzige unterstützte DB) | JSONB, Volltext, `ltree`, `SKIP LOCKED`, Advisory Locks |
| Schema-Migration | Flyway; Engine-Schema migriert genau ein Prozess beim Start | kein Mischbetrieb ohne Test |
| Frontend | React, TypeScript, Vite, TanStack Query | Ökosystem, bpmn-js und GANTT-Bibliotheken |
| Workflow-Editor | bpmn-js | De-facto-Standard; Lizenzauflage siehe Abschnitt 13 |
| GANTT-Darstellung | SVAR React Gantt (MIT-Kern) hinter eigenem Adapter | Rechnung liegt im Server; Bibliothek austauschbar |
| Echtzeit | Server-Sent Events, nur Invalidierung | kein Rechteproblem im Push-Kanal |
| Suche | PostgreSQL-Volltext | kein Zusatzdienst |
| Cache/Pub-Sub | keiner im Kleinbetrieb; Valkey optional im Cluster | Anti-Ziel Zusatzdienste |
| Hintergrundjobs | Flowable Async Executor + Outbox-Worker auf PostgreSQL | kein Broker |
| Dateiablage | lokales Dateisystem oder S3-kompatibel | Cluster braucht gemeinsame Ablage |
| Beobachtbarkeit | OpenTelemetry, Micrometer, strukturierte Logs | Standard |

Die konkrete Kombination aus Flowable-, Spring-Boot- und JDK-Version wird in Stufe 0 verifiziert.
Flowable-REST, Flowable-IDM und die Flowable-Modeler-Oberfläche werden nicht ausgeliefert.

## 4. Datenmodell

### 4.1 Arbeitspaket (WorkItem) als einzige Einheit

Epic, Story, Bug, Task, Phase, Meilenstein und jeder frei definierte Typ sind dieselbe Entität.

```mermaid
erDiagram
  PROJECT ||--o{ WORK_ITEM : enthält
  WORK_ITEM_TYPE ||--o{ WORK_ITEM : typisiert
  WORK_ITEM_TYPE ||--o{ FIELD_BINDING : hat
  FIELD_DEFINITION ||--o{ FIELD_BINDING : genutzt_in
  WORK_ITEM ||--o{ WORK_ITEM : parent
  WORK_ITEM ||--o{ DEPENDENCY : vorgänger
  WORK_ITEM ||--o{ DEPENDENCY : nachfolger
  WORK_ITEM ||--o{ ACTIVITY : historie
  WORK_ITEM }o--o| SPRINT : geplant_in
  WORK_ITEM ||--o{ ASSIGNMENT : zuweisungen
  RESOURCE ||--o{ ASSIGNMENT : leistet
  CALENDAR ||--o{ PROJECT : gilt_für
  CALENDAR ||--o{ RESOURCE : gilt_für
  PROJECT ||--o{ BASELINE : sichert
  BASELINE ||--o{ BASELINE_ENTRY : enthält
  PROJECT ||--o{ PLAN_REVISION : rechnet
  WORK_ITEM_TYPE ||--o{ WORKFLOW_BINDING : gebunden_über
  PROJECT ||--o{ WORKFLOW_BINDING : gilt_in
  WORKFLOW_DEFINITION ||--o{ WORKFLOW_BINDING : steuert
```

Kernspalten von `work_item`:

- **Identität:** `id` (UUIDv7), `project_id`, `number` (ergibt `PROJ-123`), `type_id`, `revision`.
- **Inhalt:** `title`, `description`, `custom` (JSONB, Schlüssel sind unveränderliche Feld-IDs).
- **Ablauf:** `status_id`, `process_instance_id`, `security_level_id` (alle drei geschützt, Abschnitt 5.2),
  `assignee_id`, `reporter_id`, `priority`.
- **Struktur:** `parent_id`, `path` (`ltree`), `outline_number` (Gliederungsnummer wie „1.3.2"), `rank`.
- **Plan:** `start_at`, `end_at` (Zeitstempel), `duration_min`, `schedule_mode` (auto/manuell),
  `task_type` (feste Dauer/fester Aufwand/feste Einheiten), `effort_driven`, `constraint_type`,
  `constraint_at`, `dates_derived` (aus Sprint abgeleitet).
- **Ist:** `actual_start_at`, `actual_end_at`, `remaining_duration_min`, `percent_done`.
- **Aufwand:** `estimate_min`, `remaining_min`, `story_points`.
- **Agil:** `sprint_id`, `fix_version_id`.

Planungs- und Ist-Felder sind echte Spalten ab Stufe 1. Terminrechnung, GANTT und Soll-Ist brauchen sie
indiziert und typisiert. Hier liegt der Unterschied zu Jira.

**Datenbank-Invarianten:**

- `(project_id, number)` ist eindeutig. Nummern vergibt ein Zähler je Projekt atomar in der Transaktion.
- Eltern und Sprint gehören zum selben Projekt wie das Ticket, außer bei ausdrücklich
  projektübergreifenden Containern (Programm).
- Je Typ existiert genau eine globale Workflow-Bindung (partieller eindeutiger Index für leeres `project_id`).
- Abhängigkeiten sind je Vorgänger-Nachfolger-Paar eindeutig.

### 4.2 Ticket-Typen: fest und frei

Verhalten hängt an **Fähigkeiten**, die ein Typ trägt:

| Fähigkeit | Wirkung |
|---|---|
| `schedulable` | hat Termine, erscheint im GANTT, nimmt an Terminrechnung teil |
| `milestone` | Dauer 0, Rautendarstellung |
| `container` | fasst Kinder zusammen, Termine und Fortschritt rollen hoch |
| `estimable` | Aufwand, Restaufwand, Story Points |
| `sprintable` | kann in Sprint und Backlog |
| `subitem` | existiert nur unter einem Elternteil |

- **Feste Typen:** Epic, Story, Task, Bug, Subtask, Phase, Arbeitspaket, Meilenstein.
- **Freie Typen:** global oder je Projekt, mit Fähigkeiten, Feldern, Icon, Workflow, erlaubten Eltern-Typen.

### 4.3 Freie Felder

- `field_definition`: unveränderliche ID, Schlüssel, Name, Datentyp, Validierung, Optionen.
- `field_binding`: Feld an Typ, mit Pflichtangabe, Standardwert, Position.
- **Schreibmodell:** Werte in `work_item.custom` (JSONB).
- **Suchmodell:** Für Felder, die als „filter- und sortierbar" freigegeben sind, schreibt das System die
  Werte in derselben Transaktion in typisierte Suchtabellen (`field_value_number`, `field_value_date`,
  `field_value_option`, `field_value_user`), jeweils mit gemeinsamem Index über (`field_id`, Wert,
  `work_item_id`). Kein DDL zur Laufzeit, keine Indizes je Feld.
- Textfelder fließen in die Volltext-Spalte des Tickets. Es gibt Wortsuche, keine beliebige Teilstring-Suche.
- Ein Wechsel des Feldtyps ist eine Migration mit Probelauf, kein einfaches Bearbeiten.
- PQL lehnt Filter auf nicht freigegebenen Feldern mit klarer Meldung ab.
- **Berechnete Felder** nutzen eine kleine Formelsprache (Arithmetik, Datumsdifferenz, Aggregate über
  Kinder), die Parser und Ausdrucksmodell mit PQL teilt.

### 4.4 Historie

`activity` ist ein reines Anfüge-Protokoll: wer, wann, welches Feld, alter und neuer Wert, Auslöser
(Benutzer, System, Plugin, Workflow). Hauptzugriff ist die Historie je Ticket über einen Index auf
(`work_item_id`, `created_at`). Berichte lesen aus täglich verdichteten Tabellen.

Die Historie gehört ProTrack. Flowable läuft mit History-Level `none`. Ob die Tabelle in Stufe L
partitioniert oder ausgelagert wird, entscheidet der Lasttest am Zielvolumen zusammen mit einer
Aufbewahrungsregel. Das ist eine Messfrage, keine Vorabfestlegung.

## 5. Workflows nach BPMN

### 5.1 Grundprinzip

Jedes Paar aus Projekt und Ticket-Typ ist an eine Workflow-Definition gebunden. Eine Workflow-Definition
ist ein BPMN-2.0-Prozess, in Flowable deployt. Beim Anlegen eines Tickets startet eine Prozessinstanz.

- Ein **Status** ist ein User Task mit Attribut `protrack:status`. Seine Activity-ID lautet immer
  `status_{schlüssel}` und bleibt über alle Versionen gleich. Das ist Voraussetzung für Migration.
- Ein **End-Status** ist ein End-Event mit `protrack:status`. Die Instanz endet dort.
- Eine **Transition** ist das Abschließen des Status-Tasks mit einem benannten Ergebnis. Ein exklusives
  Gateway wählt den Pfad. Jede Transition hat Schlüssel, Namen und Ziel-Status.
- **Erlaubte nächste Status** sind nur die direkt folgenden: Status-Elemente, die ohne Durchlaufen eines
  anderen Status erreichbar sind. Die statische Analyse läuft je Definitionsversion einmal.
- **Bedingungen** (Rolle, Feldwerte) filtern diese Liste zur Laufzeit je Benutzer und Ticket.
- **Drag & Drop auf dem Board** löst die Transition zum Ziel-Status aus. Führen mehrere Transitionen zum
  selben Status, fragt das Board nach. Gibt es keine, lehnt es den Zug ab.
- Jeder Status gehört zu einer **Statuskategorie** (offen, in Arbeit, erledigt). Berichte und Rollup
  rechnen mit Kategorien.

### 5.2 Status-Invariante und StatusProjector

Die wichtigste Regel des Workflow-Moduls: **`status_id` am Ticket und Position des Tokens in der Engine
sind immer gleich.**

- Einzige Schreibstelle für `status_id` ist der `StatusProjector`. Er läuft in derselben Transaktion wie
  der Token-Wechsel.
- Der Hauptpfad ist vollständig synchron. Asynchrone Fortsetzungen sind dort verboten. Das Deployment prüft das.
- Jeder Auslöser läuft durch den Projector: Benutzer-Transition, Timer, Administrator-Eingriff, Migration.
  Timer handeln als System-Principal mit ausdrücklich erteilten Rechten.
- **Geschützte Felder:** `status_id`, `process_instance_id`, `security_level_id`, `project_id`, `type_id`.
  Workflow-Aktionen, Plugins, PQL-Massenänderungen und Formeln dürfen sie nicht schreiben.
- **Abgleich:** Ein periodischer Job vergleicht `status_id` mit der aktiven Execution. Abweichungen werden
  als Vorfall gemeldet und nie still korrigiert.
- **Offene Nebenaufgaben** (zum Beispiel parallele Freigaben) schreibt das Workflow-Modul in eine eigene
  Projektionstabelle. Board und Ticket lesen diese Tabelle, nicht die Engine.

### 5.3 Zwei Stufen der Bedienung

| Stufe | Für wen | Oberfläche | Erzeugt |
|---|---|---|---|
| Einfach | Projekt-Admins | Status-Editor: Status und Übergänge als Liste oder einfaches Diagramm | nur User Tasks, exklusive Gateways, End-Events; nie Rohausdrücke |
| Voll | Prozessverantwortliche | bpmn-js-Modeler mit ProTrack-Eigenschaftenpanel | ProTrack-Profil (5.4) |

Beide Stufen erzeugen dasselbe Artefakt und laufen auf demselben Ausführungspfad. Der einfache Editor
prüft vor dem Speichern, dass von jedem Status ein End-Status erreichbar ist, und warnt bei Sackgassen.
Vorlagen: „Einfach", „Software" (mit Review), „Bug" (mit Triage), „Freigabe" (mit Genehmigung).

### 5.4 ProTrack-Profil für Version 1.0

**Erlaubt:**

- User Tasks (Status und Nebenaufgaben), exklusive und parallele Gateways.
- Service Tasks als Aktionen aus einem Katalog: Feld setzen, zuweisen, benachrichtigen, Unter-Ticket
  anlegen, Webhook auslösen, Aktion eines externen Plugins.
- Unterbrechende Boundary Events (Timer, Fehler) an Status-Tasks. Sie gelten als Transition und laufen
  durch den Projector.
- Timer-Events im vollen Editor, mit Kontingent je Projekt.
- **Workflow-Bausteine:** wiederverwendbare Fragmente, zum Beispiel „Zwei-Personen-Freigabe". Das
  Deployment setzt den Baustein in das Modell ein. Es entstehen keine Kindinstanzen. Das deckt den
  Bedarf nach gemeinsamen Freigabe-Abläufen ohne Call Activities.

**Strukturregeln, vom Deployment geprüft:**

- Genau ein Token auf dem Hauptpfad. Status-Tasks liegen nie in parallelen Abschnitten.
- Nebenzweige enden oder laufen im zugehörigen Join zusammen. Sie verschieben den Haupt-Token nicht.
- Ein verletzendes Modell wird mit Hinweis auf das betroffene Element abgelehnt.

**Nicht in 1.0:** Call Activities, Signal- und Message-Events, Event-Subprozesse, nicht unterbrechende
Boundary Events, Inclusive-, Event-based- und Complex-Gateways, Multi-Instance, Transaktion,
Kompensation, Ad-hoc-Subprozesse, Script Tasks. Diese Elemente machen Invariante, Migration und Last
nicht beweisbar. Sie können nach 1.0 einzeln freigegeben werden, jeweils mit Regel und Test.

### 5.5 Ausdrücke

Flowable wertet Bedingungen als Ausdrücke aus und kann dabei Anwendungsobjekte auflösen. Wer deployen
darf, könnte sonst Code im Kernprozess ausführen. Deshalb:

- ProTrack ersetzt den Expression-Manager der Engine.
- Das Deployment zerlegt jeden Ausdruck in einen Syntaxbaum und lehnt alles ab, was nicht aus
  Feldvergleich, Rollenprüfung, Datumsfunktion und Literal besteht.
- Bedingungen lesen Ticket-Felder über eine nur lesende Fassade. Ticket-Daten werden nicht als
  Prozessvariablen kopiert.

### 5.6 Last und Zeilenbudget

Ein Ausführungspfad für alle Workflows. Damit das bei Millionen Tickets trägt, gilt ein hartes Budget:

- Je offenem Ticket höchstens eine Execution und ein Task auf dem Hauptpfad. Keine Identity-Links.
  Keine Prozessvariablen für Ticket-Daten.
- End-Status beendet die Instanz. Erledigte Tickets belasten die Engine nicht.
- **SLA und Fristen der einfachen Stufe** prüft ein Scanner über die Ticket-Tabelle, kein Timer je Ticket.
- Engine-Timer nur im vollen Editor, mit Kontingent je Projekt.
- **Aufbewahrung:** Beendete Jobs werden gelöscht. Deployments ohne laufende Instanz werden nach einer
  Frist entfernt. Serialisierte Objekte als Prozessvariable sind verboten.
- **Wiedereröffnen:** Eine neue Instanz startet direkt am Ziel-Status, Start-Aktionen sind dabei
  unterdrückt, die alte Instanz-ID steht in der Historie. Alles in einer Transaktion. Die genaue
  Engine-API klärt Stufe 0.
- **Lasttest-Gate:** 1 Mio. offene Tickets und 1 Mio. Jobs. Scheitert das Budget dort, ist ein eigener
  Zustandsautomat für einfache Workflows die dokumentierte Ausweichlösung, als gemessene Ausnahme.

### 5.7 Transaktionen und Fehler

- Eingebaute Aktionen (Feld setzen, zuweisen, Unter-Ticket anlegen) laufen synchron in der Transaktion
  der Transition.
- Webhooks und Aktionen externer Plugins laufen asynchron nach dem Commit, mit Wiederholungen. Der
  Statuswechsel wartet nicht auf sie.
- Die Terminrechnung läuft nie in der Transaktion einer Transition (Abschnitt 6.2).
- Schlägt ein Job endgültig fehl, erscheint ein Vorfall am Ticket und in der Admin-Übersicht.

### 5.8 Versionierung und Migration

- Jede Änderung erzeugt eine neue Definitionsversion. **Speichern gilt nur für neue Tickets.**
- Der Editor bietet danach „auf N offene Tickets anwenden". Das startet einen **Migrationsauftrag**:
  1. Probelauf mit Ergebnis je Ticket.
  2. Blocker-Liste: Ticket steht nicht auf einem Status-Task, hat aktive Jobs, oder sein Status fehlt
     in der neuen Version.
  3. Ausführung in Stapeln, Fehler bleiben auf das einzelne Ticket begrenzt.
  4. Tickets mit Blocker bleiben auf der alten Version und bleiben sichtbar gelistet.
- Für einfache Workflows ist das fast immer ohne Blocker möglich, weil dort nur Status-Tasks existieren.
  Der Nutzer erlebt es als einen bestätigten Klick.
- Entfernt eine Änderung einen belegten Status, verlangt der Editor einen Ersatz-Status.
- Der Minimalauftrag (einfache Workflows) gehört in Stufe 1, das volle Werkzeug mit Zuordnung
  beliebiger Aktivitäten in Stufe 4.

### 5.9 Incident-Betrieb (ab Stufe 1)

Admin-Oberfläche für Workflows: fehlgeschlagene Jobs wiederholen, Ticket auf einen Status setzen
(durch den Projector), Instanz abbrechen und neu starten, Abgleich-Befunde ansehen. Ohne diese
Werkzeuge würden Betreiber direkt in die Datenbank schreiben.

## 6. Planung und GANTT

### 6.1 Terminmodell

- **Einheit:** Dauer, Versatz und Aufwand intern in Minuten als Ganzzahl. Termine als Zeitstempel.
  Anzeige standardmäßig in Tagen, umschaltbar auf Stunden. Ein späterer Wechsel der Einheit wäre eine
  Umdeutung jeder gespeicherten Dauer und Baseline, deshalb gilt das Raster von Beginn an.
- **Kalender:** Arbeitszeitfenster je Wochentag, Feiertage, Ausnahmen. Kalender je Instanz, Projekt und
  Person. Jedes Projekt hat genau eine Zeitzone. Persönliche Zeitzonen gibt es in 1.0 nicht.
- **Abhängigkeiten:** Ende-Anfang, Anfang-Anfang, Ende-Ende, Anfang-Ende, mit Versatz. Der Versatz
  rechnet im Kalender des Nachfolgers.
- **Verfahren:** Critical Path Method mit Vorwärts- und Rückwärtsrechnung über das gesamte
  zusammenhängende Netz. Bezugspunkt der Rückwärtsrechnung ist das Projektende (spätestes frühes Ende)
  oder ein gesetzter Projekt-Endtermin.
- **Planungsmodus:** automatisch oder manuell (Termin fest, System warnt bei Konflikt).
- **Einschränkungen:** so früh wie möglich, nicht früher als, muss beginnen am, muss enden am.
  Widerspricht eine feste Einschränkung dem Netz, gewinnt die Einschränkung und das Arbeitspaket zeigt
  negativen Puffer.
- **Container:** Start, Ende, Fortschritt und Aufwand ergeben sich aus den Kindern.
- **Gliederungsnummer:** `outline_number` je Hierarchie, angezeigt neben dem Ticket-Schlüssel.
  Projektleiter sprechen von „AP 1.3.2".
- **Rechenmodus in 1.0:** „feste Dauer". `task_type` und `effort_driven` stehen im Datenmodell und im
  MS-Project-Austausch, wirken aber noch nicht auf die Rechnung. Die Oberfläche sagt das ausdrücklich.

### 6.2 Wann gerechnet wird

| Auslöser | Verhalten |
|---|---|
| Direkte Planungsänderung (Balken ziehen, Dauer ändern, Abhängigkeit setzen, Hierarchie ändern) | synchron in der Transaktion, nur innerhalb des Projekts, bis zu einer gemessenen Größengrenze |
| Netz größer als die Grenze | Änderung wird gespeichert, Rechnung läuft als Auftrag |
| Indirekter Auslöser (Statuswechsel, Fortschritt, Restaufwand, Timer, Plugin) | immer als Auftrag über die Outbox |

- Die Planungssperre des Projekts (Advisory Lock) wird **vor dem Lesen** des Netzes genommen. Erst dann
  folgen Zyklusprüfung und Rechnung. So können zwei gleichzeitig angelegte Abhängigkeiten keinen Zyklus bilden.
- Abhängigkeiten, Hierarchie und Kalender ändern sich nur unter dieser Sperre.
- Jede Rechnung veröffentlicht eine **Planrevision**. Board, GANTT und Liste zeigen dieselbe Revision.
  Läuft ein Auftrag, zeigen die Ansichten „Neuberechnung ausstehend".
- Ein asynchrones Ergebnis wird nur übernommen, wenn die Eingaberevision noch aktuell ist. Sonst rechnet
  der Auftrag neu.
- Die Größengrenze (Transaktionsdauer, geänderte Zeilen) wird in Stufe 0 gemessen, nicht geschätzt.
- Der Server ist die einzige Wahrheit. Der Client zeigt eine optimistische Vorschau.

### 6.3 Projektübergreifende Abhängigkeiten: lose Kopplung

- Ein Vorgänger aus Projekt A wirkt in Projekt B als **externer Termin**. Er nimmt nicht am Netz von B teil.
- Ändert sich der Termin in A, schreibt das System nichts in den Plan von B. Es erzeugt in B eine
  **ausstehende Auswirkung** mit Vorschau: welche Arbeitspakete sich wie verschieben würden, und ob eine
  Baseline verletzt wird.
- Der Planer von B übernimmt oder lehnt ab. Die Auswirkung steht im Änderungsprotokoll von B und
  benachrichtigt die Projektleitung.
- Ein Projekt kann „automatisch übernehmen" einschalten. Standard ist manuelle Übernahme.
- Folge: keine Sperren über mehrere Projekte, keine Änderung ohne Planungsrecht, kein stiller
  Baseline-Verstoß.

### 6.4 Sichtbarkeit und Terminbeziehungen

- **Eltern-Kind mit Rollup:** Ein Kind fließt nur in den Rollup ein, wenn es dieselbe wirksame Leseregel
  wie der Container hat. Sonst ist es am Container als „nicht im Rollup" markiert. So verrät ein
  Summenbalken nichts über verborgene Kinder.
- **Abhängigkeit über eine Sichtbarkeitsgrenze:** erlaubt, mit eigenem Recht zum Anlegen. Wer das fremde
  Arbeitspaket nicht lesen darf, sieht eine anonyme externe Abhängigkeit mit Termin, ohne Inhalt. Die
  Kopplung ist lose wie in 6.3.
- Ändert sich die Leseregel eines Tickets, prüft das System seine Beziehungen erneut.

### 6.5 Brücke zwischen Entwicklung und Projektmanagement

- Stories, Tasks und Bugs hängen als Kinder an einem Arbeitspaket oder Epic.
- Fortschritt rollt nach oben. Regel je Container: nach Anzahl, nach Aufwand oder nach Story Points.
- **Abgeleitete Termine:** Ein sprintfähiges Ticket ohne eigene Termine erhält Start und Ende seines
  Sprints. Diese Termine sind als abgeleitet markiert, fließen in den Rollup des Containers ein und
  werden nicht von Vorgängern verschoben. Der Epic-Balken deckt damit immer seine Sprints ab.
- **Ist-Daten aus dem Workflow:** Wechsel in die Kategorie „in Arbeit" setzt `actual_start_at`, Wechsel
  nach „erledigt" setzt `actual_end_at`. Beides ist überschreibbar.
- Verschiebt sich ein Arbeitspaket über seinen Meilenstein, sieht es das Entwicklungsteam am Ticket und
  die Projektleitung im GANTT.

### 6.6 Soll-Ist, Baselines, Ressourcen, Portfolio

- **Baselines:** Eine Baseline sichert je Arbeitspaket Start, Ende, Dauer und Aufwand. Mehrere Baselines
  je Projekt mit Namen und Zeitpunkt. „Neue Baseline setzen" ist eine protokollierte Aktion mit eigenem
  Recht. GANTT und Tabelle zeigen Abweichung je Arbeitspaket und im Rollup.
- **Zuweisungen:** `assignment` verbindet Arbeitspaket und Ressource mit Einheiten in Prozent.
  Ressourcen sind Personen, Teams oder Sachmittel.
- **Kalender der Person:** Hat ein Arbeitspaket genau eine zugewiesene Person, rechnet es mit der
  Schnittmenge aus Projekt- und Personenkalender. Urlaub verschiebt dann das Ende und damit den
  kritischen Pfad. Bei mehreren Zuweisungen gilt der Projektkalender und Abwesenheiten erzeugen eine
  Warnung. Je Projekt abschaltbar.
- **Auslastung:** Histogramm je Ressource und Woche über alle Projekte, Markierung von Überlast. Die
  Ansicht nennt ihre Grenze: Sie zeigt Überlast, löst sie nicht auf.
- **Portfolio:** Programme bündeln Projekte. Roadmap mit Phasen und Meilensteinen. Kennzahlen:
  Termintreue, Meilenstein-Trend, Abweichung zur Baseline je Projekt.
- **Austausch:** MS-Project-XML über MPXJ, CSV mit Rundlauf (Export, Bearbeiten, Wiedereinlesen).

### 6.7 Bedienung des GANTT

- Balken ziehen, Dauer ändern, Abhängigkeit zeichnen, Einrücken und Ausrücken, Bearbeiten in der Tabelle.
- **Rückgängig** für Planungsaktionen innerhalb der Sitzung.
- Vollständige Tastaturbedienung der Tabelle. Der Zeitstrahl hat eine gleichwertige Tabellenansicht für
  Screenreader.
- **Akzeptanzkriterium Stufe 2:** Eine Projektleitung ohne Vorerfahrung mit ProTrack plant ein Netz mit
  20 Arbeitspaketen, Abhängigkeiten und zwei Meilensteinen in unter 15 Minuten. Geprüft mit Testpersonen.

### 6.8 Ansichten auf dieselben Daten

| Ansicht | Zeigt | Bearbeitet |
|---|---|---|
| Liste/Tabelle | beliebige Abfrage, Spalten frei | Felder in der Zeile |
| Board | Spalten = Status oder Statusgruppen | Status, Rang, Zuweisung |
| Backlog | Rangfolge, Sprints | Rang, Sprint, Schätzung |
| GANTT | Baum, Balken, Abhängigkeiten, Baseline, kritischer Pfad | Termine, Dauer, Abhängigkeiten, Hierarchie |
| Roadmap/Portfolio | Epics, Phasen, Meilensteine über Projekte | Termine auf oberer Ebene |
| Kalender | Fälligkeiten, Sprints, Meilensteine | Termine |
| Auslastung | Ressourcen × Zeit | Zuweisungen |

Jede Ansicht ist eine gespeicherte Abfrage plus Darstellungskonfiguration. Der Server sendet per SSE nur
„Ansicht veraltet". Der Client lädt mit seinen Rechten nach. Nach Verbindungsabbruch lädt er vollständig neu.

## 7. Agile Funktionen

- **Boards:** gespeicherte Abfrage, Spalten mit Status-Zuordnung, Swimlanes, WIP-Limits, Kartenlayout.
- **Rangfolge:** LexoRank-Schlüssel. Der Rang gilt je Projekt. Verschiebungen prüfen die Revision der
  Liste. Ein Hintergrundjob verteilt zu lang gewordene Schlüssel unter derselben Revision neu.
- **Scrum:** Backlog, Sprint-Planung, Sprint-Ziel, Abschluss mit Übertrag.
- **Berichte:** Burndown, Burnup, Velocity, Cumulative Flow, Durchlauf- und Zykluszeit.
- **Versionen/Releases:** Zielversion je Ticket, Release-Übersicht.

## 8. Abfragesprache PQL

```
project = WEB AND type in (Bug, Story) AND status.category != done
  AND assignee = currentUser() AND due < endOfWeek() ORDER BY rank
```

- Parser erzeugt einen Syntaxbaum, ein Übersetzer parametrisiertes SQL über die Leseviews (3.2).
- Rechte sind immer Teil der Abfrage, vor Sortierung, Paginierung und Aggregation.
- **Limits:** Ergebnismenge, Ausdruckstiefe und Laufzeit sind begrenzt. Überschreitung liefert eine
  klare Fehlermeldung statt einer langsamen Antwort.
- Keyset-Paginierung.
- Grundlage für Boards, GANTT-Filter, Dashboards, Abos und API. Daneben ein Filter-Baukasten.

## 9. Benutzer, Gruppen, Rechte

- **Anmeldung:** lokale Konten, OpenID Connect, LDAP. Zwei-Faktor über TOTP und WebAuthn.
- **Modell:** Benutzer → Gruppen → Projektrollen → Berechtigungen. Schemata sind wiederverwendbar.
- **Granularität:** Projekt, Ticket-Typ, Aktion (ansehen, anlegen, bearbeiten, Transition, planen,
  Baseline setzen, Abhängigkeit über Sichtbarkeitsgrenze anlegen, Workflow deployen, Migration starten,
  Plugin freigeben, verwalten).
- **Sichtbarkeitsstufen je Ticket** ab Stufe 1 im Datenmodell und in jeder Abfrage.
- **Deploy-Rolle:** Workflow deployen, Migration starten und Plugin freigeben sind eigene Rechte, nicht
  Teil der Projektverwaltung. Optional Vier-Augen-Freigabe ab einer einstellbaren Zahl betroffener
  Tickets. Standard aus, da Kleininstallationen oft nur einen Administrator haben.
- **Projektprofile:**

| Profil | Aktive Bereiche | Standard-Typen |
|---|---|---|
| Software | Board, Backlog, Sprints, Releases | Epic, Story, Task, Bug, Subtask |
| Klassisches Projekt | GANTT, Meilensteine, Baselines, Auslastung | Phase, Arbeitspaket, Meilenstein |
| Hybrid | alles | alle |
| Einfach | Board, Liste | Task |

- **Durchsetzung:** zentral im Server, in SQL. Die Oberfläche blendet nur aus.

## 10. Schnittstellen und Plugins

### 10.1 API

- REST mit OpenAPI. Die Weboberfläche nutzt ausschließlich diese API.
- Sitzung für die Oberfläche, persönliche Tokens und OAuth2 für Integrationen.
- `If-Match` und Idempotenzschlüssel wie in 3.3.
- Webhooks mit Signatur, Zustell-ID, Wiederholung, Zustellprotokoll. Geheimnisse sind rotierbar.
- `/api/v1`, abwärtskompatibel innerhalb einer Hauptversion.

### 10.2 Plugin-Modell

Grundsatz: Kein fremder Code läuft im Kernprozess oder in der Sitzung des Benutzers.

| Stufe | Läuft wo | Geeignet für | Isolation | In 1.0 |
|---|---|---|---|---|
| 1. Integration | eigener Dienst außerhalb | Chat, CI, Synchronisation, Workflow-Aktionen | Netzwerkgrenze, OAuth2-Scopes | ja |
| 2. UI-Erweiterung | Browser, Sandbox-iframe | Panels, Widgets, Feld-Darstellung, Projektseiten | eigene Origin, gebundenes Token | ja |
| 3. Server-Hook | WASM im Kernprozess | Validierung, berechnete Felder | Speicher-, Zeit-, Fuel-Limit | nein, Ausblick |

**Manifest:** Name, Version, benötigte API-Version, angeforderte Rechte, Erweiterungspunkte,
Webhook-Abos, eigene Typen und Felder. Der Administrator bestätigt die Rechte vor der Installation.

**Rechteprüfung:** Jeder Aufruf eines Plugins wird gegen die Schnittmenge aus Plugin-Rechten und Rechten
des handelnden Benutzers geprüft. Ein Plugin kann nie mehr als der Benutzer, in dessen Namen es handelt.
Zeitgesteuerte Aufrufe laufen als System-Principal ohne Schreibrecht auf Sichtbarkeitsstufe,
Mitgliedschaften und Geheimnisse.

**Updates:** Verlangt eine neue Version zusätzliche Rechte, bleibt sie inaktiv, bis der Administrator
die Differenz bestätigt.

**Signatur:** Plugin-Pakete müssen signiert sein. Unsignierte Pakete nur über einen ausdrücklichen
Schalter, der standardmäßig aus ist.

**UI-Sandbox:**

- Plugin-Oberflächen werden von einer eigenen Origin ausgeliefert, nie von der Anwendungs-Origin.
- `sandbox="allow-scripts"`, ohne `allow-same-origin`, ohne Cookies.
- Zugriff auf die API nur mit kurzlebigem Token, gebunden an genau das angezeigte Ticket oder Projekt.
- Nachrichtenbrücke mit festem, versioniertem Schema. Die Sitzung des Benutzers gelangt nie in die Brücke.

**Erweiterungspunkte Oberfläche:** Ticket-Seitenleiste, Ticket-Reiter, Projekt-Navigation,
Dashboard-Widget, Board-Karten-Zusatz, Feld-Editor, Admin-Seite, Aktionsmenü.

**Erweiterungspunkte Server (Stufe 1):** Workflow-Aktion (asynchron, im Editor als Service Task
wählbar), Reaktion auf Events, eigene Typen und Felder.

**Plugin-Daten:** Schlüssel-Wert-Speicher je Plugin mit Obergrenze, Eigenschaften an Tickets und
Projekten in eigenem Namensraum. Kein Datenbankzugriff. Geheimnisse gehören in den Geheimnisspeicher
des Plugins, nicht an Tickets.

**Deinstallation:** entfernt Webhook-Abos und Erweiterungspunkte, stoppt offene Aktionen mit Vorfall,
und fragt, ob Plugin-Daten und eigene Felder bleiben oder gelöscht werden.

**Verteilung:** Plugin-Verzeichnis als öffentliches Git-Repository mit Index. Installation per URL oder Datei.

**Ausblick Stufe 3 (nach 1.0):** WASM-Hooks ohne natives JNI im Kern. Host-Funktionen ohne I/O. Ein
Hook liefert nur einen Änderungsvorschlag, den der Kern nach Rückkehr prüft und anwendet. Überschreitet
ein Validierungs-Hook sein Zeitlimit, bricht der Vorgang ab. Feste Obergrenze paralleler Hooks.

### 10.3 Mitgelieferte Integrationen

Version 1 nannte sie Plugins im Anwendungsprozess. Das war unsauber. Neue Festlegung:

| Funktion | Läuft als | Grund |
|---|---|---|
| Git-Anbindung (GitHub, GitLab, Gitea) | Modul im Prozess | signierte JSON-Webhooks mit Größengrenze sind gewöhnliche Eingabe |
| E-Mail-Eingang | Abruf im Prozess, MIME-Parsing im Kindprozess, stapelweise | unauthentifizierte, komplexe Formate |
| Jira-Import, MS-Project-Austausch, CSV-Import | kurzlebiger Kindprozess mit Speicher- und Zeitlimit | fremde Dateiformate |

Kindprozesse startet die Anwendung bei Bedarf aus demselben Image. Es gibt keinen zusätzlichen
Dauerdienst. Das Anti-Ziel „Anwendung plus Datenbank" bleibt erfüllt.

Den Nachweis, dass die Plugin-Schnittstelle trägt, liefert ein **Referenz-Plugin** der Stufe 1 und 2 im
Projekt-Repository (zum Beispiel Chat-Benachrichtigung mit Ticket-Panel). Es läuft in der CI gegen
jede Version.

## 11. Betrieb und Skalierung

### 11.1 Größenstufen

| Stufe | Benutzer | Aufbau | Richtwert |
|---|---|---|---|
| S | 1–50 | Docker Compose: Anwendung + PostgreSQL | 2 vCPU, 4 GB RAM gesamt |
| M | 50–1 000 | wie S, dazu Reverse Proxy, Backup, Monitoring | 4 vCPU, 8–16 GB RAM |
| L | 1 000–10 000 | 2–4 Anwendungsknoten, PostgreSQL mit Replik, S3-Ablage, Valkey; Helm-Chart | je Knoten 4 vCPU, 8 GB; DB 8+ vCPU, 32+ GB |

Die Richtwerte sind Schätzungen. Verbindlich werden sie erst durch das Lastprofil.

### 11.2 Lastprofil ab Stufe 0

Nutzerzahl und Hardware belegen keine Tragfähigkeit. Stufe 0 legt ein reproduzierbares Lastprofil fest
und jede Stufe misst dagegen:

- Datenbestand der Stufe L: Größenordnung 5 bis 10 Mio. Tickets, 0,5 bis 2 Mio. davon offen.
- Ein „heißes" Projekt mit vielen gleichzeitigen Bearbeitern und großem Abhängigkeitsnetz.
- Timer- und Scanner-Spitze, 1 Mio. offene Prozessinstanzen.
- Mehrere tausend parallele SSE-Verbindungen.
- **Budgets:** p95 und p99 je Kernoperation, Sperrwartezeit, Rückstand der Outbox und der Engine-Jobs.
  Konkrete Zahlen setzt Stufe 0 nach der ersten Messung. Sie sind danach Freigabekriterium jeder Stufe.

### 11.3 Cluster

- Anwendungsknoten halten keinen Zustand. Sitzungen in Datenbank oder Valkey.
- Invalidierungen zwischen Knoten über PostgreSQL `LISTEN/NOTIFY` oder Valkey. Geht eine Nachricht
  verloren, lädt der Client beim nächsten Kontakt neu. Korrektheit hängt nicht am Push-Kanal.
- Async Executor und Outbox-Worker sind über Datenbank-Sperren cluster-sicher. Worker reservieren
  Aufträge befristet.
- Rollierende Updates. Schema-Änderungen abwärtskompatibel über eine Version. Engine-Upgrade: ein
  Prozess migriert das Engine-Schema; Mischbetrieb zweier Engine-Versionen nur nach bestandenem
  Kompatibilitätstest, sonst dokumentiertes Wartungsfenster.

### 11.4 Sicherung und Wiederanlauf

- Ziel für Stufe L: RPO höchstens 5 Minuten, RTO höchstens 1 Stunde. Stufe S: tägliche Sicherung als
  Standard. Die Werte sind Vorschläge und je Installation einstellbar.
- Datenbank und Dateiablage werden auf einen gemeinsamen Wiederherstellungspunkt gebracht. Verwaiste
  Dateien räumt ein Job auf, fehlende Dateien meldet er.
- Die Wiederherstellung inklusive Engine-Jobs wird vor jedem Hauptrelease geprobt und ist dokumentiert.

### 11.5 Betrieb

Ein Container-Image, Compose-Datei, Helm-Chart. Konfiguration über Umgebungsvariablen. Erststart mit
Einrichtungsassistent. Metriken, Traces, Health-Endpunkte, Admin-Seite mit Systemzustand, Vorfällen und
Auftragsrückstand.

## 12. Sicherheit und Datenschutz

- Rechteprüfung serverseitig in SQL.
- Rich Text wird serverseitig bereinigt. Strenge Content Security Policy.
- Workflows: eigener Expression-Manager, geschützte Felder, keine Skripte (Abschnitt 5).
- Plugins: Abschnitt 10.2.
- Fremde Dateiformate nur im Kindprozess (Abschnitt 10.3).
- Geheimnisse verschlüsselt in der Datenbank, rotierbar.
- Ratenbegrenzung an API, Anmeldung und je Plugin. Audit-Log für administrative Aktionen.
- DSGVO: Auskunft und Export je Benutzer, Löschung mit Pseudonymisierung in der Historie.
- Prüfung der Abhängigkeiten auf Schwachstellen, SBOM je Release.

## 13. Lizenz

**Entschieden (Auftraggeber, 2026-12-01):** Kern unter **AGPL-3.0**. Plugin-SDK, API-Beschreibung und
Manifest-Schema unter **Apache-2.0**, damit Plugins jede Lizenz tragen dürfen.

**Zu prüfen in Stufe 0:**

- **bpmn-js:** MIT-ähnliche Lizenz mit Auflage, dass das bpmn.io-Wasserzeichen im Editor sichtbar
  bleibt. Die Vereinbarkeit mit AGPL-3.0 braucht eine juristische Prüfung. Ausweichweg: Editor auf
  diagram-js (MIT) selbst bauen.
- Flowable und Spring (Apache-2.0), SVAR React Gantt (MIT-Kern), MPXJ (LGPL) sind vereinbar.
  Lizenzstand jeder Bibliothek beim Einbau erneut prüfen.

## 14. Qualität

- Testgetriebene Entwicklung. Unit, Modul-Integration mit echter PostgreSQL, Ende-zu-Ende mit Playwright.
- Modulgrenzen und Leseviews im Build geprüft.
- **Terminrechnung:** Property-basierte Tests (keine Zyklen, Vorgänger vor Nachfolger, Idempotenz),
  Vergleichstests gegen aus MS Project exportierte Referenzpläne.
- **Workflow:** Pfadtests je Vorlage, Testfälle für jede Regel des Profils, Tests der Status-Invariante
  unter Nebenläufigkeit (Timer gegen Transition gegen Migration, zwei Knoten).
- **Sicherheit:** Testfälle je abgelehnter Ausdrucksform, Sandbox-Tests der Plugin-UI.
- Lasttests gegen das Lastprofil als Freigabekriterium jeder Stufe.
- Architektur-Dokumentation nach arc42, Entscheidungen als ADRs.
- Deutsch und Englisch von Beginn an, WCAG 2.1 AA.

## 15. Umsetzungsstufen

| Stufe | Inhalt | Ergebnis |
|---|---|---|
| 0 Nachweise | Lastprofil und Messaufbau. Spikes: (a) Status-Invariante mit Projector, gemeinsamer Rollback von Engine, Ticket und Outbox, Rennen zwischen Timer, Transition und Migration auf zwei Knoten, Zeilenbudget bei 1 Mio. offenen Tickets, Wiedereröffnen; (b) Terminrechnung: Transaktionsdauer und Sperrwartezeit nach Netzgröße, auch teilweise verbundene Netze; (c) GANTT-Darstellung mit 5 000 Arbeitspaketen; (d) eigener Expression-Manager; (e) Versionskombination Flowable/Spring/JDK; (f) Lizenzprüfung bpmn-js | Risiken bestätigt oder Konzept angepasst; Budgets gesetzt |
| 1 Kern | identity (lokale Konten), project, workitem mit Typen, freien Feldern, Sichtbarkeitsstufen, Plan- und Ist-Spalten; Workflows auf Flowable mit Vorlagen, einfachem Editor, Migrations-Minimalauftrag, Incident-Betrieb und Abgleich; Kanban-Board, Liste, PQL-Grundumfang, REST-API, einfache Benachrichtigungen, CSV-Import | benutzbarer Tracker |
| 2 Planung | Kalender, Abhängigkeiten, Terminrechnung mit Planrevisionen, GANTT mit Bedienung und Rückgängig, Meilensteine, Rollup, Gliederungsnummer, abgeleitete Sprint-Termine; Backlog, Sprints, Versionen, agile Berichte; Kalenderansicht; Akzeptanztest Bedienbarkeit | Leitidee erfüllt: eine Datenbasis, zwei Welten |
| 3 PM-Tiefe | Soll-Ist, mehrere Baselines, Zuweisungen mit Einheiten, Personenkalender, Auslastung, lose projektübergreifende Kopplung, Portfolio-Roadmap mit Kennzahlen, MS-Project-Austausch, Leitfaden Parallellauf | Werkzeug für Projektleitung und PMO |
| 4 Workflow voll | BPMN-Editor im ProTrack-Profil, Timer mit Kontingent, Aktionskatalog, Workflow-Bausteine, volles Migrationswerkzeug; berechnete Felder; Abos und Regeln; Dashboards | BPMN-Anforderung erfüllt |
| 5 Plugins | Plugin-Stufe 1 und 2, Manifest, Signatur, Verzeichnis, Referenz-Plugin; Git-Anbindung, E-Mail-Eingang, Jira-Import | erweiterbar |
| 6 Großbetrieb | Cluster, OIDC/LDAP, Zwei-Faktor, Helm, DSGVO-Funktionen, Wiederherstellungsprobe, Lastfreigabe Stufe L | **Version 1.0** |

Die Stufen 1 bis 5 erscheinen als Vorabversionen 0.x. Jede Stufe liefert ein benutzbares Produkt und
besteht die Budgets des Lastprofils.

**Parallellauf (Stufe 3):** Wer von MS Project oder Jira wechselt, braucht Vertrauen, nicht nur einen
Import. Der Leitfaden beschreibt einen Betrieb beider Systeme über ein bis zwei Berichtsperioden mit
Abgleich von Terminen und Ist-Daten.

## 16. Risiken

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Status-Invariante bricht (Token und `status_id` laufen auseinander) | falsche Boards, Sicherheitsvorfall | Projector, geschützte Felder, synchroner Hauptpfad, Abgleich, Spike 0a |
| Terminänderung hält Sperren und bremst Alltagsoperationen | zähes System | Trennung nach Auslöser, Größengrenze, Transition ohne Planungssperre, Spike 0b |
| Engine-Last bei Millionen offener Tickets | langsame Transitionen | Zeilenbudget, Scanner statt Timer, Lasttest-Gate, dokumentierte Ausweichlösung |
| Produkt wirkt als „Jira mit GANTT" | Zielgruppe PMO lehnt ab | Minutenraster, Ist-Daten, Baselines, Zuweisungen, Stufe 3 vor BPMN-Editor |
| Rechenmodus „feste Dauer" reicht Planern nicht | Kritik an 1.0 | Datenmodell vollständig, Grenze offen benannt, effort-driven als erster Schritt nach 1.0 |
| Reduziertes BPMN-Profil reicht Prozessverantwortlichen nicht | Wunsch nach vollen BPMN-Elementen | Bausteine, einzelne Freigabe weiterer Elemente nach 1.0 |
| GANTT-Bibliothek ändert Lizenz oder reicht nicht | Nacharbeit | Adapter, Rechnung im Server, eigener Renderer als Rückfall |
| Lizenzkonflikt bpmn-js mit AGPL | Editor neu bauen | Prüfung in Stufe 0 |
| Umfang insgesamt sehr groß | kein Release | sieben Stufen mit je benutzbarem Produkt |
| JVM-Speicherbedarf schreckt Kleinstnutzer ab | weniger Verbreitung | Speicher-Tuning, klare Mindestanforderung |

## 17. Dem Umsetzer überlassen

- Paketstruktur, Tabellen- und Indexnamen, Form der Leseviews.
- UI-Komponentenbibliothek, visuelles Design, Rich-Text-Editor, Diagramm-Bibliothek.
- Genaue PQL-Grammatik und Formelsprache.
- Engine-API für Wiedereröffnen und Migration nach Ergebnis von Spike 0a.
- Format des Plugin-Manifests und der Nachrichtenbrücke im Detail.
- Konkrete Zahlen der Lastbudgets nach der ersten Messung.

## 18. Getroffene Annahmen (eigene Festlegungen, bitte prüfen)

1. Kostenrechnung, Zeiterfassung und Wiki gehören nicht in den Kern.
2. Eine Instanz dient einer Organisation.
3. PostgreSQL ist die einzige Datenbank.
4. In 1.0 rechnet die Terminplanung nur „feste Dauer"; Leveling und effort-driven folgen danach.
5. Personenkalender wirkt nur bei genau einer Zuweisung (Kompromiss, in der Runde strittig).
6. Eine Zeitzone je Projekt.
7. Projektübergreifende Abhängigkeiten sind lose gekoppelt, Standard ist manuelle Übernahme.
8. BPMN-Profil 1.0 ohne Call Activities, Signal, Message, Event-Subprozesse; Bausteine als Ersatz.
9. Plugin-Stufe 3 (WASM) nicht in 1.0.
10. Git-Webhooks im Prozess, Dateiformat-Importer und MIME-Parser im Kindprozess.
11. Vier-Augen-Freigabe ist optional und standardmäßig aus.
12. MS-Project-Austausch in Stufe 3, nicht in Stufe 2.
13. RPO 5 Minuten und RTO 1 Stunde als Zielvorschlag für Stufe L.
14. Oberfläche zweisprachig Deutsch und Englisch ab Stufe 1.
15. Version 1.0 ist der Stand nach Stufe 6. „ProTrack" ist Arbeitstitel.

## 19. Offene Entscheidungen des Auftraggebers

1. **Team und Zeitrahmen.** Das Konzept nennt keine Dauern.
2. **Personenkalender in der Terminrechnung** (Annahme 5): Kompromiss beibehalten, ganz weglassen
   (einfacher) oder für alle Zuweisungen rechnen (deutlich aufwendiger).
3. **BPMN-Profil** (Annahme 8): reduziertes Profil akzeptabel, oder sind Call Activities und
   Message-Events für 1.0 Pflicht?

## Quellen

- Flowable Engine, Releases und Lizenz: https://github.com/flowable/flowable-engine/releases
- Flowable Open-Source-Dokumentation: https://flowable.com/open-source/docs/oss-introduction
- bpmn.io-Lizenz, Wasserzeichen: https://forum.bpmn.io/t/license-questions/85
- SVAR React Gantt, Lizenzen: https://svar.dev/react/gantt/pricing
- DHTMLX Gantt, Open-Source-Edition: https://dhtmlx.com/docs/products/dhtmlxGantt/open-source/
- Camunda 7 Community, End of Life: https://forum.camunda.io/t/camunda-7-community-end-of-life-eol-clarification/60208
- Extism Java SDK: https://github.com/extism/java-sdk
- Chicory: https://github.com/dylibso/chicory
- Experten-Runde: `docs/review/` (Gutachten, Stellungnahmen, Protokoll)
