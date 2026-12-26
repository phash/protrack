# ProTrack – Technisches Konzept, Version 3 (abgeschlossen)

Stand: 2026-12-02 · Status: abgeschlossen; zwei Prüfrunden und alle Entscheidungen des Auftraggebers eingearbeitet (Abschnitt 19) · Arbeitstitel „ProTrack"
Vorgänger: `docs/konzept-v2.md` · Diskussion: `docs/review-v3/` · Erste Experten-Runde: `docs/review/`

## 0. Was sich gegenüber Version 2 geändert hat

Version 2 war fachlich und sicherheitstechnisch gehärtet, aber als Ganzes zu groß und an einigen Stellen
in sich widersprüchlich. Version 3 behebt die Widersprüche und schneidet den Umfang so, dass ein Team
von 2 bis 5 Personen mit KI-Unterstützung Version 1.0 erreichen kann.

| Thema | Version 2 | Version 3 |
|---|---|---|
| Tabelle `work_item` | eine Tabelle, vier Module schreiben Spalten | je Modul eine eigene Tabelle mit eigener Revision |
| Parallele Abläufe | parallele Gateways mit Nebenaufgaben | keine parallelen Gateways in 1.0; **Freigaberegeln** an Transitionen |
| Workflow-Bausteine | Einsetzung beim Deployment | gestrichen; Freigaberegeln sind wiederverwendbar |
| Flowable je Ticket | immer, per Abstimmung entschieden | zwei Varianten, Entscheidung durch Messung in Stufe 0 mit vorab festgelegter Regel |
| Terminrechnung | synchron oder asynchron je nach Netzgröße | ein Rechenkern; Modus hängt vom Auslöser ab, nicht von der Größe je Aktion |
| Rückgängig | auf Planrevisionen | Umkehrung der einzelnen Eingabe auf aktuellem Stand |
| Personenkalender | wirkt bei genau einer Zuweisung | rechnet in 1.0 nicht; Warnung plus Aktion „um Abwesenheit verschieben" |
| Sichtbarkeit | Kind kann aus Rollup fallen | strikte Vererbung: Kind nie restriktiver als Container |
| Zuweisung | `assignee_id` und `assignment` unverbunden | „Verantwortlicher" und „Ressource" als zwei klar getrennte Begriffe |
| Plugin-UI | eigene Origin Pflicht | `Content-Security-Policy: sandbox` am selben Host; eigene Origin ab Stufe M empfohlen |
| Suchtabellen | Eigentümer `query`, kein Nachfüllen | Eigentümer `workitem`, Reindex-Auftrag; erst nach 1.0 |
| Umfang 1.0 | sieben Stufen inklusive Großbetrieb und PMO-Vollausbau | fünf Stufen bis 1.0; Großbetrieb und PMO-Vollausbau danach |
| Gerüste | teils später | Rechteprüfung in SQL, Sichtbarkeitsspalte, Übersetzungsgerüst, Abfragemodell ab Stufe 1 |
| Release und Version | eine Ebene („Versionen/Releases") | zwei Ebenen: Release als Ziel, Versionen als Stände; Versionen entstehen aus Pipeline oder Git-Tag (7.1) |
| E-Mail | Eingang als mitgelieferte Erweiterung | Versand ab Stufe 1, Eingang in Stufe 4, beides Teil von 1.0 (10.4) |
| Jira-Import | Stufe 5 | Stufe 3, für den eigenen Umstieg (10.5) |
| Team und erster Nutzer | offen | 2 bis 5 Personen mit KI-Unterstützung; erster Nutzer ist das eigene Team |

Unverändert aus Version 2: Minutenraster, Ist-Daten, lose projektübergreifende Kopplung (jetzt nach
1.0), `StatusProjector`, eigener Expression-Manager, geschützte Felder, Migrationsauftrag mit Probelauf,
Zeilenbudget, kein WASM in 1.0, Kindprozesse für fremde Dateiformate, Lastprofil ab Stufe 0.

## 1. Absicht

ProTrack ist ein freies, quelloffenes Projektmanagement-Werkzeug zum Selbsthosten. Es deckt zwei
Arbeitswelten in einem System ab:

- **Entwicklung:** Bug-Tracking, feingranulare technische Tasks, Kanban, Scrum mit Backlog und Sprints.
- **Klassisches Projektmanagement:** GANTT, Abhängigkeiten, Meilensteine, Terminplanung, Soll-Ist, Auslastung.

**Warum:** In Jira ist Projektmanagement ein Aufsatz und wirkt zusammengestückelt. ProTrack behandelt
Projektmanagement als Kernfunktion. Es gibt ein einziges Datenmodell für alle Arbeitspakete. Board,
Backlog, Sprint, GANTT und Roadmap sind Sichten auf dieselben Daten.

**Erster Nutzer (entschieden):** das eigene Team. ProTrack wird ab Stufe 1 für die eigene Entwicklung
eingesetzt. Das Team kennt Jira und will Projektplanung im selben Werkzeug. Der Beweis des Produkts ist
deshalb: Board und GANTT arbeiten sichtbar auf derselben Datenbasis (Stufe 2). Bestehende Jira-Daten
kommen über den Jira-Import (Stufe 3).

### 1.1 Ziele

1. Ein gemeinsames Arbeitspaket-Modell für Entwicklung und Projektmanagement.
2. Terminplanung im Kern: Abhängigkeiten, kritischer Pfad, Soll-Ist, Baseline, Meilensteine, Auslastung.
3. Feste und frei definierbare Ticket-Typen mit eigenen Feldern.
4. Workflows je Ticket-Typ im BPMN-2.0-Format (Umfang siehe 5.4).
5. Mehrere Projekte mit getrennten Benutzergruppen, Rollen und Rechten.
6. Erweiterbar durch Plugins, die den Kern nicht destabilisieren können.
7. Architektur trägt 1 bis 10 000 Benutzer. Version 1.0 ist bis Stufe M nachgewiesen, Stufe L folgt (11.1).
8. Free und Open Source, ohne „Open Core"-Funktionssperren.
9. Mit einem Team von 2 bis 5 Personen mit KI-Unterstützung erreichbar.
10. E-Mail-Integration, Release- und Versionsmanagement und Jira-Import sind Teil von Version 1.0.
11. Lokale KI-Agenten auf den Rechnern der Entwickler lesen und dokumentieren über die API im Auftrag
    eines Entwicklers, mit feingranularen Rechten je Projekt und Aktion (9, 10.1; Nachtrag 2026-12-15).

### 1.2 Nicht-Ziele für Version 1.0

Dauerhaft außerhalb des Kerns: Kostenrechnung, Zeiterfassung mit Abrechnung, Wiki, mandantenfähiges
SaaS, native Mobile-Apps.

Bewusst nach 1.0 verschoben (Abschnitt 15, Ausbau):

- Großbetrieb: Cluster, Helm, Lastnachweis Stufe L, LDAP.
- PMO-Vollausbau: mehrere Baselines, Portfolio, projektübergreifende Abhängigkeiten,
  MS-Project-Austausch, Personenkalender in der Rechnung, aufwandsgesteuerte Rechnung, Ressourcenabgleich.
- Workflow-Ausbau: parallele Gateways, Call Activities, Signal- und Message-Events.
- Abfrage-Ausbau: PQL als Textsprache, Suchtabellen für freie Felder, Sichtbarkeit je Ticket in der
  Oberfläche, Dashboards, berechnete Felder.
- Plugin-Code im Kernprozess (WASM), SAML, SCIM, OpenSearch.
- Autonome KI-Agenten mit eigener Identität und ein eigener Wissensspeicher für Agenten (Nachtrag
  2026-12-15). Das Rechtemodell der Agenten im Auftrag (9) bleibt dafür offen.

### 1.3 Anti-Ziele

- Projektmanagement als nachträglicher Aufsatz. GANTT und Board zeigen nie auseinanderlaufende Daten.
- Plugins mit Zugriff auf Kernprozess oder Benutzersitzung.
- Konfigurationshölle. Wer nur ein Kanban-Board will, sieht kein BPMN und keine Schemata.
- Kleininstallation, die mehr braucht als Anwendung plus Datenbank.
- Stille Änderungen an fremden Projektplänen.
- Ein Umfang, der ein Zehnerteam voraussetzt.

## 2. Lösungsweg

Entschieden (Auftraggeber, 2026-12-01): **eigener Kern als modularer Monolith mit eingebetteter
BPMN-Engine** (Kotlin, Spring Boot, Flowable, PostgreSQL). Verworfen: eigene Workflow-Engine in Go oder
Rust (nur BPMN-Teilmenge, Engine-Eigenbau mit hohem Korrektheitsrisiko) und Aufbau auf OpenProject
(kein BPMN, Plugins im Kernprozess, fremdes Datenmodell).

## 3. Architektur

### 3.1 Stil: modularer Monolith

Eine deploybare Anwendung mit hart getrennten Modulen. Kleininstallation bleibt ein Prozess plus
Datenbank. Modulgrenzen werden im Build geprüft (Spring Modulith, ArchUnit). Engine und Fachdaten
teilen eine Datenbank-Transaktion.

```mermaid
flowchart TB
  subgraph Client
    SPA[Web-App React/TypeScript]
    PUI[Plugin-UI im Sandbox-iframe]
  end
  subgraph App[ProTrack-Anwendung, zustandslos]
    API[REST-API + SSE-Invalidierung]
    subgraph Module
      ID[identity]
      PRJ[project]
      WI[workitem]
      WF[workflow]
      PLAN[planning]
      AG[agile]
      QRY[query]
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

### 3.2 Module, Tabellen und Schreibhoheit

Jedes Modul besitzt eigene Tabellen. Kein Modul schreibt in Tabellen eines anderen. Das Arbeitspaket ist
deshalb **physisch geteilt**:

| Modul | Tabelle am Arbeitspaket | Inhalt | Weitere Tabellen |
|---|---|---|---|
| `workitem` | `work_item` | Identität, Typ, Titel, Beschreibung, freie Felder, Hierarchie, Verantwortlicher, Sichtbarkeit | Typen, Felder, Kommentare, Historie |
| `workflow` | `work_item_workflow` | `status_id`, Instanz-Verweis, offene Freigaben | Definitionen, Bindungen, Freigaberegeln |
| `planning` | `work_item_schedule` | Plan-, Ist- und Aufwandsfelder | Abhängigkeiten, Kalender, Zuweisungen, Baselines, Planrevisionen |
| `agile` | `work_item_agile` | Rang, Sprint, Release | Boards, Sprints, Releases, Versionen |

Weitere Module: `identity`, `project` (Projekte, Rollen, Schemata, Sichtbarkeitsstufen), `query`
(liest nur), `notification`, `plugin-host`, `attachment`, `platform` (Technik, die jedes Fachmodul nutzen darf:
Idempotenzschlüssel, mit S1-7 Teil 2 die Outbox; kennt selbst nur `common`; Nachtrag 2026-12-26).
Tokens im Auftrag gehören `project`, weil ihr Zuschnitt Projekte und Aktionen nennt.

Warum die Teilung nötig ist:

- **Sperren:** PostgreSQL sperrt zeilenweise. Schreibt die Terminrechnung tausend Zeilen in
  `work_item_schedule`, blockiert das keinen Statuswechsel und keine Titeländerung.
- **Revisionen:** Jede Teiltabelle trägt eine eigene Revision. Ein Hintergrundauftrag der Planung erzeugt
  keinen Konflikt für jemanden, der gerade die Beschreibung bearbeitet.
- **Modulgrenzen** sind im Schema sichtbar und im Build prüfbar.

Lesen über Modulgrenzen: Jedes Modul veröffentlicht versionierte SQL-Leseviews. Nur `query` verbindet
sie. Listen, Boards und GANTT bleiben eine SQL-Abfrage. Berechtigungen werden in SQL angewendet, vor
Sortierung, Paginierung und Aggregation.

Domain-Events landen in einer Outbox-Tabelle in derselben Transaktion. Daraus speisen sich Webhooks,
Benachrichtigungen, Planungsaufträge, Ist-Daten und Echtzeit-Invalidierung.

### 3.3 Konsistenz und Nebenläufigkeit

- Schreibende API-Aufrufe senden `If-Match` mit der Revision der betroffenen Teilressource (Inhalt,
  Plan, Ablauf, Rang). Bei Konflikt antwortet der Server mit `412`.
- Wiederholbare Kommandos tragen einen Idempotenzschlüssel: Ticket und Kommentar anlegen, Übergang, Wiedereröffnen
  (Nachtrag 2026-12-26, S1-7). Für Tokens ist er Pflicht, für Sitzungen freiwillig; er gilt 24 Stunden. Eine
  Wiederholung wirkt nicht noch einmal und antwortet mit dem heutigen Stand und den heutigen Rechten.
- Webhooks: mindestens einmal, stabile Zustell-ID, keine globale Reihenfolgegarantie.
- Eine Status-Transition nimmt nie eine Planungssperre und schreibt nie in `work_item_schedule`.

### 3.4 Technologie-Stack

| Schicht | Wahl | Begründung |
|---|---|---|
| Sprache/Laufzeit | Kotlin auf aktuellem LTS-JDK | Flowable ist eine Java-Bibliothek |
| Framework | Spring Boot 4, Spring Modulith | Flowable 8 setzt Spring Boot 4 voraus |
| Process Engine | Flowable 8 (Apache 2.0), eingebettet, nur Engine | BPMN 2.0, Instanz-Migration |
| Datenbank | PostgreSQL (einzige unterstützte DB) | JSONB, Volltext, `ltree`, `SKIP LOCKED`, Advisory Locks |
| Schema-Migration | Flyway; Engine-Schema migriert genau ein Prozess beim Start | kein Mischbetrieb ohne Test |
| Frontend | React, TypeScript, Vite, TanStack Query | Ökosystem, bpmn-js und GANTT-Bibliotheken |
| Workflow-Editor | bpmn-js | De-facto-Standard; Lizenzauflage siehe Abschnitt 13 |
| GANTT-Darstellung | SVAR React Gantt (MIT-Kern) hinter eigenem Adapter | Rechnung liegt im Server |
| Echtzeit | Server-Sent Events, nur Invalidierung | kein Rechteproblem im Push-Kanal |
| Suche | PostgreSQL-Volltext | kein Zusatzdienst |
| Hintergrundjobs | Outbox-Worker auf PostgreSQL, Flowable Async Executor | kein Broker |
| Dateiablage | lokales Dateisystem oder S3-kompatibel | |
| Beobachtbarkeit | OpenTelemetry, Micrometer, strukturierte Logs | |

Die Kombination aus Flowable-, Spring-Boot- und JDK-Version wird in Stufe 0 verifiziert. Flowable-REST,
Flowable-IDM und die Flowable-Modeler-Oberfläche werden nicht ausgeliefert.

## 4. Datenmodell

### 4.1 Arbeitspaket als einzige fachliche Einheit

Epic, Story, Bug, Task, Phase, Meilenstein und jeder freie Typ sind fachlich dieselbe Einheit. Sie ist
über vier Tabellen mit gleichem Schlüssel verteilt (3.2).

```mermaid
erDiagram
  PROJECT ||--o{ WORK_ITEM : enthält
  WORK_ITEM_TYPE ||--o{ WORK_ITEM : typisiert
  WORK_ITEM ||--|| WORK_ITEM_WORKFLOW : ablauf
  WORK_ITEM ||--o| WORK_ITEM_SCHEDULE : plan
  WORK_ITEM ||--o| WORK_ITEM_AGILE : agil
  WORK_ITEM ||--o{ WORK_ITEM : parent
  WORK_ITEM_SCHEDULE ||--o{ DEPENDENCY : vorgänger
  WORK_ITEM_SCHEDULE ||--o{ DEPENDENCY : nachfolger
  WORK_ITEM_SCHEDULE ||--o{ ASSIGNMENT : ressourcen
  RESOURCE ||--o{ ASSIGNMENT : leistet
  WORK_ITEM_AGILE }o--o| SPRINT : geplant_in
  WORK_ITEM_AGILE }o--o| RELEASE : geplant_für
  RELEASE ||--o{ VERSION : umfasst
  WORK_ITEM ||--o{ WORK_ITEM_VERSION : behoben_oder_betroffen
  VERSION ||--o{ WORK_ITEM_VERSION : enthält
  WORK_ITEM ||--o{ ACTIVITY : historie
  PROJECT ||--o{ BASELINE : sichert
  PROJECT ||--o{ PLAN_REVISION : rechnet
  WORK_ITEM_TYPE ||--o{ WORKFLOW_BINDING : gebunden_über
  PROJECT ||--o{ WORKFLOW_BINDING : gilt_in
  WORKFLOW_DEFINITION ||--o{ WORKFLOW_BINDING : steuert
  WORKFLOW_DEFINITION ||--o{ APPROVAL_RULE : nutzt
```

| Tabelle | Spalten |
|---|---|
| `work_item` | `id` (UUIDv7), `project_id`, `number`, `type_id`, `title`, `description`, `custom` (JSONB), `parent_id`, `path` (`ltree`), `outline_number`, `owner_id` (Verantwortlicher), `reporter_id`, `priority`, `security_level_id`, `revision` |
| `work_item_workflow` | `work_item_id`, `status_id`, `definition_version_id`, `process_instance_id` (optional), `revision` |
| `work_item_schedule` | `work_item_id`, `start_at`, `end_at`, `duration_min`, `schedule_mode`, `task_type`, `effort_driven`, `constraint_type`, `constraint_at`, `dates_derived`, `actual_start_at`, `actual_end_at`, `remaining_duration_min`, `percent_done`, `estimate_min`, `remaining_min`, `story_points`, `revision` |
| `work_item_agile` | `work_item_id`, `rank`, `sprint_id`, `release_id`, `revision`; dazu `work_item_version` für „behoben in" und „betroffen von" (7.1) |

**Verantwortlicher und Ressource sind zwei Begriffe:**

- `owner_id` ist die eine Person, die das Ticket verantwortet. Boards, Filter „meine Tickets" und
  Benachrichtigungen nutzen sie.
- `assignment` beschreibt, welche Ressourcen mit wie vielen Einheiten an einem Arbeitspaket planen. Nur
  die Auslastung nutzt sie. Beim Setzen des Verantwortlichen schlägt die Oberfläche eine Zuweisung vor,
  erzwingt sie aber nicht.

**Datenbank-Invarianten:** `(project_id, number)` eindeutig mit atomarem Zähler je Projekt. Eltern und
Sprint im selben Projekt. Ein Baum hat höchstens 50 Ebenen, das oberste Ticket zählt als erste; ohne diese
Grenze bringt der Index über `path` bei rund 250 Ebenen den Datenbankserver zum Absturz (gemessen in S1-2a).
Höchstens eine globale Workflow-Bindung je Typ; ohne Bindung gilt die Vorgabe „Einfach“ (S1-3). Abhängigkeit je Paar eindeutig.
`security_level` eines Kindes ist nie restriktiver als die des Elternteils (9).

### 4.2 Ticket-Typen: fest und frei

Verhalten hängt an **Fähigkeiten**, die ein Typ trägt:

| Fähigkeit | Wirkung |
|---|---|
| `schedulable` | hat einen Planeintrag, erscheint im GANTT, nimmt an der Terminrechnung teil |
| `milestone` | Dauer 0, Rautendarstellung |
| `container` | fasst Kinder zusammen, Termine und Fortschritt rollen hoch |
| `estimable` | Aufwand, Restaufwand, Story Points |
| `sprintable` | kann in Sprint und Backlog |
| `subitem` | existiert nur unter einem Elternteil |

- **Feste Typen:** Epic, Story, Task, Bug, Subtask, Phase, Arbeitspaket, Meilenstein.
- **Freie Typen:** global oder je Projekt, mit Fähigkeiten, Feldern, Icon, Workflow, erlaubten Eltern-Typen.
- Nachtrag 2026-12-25, Entwurf `docs/superpowers/specs/2026-12-20-s1-2a-arbeitspakete-design.md`:
  Globale freie Typen verwaltet der Administrator, Typen eines Projekts der Projektverwalter; sie gelten nur dort.
  Jeder Typ sagt, ob er ohne Elternteil stehen darf. An festen Typen sind nur Name und Icon änderbar. Die Fähigkeiten
  eines freien Typs sind änderbar, solange kein Ticket ihn nutzt; löschbar ist er nur, wenn ihn zusätzlich kein Typ als
  Eltern nennt.

Freie Typen und freie Felder gehören zu Stufe 1. Sie sind Anforderung des Auftraggebers und prägen das
Datenmodell.

### 4.3 Freie Felder

- `field_definition`: unveränderliche ID, Schlüssel, Name, Datentyp, Validierung, Optionen.
- `field_binding`: Feld an Typ, mit Pflichtangabe, Standardwert, Position.
- Werte in `work_item.custom` (JSONB), Schlüssel sind Feld-IDs. Ein GIN-Index deckt Gleichheit ab.
- **In 1.0:** Filtern auf freien Feldern nach Gleichheit und Auswahl. Sortieren und Bereichsvergleiche
  nur innerhalb einer bereits auf Projekt eingeschränkten Menge, mit Obergrenze der Treffer.
- **Nach 1.0:** typisierte Suchtabellen (`field_value_number`, `_date`, `_option`, `_user`). Eigentümer
  ist `workitem`. Wird ein bestehendes Feld freigegeben, füllt ein Reindex-Auftrag die Tabelle; bis er
  fertig ist, gilt das Feld als nicht sortierbar.
- Ein Wechsel des Feldtyps ist eine Migration mit Probelauf.
- **Nachtrag 2026-12-25, Entwurf `docs/superpowers/specs/2026-12-25-s1-2b-freie-felder-design.md`:** Felder sind global oder
  gehören einem Projekt. Datentypen sind Text, Zahl, Datum, Ja/Nein, Auswahl, Mehrfachauswahl und Benutzer; reguläre Ausdrücke
  als Prüfung gibt es nicht. Die Migration läuft bis 100 000 Tickets in einer Transaktion und legt keine Auswahlwerte aus
  Tickets an, die der Ausführende nicht sehen darf.

### 4.4 Historie

`activity` ist ein reines Anfüge-Protokoll: wer, wann, welches Feld, alter und neuer Wert, Auslöser.
Hauptzugriff je Ticket über Index auf (`work_item_id`, `created_at`). Die Historie gehört ProTrack.
Flowable läuft mit History-Level `none`.

Nachtrag 2026-12-25, Entwurf `docs/superpowers/specs/2026-12-20-s1-2a-arbeitspakete-design.md`: Jeder Eintrag trägt
die Art des Handelnden (Mensch, Agent, System), den Auftraggeber, bei Agenten die Token-ID und den Auslöser (direkt,
Stufe des Containers, Umhängen, seit S1-2b auch Wechsel des Feldtyps). Der Dienst schreibt ihn in derselben Transaktion wie die Änderung; die Datenbank weist
Ändern und Löschen ab.

## 5. Workflows

### 5.1 Grundprinzip

Jedes Paar aus Projekt und Ticket-Typ ist an eine Workflow-Definition gebunden; ohne eigene Bindung gilt
die Vorgabe „Einfach“ (S1-3). Das Artefakt ist immer BPMN-2.0-XML.

- Ein **Status** ist ein User Task mit Attribut `protrack:status`. Seine Activity-ID lautet
  `status_{schlüssel}` und bleibt über alle Versionen gleich.
- Ein **End-Status** ist ein End-Event mit `protrack:status`.
- Eine **Transition** ist der Weg von einem Status zum nächsten, mit Schlüssel, Namen, Ziel-Status,
  Bedingungen und optional einer Freigaberegel.
- **Erlaubte nächste Status** sind nur die direkt folgenden. Die Analyse des Modells läuft je
  Definitionsversion einmal und ergibt den **TransitionCatalog**.
- **Drag & Drop auf dem Board** löst die Transition zum Ziel-Status aus. Führen mehrere dorthin, fragt
  das Board nach. Gibt es keine, lehnt es ab.
- Jeder Status gehört zu einer **Statuskategorie** (offen, in Arbeit, erledigt).

### 5.2 Drei gemeinsame Bausteine

Unabhängig davon, wie der Zustand gespeichert wird (5.5), laufen alle Workflows durch dieselben drei Teile:

| Baustein | Aufgabe |
|---|---|
| `TransitionCatalog` | Welche Transitionen gibt es aus welchem Status, mit welchen Bedingungen |
| Ausdrucksprüfer | Wertet Bedingungen aus; lässt nur Feldvergleich, Rollenprüfung, Datumsfunktion, Literal zu |
| `StatusProjector` | Einzige Schreibstelle für `status_id`; läuft in der Transaktion des Zustandswechsels |

**Geschützte Felder:** `status_id`, `process_instance_id`, `definition_version_id`, `security_level_id`,
`project_id`, `type_id`. Aktionen, Plugins und Massenänderungen dürfen sie nicht schreiben.

**Ausdrücke:** Flowable kann in Bedingungen Anwendungsobjekte auflösen. Wer deployen darf, könnte sonst
Code im Kernprozess ausführen. ProTrack ersetzt deshalb den Expression-Manager der Engine. Das
Deployment zerlegt jeden Ausdruck in einen Syntaxbaum und lehnt alles außerhalb der Positivliste ab.
Bedingungen lesen Ticket-Felder über eine nur lesende Fassade.

### 5.3 Freigaberegeln statt paralleler Zweige

Version 2 bildete parallele Freigaben über parallele Gateways mit Nebenaufgaben ab. Das brach die
Status-Invariante (Token zwischen zwei Status) oder das Zeilenbudget (verwaiste Aufgaben).

Version 3: **Freigaben sind Daten an einer Transition.**

- Eine Freigaberegel lautet zum Beispiel „2 Zustimmungen aus Rolle Architektur" oder „Zustimmung des
  Verantwortlichen des Eltern-Arbeitspakets".
- Regeln sind benannt und über Workflows wiederverwendbar. Eine Änderung der Regel wirkt sofort überall,
  weil sie zur Laufzeit ausgewertet wird.
- Am Ticket erscheinen offene Freigaben als Liste. Zustimmen und Ablehnen sind eigene Aktionen mit Historie.
- Die Transition ist erst ausführbar, wenn die Regel erfüllt ist. Wahlweise löst die letzte Zustimmung
  sie automatisch aus.

Folge: Je Ticket existiert immer genau ein Token. Die Status-Invariante gilt per Konstruktion.

### 5.4 Profil für Version 1.0

**Erlaubt:** User Tasks als Status, exklusive Gateways, End-Events, Service Tasks als Aktionen aus einem
Katalog (Feld setzen, Verantwortlichen setzen, benachrichtigen, Unter-Ticket anlegen, Webhook,
Plugin-Aktion), unterbrechende Timer- und Fehler-Boundarys an Status-Tasks (sie sind Transitionen),
Freigaberegeln.

**Nicht in 1.0:** parallele Gateways, Call Activities, Signal- und Message-Events, Event-Subprozesse,
nicht unterbrechende Boundarys, Inclusive-, Event-based- und Complex-Gateways, Multi-Instance,
Transaktion, Kompensation, Script Tasks.

**Offen gesagt:** Dieses Profil ist ein Zustandsautomat mit Aktionen, Timern und Freigaben im
BPMN-Format. Es ist gültiges BPMN 2.0 und in jedem BPMN-Werkzeug lesbar, schöpft BPMN aber nicht aus.
Der Nutzen gegenüber einer reinen Statusliste: grafischer Editor, Timer und Eskalation, automatische
Aktionen, Austauschformat, und ein Ausbaupfad zu parallelen Abläufen und Teilprozessen nach 1.0.
Der Auftraggeber hat das enge Profil für 1.0 bestätigt (2026-12-02).

### 5.5 Laufzeit: zwei Varianten, Entscheidung durch Messung

Die erste Experten-Runde entschied 2:0 für „jedes Ticket hat eine Flowable-Instanz". Gemini hielt
dagegen: Die meisten Tickets haben triviale Workflows und zahlen Engine-, Tabellen- und Migrationslast
ohne Nutzen. Mit dem Profil aus 5.4 ist der Unterschied zwischen beiden Wegen klein geworden, weil
`TransitionCatalog`, Ausdrucksprüfer und `StatusProjector` in beiden identisch sind. Unterschiedlich ist
nur, **wo der aktuelle Zustand liegt.**

| | Variante A: immer Engine | Variante B: Engine nach Bedarf |
|---|---|---|
| Zustand | Flowable-Execution je offenem Ticket | `work_item_workflow.status_id`; Flowable-Instanz nur für Workflows mit Timern oder asynchronen Aktionen |
| Vorteil | ein Speicherort, Engine prüft Modell und Ablauf | keine Engine-Zeilen für die Masse der Tickets, Migration einfacher Workflows ist reine Zuordnung |
| Nachteil | Last und Betrieb der Engine-Tabellen für jedes Ticket | zwei Speicherorte; Workflow erhält Timer → Instanzen für offene Tickets erzeugen |
| Einwand der Runde | – | Semantik doppelt (grok). Antwort: nur die Zustandsablage ist doppelt; der Wechsel ist ein gewöhnlicher Migrationsauftrag |

**Entscheidung in Stufe 0:** Beide Varianten werden als Spike gebaut. Der Zustandsautomat ist klein.
Gemessen wird bei 1 Mio. offenen Tickets.

**Regel, vorab festgelegt:** Variante A gilt, wenn (1) Transitionen im 95. Perzentil das Budget halten,
(2) die Engine-Tabellen das in Stufe 0 gesetzte Größenbudget einhalten und eine Installation der
Stufe S ohne zusätzliche Wartungsschritte läuft, und (3) der Migrationsauftrag für einfache Workflows
in A nicht mehr Fehlerfälle kennt als in B. Ist eine Bedingung verletzt, gilt Variante B. Die
Schwellenwerte zu (1) und (2) werden vor der Messung festgeschrieben, nicht danach.

Der Code verbirgt die Wahl hinter einer Schnittstelle `WorkflowRuntime`. Für beide Varianten gilt:

- Höchstens eine Execution und ein Task je offenem Ticket. Keine Identity-Links, keine Prozessvariablen
  für Ticket-Daten.
- End-Status beendet die Instanz.
- Fristen und SLA einfacher Workflows prüft ein Scanner über die Tabelle, kein Timer je Ticket.
- Beendete Jobs werden gelöscht, ungenutzte Deployments nach einer Frist entfernt.
- **Wiedereröffnen** startet immer in der aktuell gebundenen Definitionsversion. Fehlt der frühere
  Status dort, verlangt die Aktion einen Ziel-Status. Ein selbst gewählter Ziel-Status muss vom
  Startstatus aus über erfüllte Bedingungen erreichbar sein (S1-3).

### 5.6 Bedienung in zwei Stufen

| Stufe | Für wen | Oberfläche | Ab |
|---|---|---|---|
| Einfach | Projekt-Admins | Status und Übergänge als Liste oder einfaches Diagramm; Freigaberegeln per Auswahl ab Stufe 3 | Stufe 1 |
| Voll | Prozessverantwortliche | bpmn-js-Modeler mit ProTrack-Eigenschaftenpanel, beschränkt auf das Profil | Stufe 4 |

Beide erzeugen dasselbe Artefakt. Der einfache Editor prüft, dass von jedem Status ein End-Status
erreichbar ist. Vorlagen: „Einfach", „Software" (mit Review), „Bug" (mit Triage), „Freigabe".

### 5.7 Transaktionen, Fehler, Betrieb

- Eingebaute Aktionen laufen synchron in der Transaktion der Transition.
- Webhooks und Plugin-Aktionen laufen asynchron nach dem Commit, mit Wiederholungen.
- **Eine Vorfallsliste** für alles: fehlgeschlagene Outbox-Aufträge, Engine-Jobs und Befunde des
  Abgleichs. Version 2 hatte Vorfälle nur in der Engine-Konsole, wo Outbox-Fehler unsichtbar waren.
- **Abgleich:** Ein periodischer Job vergleicht `status_id` mit dem Zustand der Laufzeit. Abweichungen
  werden gemeldet, nie still korrigiert.
- Admin-Aktionen: Auftrag wiederholen, Ticket auf Status setzen (durch den Projector), Instanz neu starten.

### 5.8 Versionierung und Migration

- Jede Änderung erzeugt eine neue Definitionsversion. Speichern gilt nur für neue Tickets. Ausnahme: Name und Kategorie gehören zum Status und ändern sich für alle Tickets sofort (S1-3).
- Der Editor bietet „auf N offene Tickets anwenden": Probelauf mit Ergebnis je Ticket, Blocker-Liste
  (Status fehlt in neuer Version, aktive Jobs), Ausführung in Stapeln, Fehler auf das einzelne Ticket begrenzt.
- Tickets mit Blocker bleiben auf der alten Version und bleiben gelistet.
- Entfernt eine Änderung einen belegten Status, verlangt der Editor einen Ersatz-Status.

## 6. Planung und GANTT

### 6.1 Terminmodell

- **Einheit:** Dauer, Versatz und Aufwand intern in Minuten. Termine als Zeitstempel. Anzeige in 1.0 in
  Tagen. Das Raster gilt von Beginn an, weil ein späterer Wechsel jede gespeicherte Dauer umdeuten würde.
- **Kalender:** Arbeitszeitfenster je Wochentag, Feiertage, Ausnahmen. In 1.0 rechnet nur der
  Projektkalender. Jedes Projekt hat eine Zeitzone.
- **Abhängigkeiten:** Das Datenmodell kennt alle vier Arten mit Versatz. Stufe 2 liefert Ende-Anfang,
  Stufe 3 die übrigen drei und Einschränkungen.
- **Verfahren:** Critical Path Method über das zusammenhängende Netz eines Projekts. Bezugspunkt der
  Rückwärtsrechnung ist das Projektende oder ein gesetzter Endtermin.
- **Planungsmodus:** automatisch oder manuell (Termin fest, Warnung bei Konflikt).
- **Einschränkungen:** so früh wie möglich, nicht früher als, muss beginnen am, muss enden am. Bei
  Widerspruch gewinnt die Einschränkung, das Arbeitspaket zeigt negativen Puffer.
- **Container:** Start, Ende, Fortschritt und Aufwand ergeben sich aus den Kindern.
- **Gliederungsnummer** wie „1.3.2" neben dem Ticket-Schlüssel.
- **Rechenmodus:** „feste Dauer". `task_type` und `effort_driven` stehen im Datenmodell, wirken aber
  noch nicht. Die Oberfläche sagt das ausdrücklich.

### 6.2 Wann und wie gerechnet wird

Es gibt **einen Rechenkern**: eine reine Funktion, die aus Netz, Kalender und Eingaben einen Plan
berechnet. Sie hat keine Datenbankzugriffe und ist dadurch einzeln testbar.

| Auslöser | Ablauf |
|---|---|
| Direkte Planungsänderung (Balken ziehen, Dauer, Abhängigkeit, Hierarchie) | synchron: Projektsperre nehmen, Netz lesen, Zyklus prüfen, rechnen, geänderte Zeilen in `work_item_schedule` schreiben, Planrevision veröffentlichen |
| Indirekter Auslöser (Statuswechsel, Fortschritt, Restaufwand, Timer, Plugin) | Auftrag über die Outbox; derselbe Rechenkern im Worker |

- Der Modus hängt nur vom Auslöser ab, nie von der Größe einer einzelnen Aktion. Version 2 verzweigte
  nach Netzgröße; das hätte gleiche Aktionen in zwei Bedien-, Rückgängig- und Testpfade gespalten.
- **Hartes Netzlimit je Projekt**, in Stufe 0 gemessen. Überschreitet ein Projekt es, wechselt das ganze
  Projekt sichtbar in den asynchronen Modus („Planung wird im Hintergrund berechnet"). Der Wechsel ist
  eine Eigenschaft des Projekts, kein Zufall der Aktion.
- Die frühere Sorge, eine Terminänderung blockiere Alltagsoperationen, ist durch die Tabellenteilung
  (3.2) weitgehend entschärft: Die Rechnung schreibt nur Planzeilen.
- Die Projektsperre wird vor dem Lesen des Netzes genommen. Zwei gleichzeitig angelegte Abhängigkeiten
  können keinen Zyklus bilden.
- Jede Rechnung veröffentlicht eine **Planrevision**. Board, GANTT und Liste zeigen dieselbe Revision.
- **Rückgängig** kehrt die einzelne Eingabe um und rechnet neu. Es stellt keine alte Planrevision
  wieder her, denn das würde Änderungen anderer Nutzer überschreiben.

### 6.3 Brücke zwischen Entwicklung und Projektmanagement

- Stories, Tasks und Bugs hängen als Kinder an einem Arbeitspaket oder Epic.
- Fortschritt rollt nach oben, je Container nach Anzahl, Aufwand oder Story Points.
- **Abgeleitete Termine:** Ein sprintfähiges Ticket ohne eigene Termine erhält Start und Ende seines
  Sprints. Sie sind markiert, fließen in den Rollup ein und werden nicht von Vorgängern verschoben. Der
  Epic-Balken deckt immer seine Sprints ab.
- **Ist-Daten:** Der Wechsel in „in Arbeit" oder „erledigt" erzeugt ein Event. `planning` setzt daraus
  `actual_start_at` und `actual_end_at`, sofern sie nicht von Hand überschrieben wurden. Die Transition
  selbst schreibt keine Planzeile.
- Verschiebt sich ein Arbeitspaket über seinen Meilenstein, sieht es das Entwicklungsteam am Ticket und
  die Projektleitung im GANTT.

### 6.4 Soll-Ist, Baseline, Ressourcen

- **Baseline:** sichert je Arbeitspaket Start, Ende, Dauer und Aufwand. In 1.0 eine Baseline je
  Projekt, neu setzbar mit eigenem Recht und Protokoll. Das Schema erlaubt mehrere; die Oberfläche dafür
  folgt nach 1.0.
- **Zuweisungen:** Ressource (Person, Team, Sachmittel) mit Einheiten in Prozent.
- **Auslastung:** Histogramm je Ressource und Woche über alle Projekte, Markierung von Überlast.
- **Abwesenheit:** Personenkalender rechnen in 1.0 nicht mit. Liegt ein Arbeitspaket in der Abwesenheit
  einer zugewiesenen Person, zeigt es eine Warnung mit der Aktion „um Abwesenheit verschieben". Die
  Aktion setzt den Termin als gewöhnliche Planungsänderung. Die Regel aus Version 2 (Kalender wirkt bei
  genau einer Zuweisung) ist verworfen: Eine zweite Zuweisung hätte den Termin unerwartet vorgezogen.

### 6.5 Bedienung des GANTT

- Balken ziehen, Dauer ändern, Abhängigkeit zeichnen, Einrücken, Bearbeiten in der Tabelle, Rückgängig.
- Tastaturbedienung der Tabelle.
- **Akzeptanzkriterium Stufe 2:** Eine Projektleitung ohne Vorerfahrung mit ProTrack plant ein Netz mit
  20 Arbeitspaketen, Abhängigkeiten und zwei Meilensteinen in unter 15 Minuten.

### 6.6 Ansichten auf dieselben Daten

| Ansicht | Bearbeitet | Ab Stufe |
|---|---|---|
| Liste/Tabelle | Felder in der Zeile | 1 |
| Board | Status, Rang, Verantwortlicher | 1 |
| GANTT | Termine, Dauer, Abhängigkeiten, Hierarchie | 2 |
| Backlog | Rang, Sprint, Schätzung | 2 |
| Release-Planung | Release- und Sprint-Zuordnung | 2 |
| Auslastung | Zuweisungen | 3 |
| Release- und Versionsübersicht | Abschließen, Veröffentlichen | 3 |
| Kalender, Roadmap/Portfolio | Termine | nach 1.0 |

Jede Ansicht ist eine gespeicherte Abfrage plus Darstellung. Der Server sendet per SSE nur „Ansicht
veraltet". Der Client lädt mit seinen Rechten nach.

### 6.7 Nach 1.0: projektübergreifend

Lose Kopplung: Ein Vorgänger aus einem fremden Projekt wirkt als externer Termin und nimmt nicht am
Netz des abhängigen Projekts teil. Eine Änderung erzeugt im abhängigen Projekt eine „ausstehende Auswirkung" mit Vorschau, die der
dortige Planer übernimmt. Dazu Portfolio-Roadmap, Kennzahlen, mehrere Baselines, MS-Project-Austausch.

## 7. Agile Funktionen

- **Boards:** gespeicherte Abfrage, Spalten mit Status-Zuordnung, Swimlanes, WIP-Limits.
- **Rangfolge:** LexoRank-Schlüssel in `work_item_agile`, Geltung je Projekt. Verschieben und das
  Neuverteilen zu langer Schlüssel laufen unter derselben Projektsperre für Ränge. Sie berühren keine
  andere Revision des Tickets.
- **Scrum:** Backlog, Sprint-Planung, Sprint-Ziel, Abschluss mit Übertrag (Stufe 2).
- **Berichte:** Burndown und Velocity (Stufe 3). Cumulative Flow und Durchlaufzeit nach 1.0.

### 7.1 Release- und Versionsmanagement (Teil von 1.0)

Zwei Ebenen, vom Auftraggeber so festgelegt: **Das Release ist das größere Ziel. Versionen entstehen
auf dem Weg dorthin.**

| | Release | Version |
|---|---|---|
| Bedeutung | geplantes Lieferziel mit Umfang und Termin | konkreter, benannter Stand der Software |
| Beispiel | „Release 2.0 – Planung für Teams" | `2.0.0-beta.1`, `2.0.0-rc.1`, `2.0.0`, `2.0.1` |
| Frage | Was wollen wir bis wann liefern? | In welchem Stand ist was enthalten? |
| Sicht | Planung, Projektleitung | Entwicklung, Test, Support |
| Im GANTT | Meilenstein | Markierung auf der Zeitachse |

**Datenmodell (Modul `agile`):**

- `release`: Projekt, Name, Ziel, Status (geplant, in Arbeit, veröffentlicht, archiviert), Start,
  geplanter Termin, Ist-Termin.
- `version`: Projekt, Release (optional), Versionsnummer, Art (Vorabversion, Release-Kandidat, final,
  Korrektur), Status (geplant, in Entwicklung, im Test, veröffentlicht, zurückgezogen), geplanter Termin,
  Ist-Termin, Git-Tag, Herkunft (Hand, API, Git-Tag).
- `work_item_agile.release_id`: das Release, für das ein Ticket geplant ist. Genau eines.
- `work_item_version` (Ticket, Version, Beziehung): Beziehung ist „behoben in" oder „betroffen von". Ein
  Ticket kann in mehreren Versionen behoben sein (Rückportierung) und mehrere betreffen.

Die Trennung in Planung (`release_id`) und Ist-Stand (`work_item_version`) ist Absicht: Geplant wird
gegen das Ziel, geliefert wird in Versionen.

**Zwei Arbeitsweisen, beide unterstützt:**

- **Geplante Lieferung:** Releases als Ziele, Versionen als Zwischenstände. Typisch für Produkte mit
  festen Lieferterminen.
- **Fortlaufende Lieferung (Continuous Delivery):** Versionen entstehen laufend aus der Pipeline, ohne
  Planungsziel. Eine Version braucht deshalb kein Release. Releases können ganz ungenutzt bleiben oder
  nur für größere Ziele dienen.

**Versionen entstehen automatisch; Handpflege ist der Rückfall:**

- **API (Stufe 3):** Die Pipeline meldet „Version X aus Commit-Bereich A..B gebaut". ProTrack legt die
  Version an oder aktualisiert sie. Der Aufruf ist idempotent über Projekt und Versionsnummer.
- **„Behoben in" ergibt sich aus den Commits:** Die Pipeline übergibt die Ticket-Schlüssel aus den
  Commit-Nachrichten und Merge Requests des Bereichs, oder ProTrack liest sie über die Git-Anbindung
  (Stufe 4). Die Tickets erhalten „behoben in" für diese Version. Der Eintrag trägt die Herkunft und ist
  von Hand korrigierbar.
- **Git-Tag (Stufe 4):** Ein Tag nach dem Nummernschema legt die Version an, ohne Pipeline-Aufruf.
- **Zuordnung zum Release:** Trägt ein Projekt Releases, schlägt das System das Release nach Haupt- und
  Nebennummer vor (`2.0.1` gehört zu Release 2.0). Ohne passendes Release bleibt die Version frei.
- **Umgebungen:** Die Pipeline kann melden, dass eine Version auf einer Umgebung läuft (Test,
  Produktion). Die Version zeigt ihren Stand je Umgebung. Das trennt „gebaut" von „ausgeliefert".

**Versionen:**

- **Nummerierung:** Schema je Projekt einstellbar, Standard ist Semantic Versioning. Das System schlägt
  die nächste Nummer vor und sortiert nach Schema, nicht nach Text.
- **Versionen auf dem Weg:** Vorabversionen und Release-Kandidaten gehören, wenn ein Release gesetzt
  ist, zum selben Release wie die finale Version. Ein Sprint kann mit einer Version enden; die
  Zuordnung ist möglich, aber nicht erzwungen.
- **Versionen nach dem Release:** Korrekturversionen (`2.0.1`) gehören weiter zum Release 2.0. Ein
  Release bleibt damit die Klammer über seine ganze Lebenszeit.
- **Version abschließen:** Die Aktion prüft offene Tickets, setzt den Ist-Termin, friert die Liste
  „behoben in" ein und erzeugt das Änderungsprotokoll der Version aus Ticket-Titeln je Typ (Markdown).
- **Zurückziehen:** Eine veröffentlichte Version kann als zurückgezogen markiert werden, mit Begründung.
  Sie bleibt in der Historie.
- **Bugs:** „betroffen von" nennt die Versionen, in denen der Fehler auftritt. Die Übersicht je Version
  zeigt bekannte Fehler. Der Filter „in welcher Version behoben?" ist eine Standardabfrage.

**Releases:**

- **Release im GANTT:** Jedes Release erzeugt einen Meilenstein im Plan. Geplante Versionen erscheinen
  als Markierungen davor und danach. Damit stehen Lieferziel und Zwischenstände auf derselben Zeitachse
  wie Phasen und Sprints.
- **Terminwarnung:** Liegt das geplante Ende eines zugeordneten Arbeitspakets oder Sprints nach dem
  Release-Termin, zeigt das Release „gefährdet" und nennt die verursachenden Tickets.
- **Release-Übersicht:** Umfang nach Status, Fortschritt, offene Bugs, Burnup über den Umfang, Prognose
  aus der Velocity, Liste der Versionen mit Stand.
- **Planungsansicht:** Backlog-Spalten je Release; Tickets per Drag & Drop zwischen Releases und Sprints.
- **Release veröffentlichen:** setzt voraus, dass eine finale Version veröffentlicht ist. Offene
  Tickets wandern auf das nächste Release oder ins Backlog. Die Release-Notizen fassen die
  Änderungsprotokolle aller Versionen bis zur finalen zusammen.
- **Vollständigkeit:** Die Übersicht zeigt Tickets, die für das Release geplant, aber in keiner Version
  als behoben geführt sind, und umgekehrt.
- Webhook-Events „Version veröffentlicht" und „Release veröffentlicht".

**Lieferung:** Stufe 2 liefert Release und Version als Objekte, Zuordnung am Ticket und den Meilenstein
im GANTT. Stufe 3 liefert die Versions-API für Pipelines, Abschließen und Veröffentlichen,
Änderungsprotokoll, Übersicht, Terminwarnung, Burnup und Prognose. Stufe 4 liefert das Anlegen aus
Git-Tags und das Auslesen der Ticket-Schlüssel über die Git-Anbindung.

**Einordnung:** Jira, OpenProject und Redmine kennen nur eine Ebene; dort dient die Version zugleich als
Ziel und als Stand. GitLab, GitHub und Azure DevOps trennen Ziel (Milestone, Iteration) und Stand
(Release aus Tag, Build-Nummer), verbinden beides aber kaum mit einem Terminplan. ProTrack trennt wie
die zweite Gruppe und hängt das Ziel zusätzlich als Meilenstein in den GANTT.

## 8. Abfragen

- **Abfragemodell ab Stufe 1:** Jede Abfrage ist ein Syntaxbaum aus Bedingungen, Sortierung und
  Paginierung. Ein Übersetzer erzeugt parametrisiertes SQL über die Leseviews. Rechte sind immer Teil
  der Abfrage.
- **Filter-Baukasten** in der Oberfläche erzeugt diesen Baum. Boards, GANTT-Filter und API nutzen ihn.
- **Limits:** Ergebnismenge, Tiefe und Laufzeit sind begrenzt. Keyset-Paginierung. Werte: Entwurf S1-5, Abschnitt 5.
- **Leere Felder:** „ist nicht“ trifft auch leere Felder; `not` ist die genaue Umkehr (S1-5).
- **Volltext:** Titel, Beschreibung und Kommentare, deutscher Wortstamm, in eigenen Tabellen des Moduls `workitem` (S1-5).
- **Nach 1.0:** PQL als Textsprache über demselben Baum, an JQL angelehnt.

## 9. Benutzer, Gruppen, Rechte

- **Anmeldung:** lokale Konten (Stufe 1), OpenID Connect und Zwei-Faktor (Stufe 3). LDAP nach 1.0.
  - Nachtrag 2026-12-18, Entwurf `docs/superpowers/specs/2026-12-18-s1-1a-konten-anmeldung-design.md`:
    Konten entstehen per Einladungslink des Administrators; der Link ist einmal nutzbar und 7 Tage gültig.
    Bis S1-1b trägt ein Konto ein globales Admin-Kennzeichen, das danach dem Recht „verwalten“ auf
    Systemebene entspricht. Die Sitzung der Oberfläche liegt in PostgreSQL. Sperre und das Setzen eines
    Passworts über einen Link beenden sofort alle Sitzungen des Kontos; ändert jemand sein eigenes Passwort,
    enden die anderen Sitzungen, die eigene läuft mit neuer Sitzungs-ID weiter.
- **Modell:** Benutzer → Gruppen → Projektrollen → Berechtigungen. Schemata wiederverwendbar.
  - Nachtrag 2026-12-19, Entwurf `docs/superpowers/specs/2026-12-19-s1-1b-projekte-rechte-design.md`:
    Rollen sind global. Es gibt zwei wiederverwendbare Schemata: das Rechteschema (Rolle → Aktionen, dazu
    der Vorgabewert der Agentengrenze) und das Sichtbarkeitsschema (geordnete Stufen, je Rolle die
    strengste sichtbare Stufe; Rang 0 sieht jede Rolle). Ein Projekt nutzt je ein Schema. Mitglieder sind
    Gruppen in Rollen je Projekt. Die Ordnung bestehender Stufen ändert sich nie.
- **Aktionen:** ansehen, anlegen, bearbeiten, Transition, zustimmen, planen, Baseline setzen, Version
  abschließen, Release veröffentlichen, Workflow deployen, Migration starten, Plugin freigeben, verwalten.
- **Sichtbarkeit:**
  - Die Spalte `security_level_id` und die Rechteprüfung in SQL existieren ab Stufe 1. Nachrüsten
    hieße, jede Abfrage anzufassen.
  - In 1.0 wird Sichtbarkeit je Projekt und je Container gesetzt. Kinder erben.
  - Nachtrag 2026-12-25, Entwurf `docs/superpowers/specs/2026-12-20-s1-2a-arbeitspakete-design.md`:
    In 1.0 hat ein Kind immer genau die Stufe seines Elternteils. Gesetzt wird die Stufe am obersten Container; der ganze
    Baum folgt. Umhängen übernimmt die Stufe des neuen Elternteils und braucht „verwalten“, wenn sich dadurch Stufen
    ändern. Verliert ein Verantwortlicher dabei die Sicht auf ein Ticket, wird er dort geleert. Ändern sich
    dagegen Gruppen, Rollen, Freigaben oder Mitgliedschaften, bleibt er eingetragen, sieht das Ticket aber nicht.
  - **Strikte Vererbung:** Ein Kind ist nie restriktiver als sein Container. Ein Summenbalken enthält
    damit nie Werte, die sein Betrachter nicht sehen darf.
  - Abhängigkeiten zwischen Arbeitspaketen verschiedener Stufen im selben Projekt rechnen normal. Wer
    einen Knoten nicht lesen darf, sieht ihn anonym mit Termin. Dieses Terminleck ist bewusst und dokumentiert.
  - Abweichende Stufen je Einzelticket in der Oberfläche folgen nach 1.0.
- **Deploy-Rechte** (Workflow deployen, Migration starten, Plugin freigeben) sind eigene Rechte.
- **Agenten im Auftrag** (Nachtrag 2026-12-15, Entwurf `docs/superpowers/specs/2026-12-15-agenten-api-design.md`):
  - Ein lokaler KI-Agent handelt mit einem Token im Auftrag eines Entwicklers. Wirksam ist die
    Schnittmenge aus den Rechten des Entwicklers, dem Zuschnitt des Tokens (Projekte, Aktionen) und der
    Agentengrenze des Projekts.
  - **Agentengrenze je Projekt:** aus, nur lesen, lesen und schreiben (optional mit Aktionsliste). Das
    Rechteschema trägt einen Vorgabewert, den nur Administratoren ändern; der Projektverwalter setzt die
    wirksame Grenze und sperrt einzelne Tokens für sein Projekt. Voreinstellung überall „aus“.
  - **Harte Sperre:** Tokens im Auftrag erhalten nie zustimmen, ablehnen, Release veröffentlichen,
    Workflow deployen, Migration starten, Plugin freigeben, verwalten und Tokens verwalten. Freigaben
    und Deploys bleiben bei Menschen.
  - **Sichtbarkeit** wie beim Entwickler, dieselbe Rechteprüfung in SQL. Ein Agent sieht nie mehr als
    sein Entwickler.
  - Agenten schreiben nur in bestehende Objekte (Kommentare, Felder, Links, Anhänge, neue Tickets,
    Transitionen). Verlauf, Filter und Benachrichtigungen zeigen „Agent X im Auftrag von Y“.
  - Nachtrag 2026-12-26 (S1-7): Das Admin-Kennzeichen des Entwicklers gilt für seine Tokens nie. Der
    Projektverwalter sieht jeden Token, der sein Projekt gelesen oder durchsucht hat, und sperrt ihn dort. Wird ein
    Konto gesperrt oder sein Passwort über einen Link gesetzt, sind alle seine Tokens endgültig widerrufen. Ein Agent
    ändert und löscht nur Kommentare desselben Tokens.
- **Projektprofile** (Software, Klassisches Projekt, Hybrid, Einfach) sind Vorlagen für Navigation,
  Typen, Workflows und Standardansichten. Jeder Bereich ist je Projekt schaltbar.

## 10. Schnittstellen und Plugins

### 10.1 API

REST mit OpenAPI. Die Weboberfläche nutzt ausschließlich diese API. Sitzung für die Oberfläche,
Tokens im Auftrag und OAuth2 für Integrationen. `If-Match` und Idempotenzschlüssel wie in 3.3. Webhooks
mit Signatur, Zustell-ID, Wiederholung, Protokoll. `/api/v1`.

- **Tokens im Auftrag** (Nachtrag 2026-12-15) ersetzen die bisher vorgesehenen nicht zugeschnittenen
  Tokens. Der Entwickler schneidet jeden Token auf Projekte und Aktionen zu; Ablauf höchstens 90 Tage,
  Widerruf jederzeit, gespeichert nur als Hash. Ob ein KI-Agent oder ein Skript den Token nutzt, ändert
  am Modell nichts; beide erscheinen im Verlauf mit Namen „im Auftrag von“ ihrem Entwickler. Rechte und
  harte Sperre stehen in 9.
- Eine Ablehnung wegen fehlender Rechte nennt, ob Entwickler, Token oder Agentengrenze das Recht nicht
  enthält, ohne verborgene Objekte preiszugeben. `GET /api/v1/me` liefert die wirksamen Rechte.
- **Regeln für jeden Aufruf** (Nachtrag 2026-12-26, S1-7): Jeder Endpunkt ist für Tokens geschlossen, bis er im Code
  mit seiner Aktion gekennzeichnet ist. Ein Körper hat höchstens 2 MiB. Listen kommen in Seiten von 50, höchstens 100
  Einträgen, die Suche höchstens 200. `GET /api/v1/openapi.json` liefert die Beschreibung (`docs/api/openapi.json`);
  ein Test vergleicht sie mit dem Code.
- **MCP-Server:** ProTrack liefert einen MCP-Server für lokale Agenten mit. Er läuft auf dem Rechner
  des Entwicklers und übersetzt Werkzeuge auf Aufrufe dieser API, ohne eigene Logik und ohne eigene
  Rechteprüfung.

### 10.2 Plugin-Modell

Kein fremder Code läuft im Kernprozess oder in der Sitzung des Benutzers.

| Stufe | Läuft wo | Geeignet für | In 1.0 |
|---|---|---|---|
| 1. Integration | eigener Dienst außerhalb | Chat, CI, Synchronisation, Workflow-Aktionen | ja |
| 2. UI-Erweiterung | Browser, Sandbox-iframe | Panels, Widgets, Feld-Darstellung, Projektseiten | ja |
| 3. Server-Hook | WASM im Kernprozess | Validierung, berechnete Felder | nein |

- **Manifest:** Name, Version, API-Version, angeforderte Rechte, Erweiterungspunkte, Webhook-Abos, eigene
  Typen und Felder. Der Administrator bestätigt die Rechte.
- **Rechteprüfung:** Jeder Aufruf gilt nur in der Schnittmenge aus Plugin-Rechten und Rechten des
  handelnden Benutzers. Zeitgesteuerte Aufrufe laufen als System-Principal ohne Schreibrecht auf
  Sichtbarkeit, Mitgliedschaften und Geheimnisse.
- **Updates** mit zusätzlichen Rechten bleiben inaktiv, bis der Administrator die Differenz bestätigt.
- **Signatur** der Pakete ist Pflicht. Unsigniert nur über einen Schalter, der standardmäßig aus ist.
- **UI-Sandbox:**
  - iframe mit `sandbox="allow-scripts"`, ohne `allow-same-origin`. Der Inhalt läuft in einer opaken Origin.
  - Plugin-Dateien werden mit dem Antwort-Header `Content-Security-Policy: sandbox allow-scripts`
    ausgeliefert, von einem Pfad ohne Cookies. Auch ein direkter Aufruf der Datei läuft damit nie in der
    Origin der Anwendung.
  - Eine eigene Domain für Plugin-Dateien ist ab Stufe M empfohlen, für Kleininstallationen nicht nötig.
    Version 2 verlangte sie immer; das hätte jede Compose-Installation um Subdomain und Zertifikat erweitert.
  - API-Zugriff nur mit kurzlebigem Token, gebunden an das angezeigte Ticket oder Projekt.
  - Nachrichtenbrücke mit festem, versioniertem Schema.
- **Erweiterungspunkte Oberfläche:** Ticket-Seitenleiste, Ticket-Reiter, Projekt-Navigation,
  Board-Karten-Zusatz, Feld-Editor, Admin-Seite, Aktionsmenü.
- **Erweiterungspunkte Server:** Workflow-Aktion (asynchron, im Editor als Service Task wählbar), Reaktion
  auf Events über Webhooks, eigene Typen und Felder.
- **Plugin-Daten:** Schlüssel-Wert-Speicher mit Obergrenze, Eigenschaften an Tickets in eigenem Namensraum.
- **Deinstallation** entfernt Abos und Erweiterungspunkte und fragt nach dem Verbleib der Daten.
- **Referenz-Plugin** im Repository (Chat-Benachrichtigung mit Ticket-Panel) läuft in der CI gegen jede Version.

### 10.3 Mitgelieferte Integrationen

| Funktion | Läuft als | Ab |
|---|---|---|
| Git-Anbindung (GitHub, GitLab, Gitea) | Modul im Prozess; signierte JSON-Webhooks mit Größengrenze | Stufe 4 |
| CSV-Import | kurzlebiger Kindprozess mit Speicher- und Zeitlimit | Stufe 3 |
| Jira-Import | kurzlebiger Kindprozess; in Stufe L als getrennter Job | Stufe 3 |
| E-Mail-Versand | Modul im Prozess über SMTP | Stufe 1 |
| E-Mail-Eingang | Abruf im Prozess, MIME-Parsing stapelweise im Kindprozess | Stufe 4 |
| MS-Project-Austausch | Kindprozess | nach 1.0 |

Kein zusätzlicher Dauerdienst in Stufe S und M.

### 10.4 E-Mail-Integration (Teil von 1.0)

**Versand (Stufe 1, Ausbau in Stufe 3):**

- Benachrichtigungen bei Zuweisung, Erwähnung, Statuswechsel, Kommentar, Freigabe-Anforderung.
- Einstellungen je Benutzer und Projekt: sofort, Sammelmail, aus. Beobachten und Abbestellen je Ticket.
- Jede Mail trägt einen signierten Antwort-Schlüssel in der Absenderadresse und passende
  `Message-ID`/`References`-Kopfzeilen, damit Mailprogramme den Verlauf je Ticket bündeln.

**Eingang (Stufe 4):**

- Abruf über IMAP oder Annahme über eine Weiterleitungsadresse. Je Projekt eine oder mehrere Adressen.
- **Antwort auf eine Benachrichtigung** wird Kommentar am Ticket. Die Zuordnung läuft über den
  signierten Antwort-Schlüssel, nicht über den Betreff.
- **Neue Mail an eine Projektadresse** erzeugt ein Ticket: Betreff als Titel, Text als Beschreibung,
  Anhänge als Dateien. Typ, Verantwortlicher und Felder kommen aus Regeln je Adresse.
- **Absender:** Bekannte Benutzer handeln mit ihren Rechten. Unbekannte Absender werden je Projekt
  abgelehnt oder als „externer Melder" geführt, mit Rechten nur auf das eigene Ticket.
- **Schutz:** Größen- und Anhangsgrenzen, Erkennung von Mail-Schleifen und automatischen Antworten,
  Ratenbegrenzung je Absender, Bereinigung von HTML. SPF- und DKIM-Ergebnis des annehmenden Servers wird
  ausgewertet; ohne gültiges Ergebnis gilt der Absender als unbekannt, auch wenn die Adresse passt.
- MIME-Parsing läuft im Kindprozess (10.3). Die Anwendung sieht nur ein größenbeschränktes Ereignis.

### 10.5 Jira-Import (Teil von 1.0, Stufe 3)

Der Import ist für den eigenen Umstieg nötig und für jeden späteren Nutzer die Einstiegshürde.

- **Quelle:** Jira-REST-API (Cloud und Data Center) mit Token. Ein Dateiexport ist Rückfall.
- **Umfang:** Projekte, Vorgangstypen, Vorgänge mit Hierarchie (Epic, Vorgang, Unteraufgabe), Status,
  freie Felder, Kommentare, Anhänge, Verknüpfungen, Sprints, Versionen, Komponenten, Benutzer, Historie
  als Protokolleinträge.
- **Versionen:** Jira kennt nur eine Ebene. Jede Jira-Version wird eine ProTrack-Version;
  „Lösungsversion" wird „behoben in", „betrifft Version" wird „betroffen von". Der Assistent schlägt
  Releases vor, indem er Versionen nach Haupt- und Nebennummer bündelt (`2.0.0-rc.1`, `2.0.0`, `2.0.1`
  ergeben Release 2.0). Der Admin bestätigt oder ordnet um.
- **Zuordnung vor dem Lauf:** Der Assistent zeigt Vorgangstypen, Status, Felder und Benutzer aus Jira und
  schlägt Ziele in ProTrack vor. Fehlende Typen und Felder legt er auf Wunsch an. Workflows werden
  nicht übernommen: Jira-Workflows sind kein BPMN. Stattdessen entsteht je Typ ein einfacher Workflow
  aus den vorgefundenen Status, den der Admin danach anpasst.
- **Probelauf** mit Bericht: Anzahl je Typ, nicht zuordenbare Werte, zu große Anhänge.
- **Wiederholbar:** Jeder importierte Datensatz merkt sich seine Jira-ID. Ein zweiter Lauf aktualisiert
  statt zu verdoppeln. Das erlaubt einen Parallelbetrieb mit Nachziehen bis zum Stichtag.
- **Schlüssel bleiben erhalten:** `PROJ-123` aus Jira bleibt `PROJ-123`. Alte Jira-Links lassen sich
  über eine Weiterleitungstabelle auflösen.
- **Planungsdaten:** Start- und Fälligkeitsdatum werden übernommen. Abhängigkeiten aus Verknüpfungen
  vom Typ „blockiert" werden als Ende-Anfang vorgeschlagen, nicht stillschweigend angelegt.
- Der Import läuft über die öffentliche API mit einem Import-Principal, in Stapeln, fortsetzbar.

## 11. Betrieb und Skalierung

### 11.1 Größenstufen und Nachweis

| Stufe | Benutzer | Aufbau | Nachweis |
|---|---|---|---|
| S | 1–50 | Docker Compose: Anwendung + PostgreSQL; 2 vCPU, 4 GB RAM | Version 1.0 |
| M | 50–1 000 | wie S, dazu Reverse Proxy, Backup, Monitoring; 4 vCPU, 8–16 GB | Version 1.0 |
| L | 1 000–10 000 | 2–4 Anwendungsknoten, PostgreSQL mit Replik, S3-Ablage, Valkey; Helm | Ausbau nach 1.0 (vom Auftraggeber bestätigt) |

Die Richtwerte sind Schätzungen. Verbindlich werden sie durch das Lastprofil.

**Was „trägt 10 000" in Version 3 bedeutet:** Die Architektur enthält ab Stufe 0 alles, was Stufe L
voraussetzt und sich nicht nachrüsten lässt: zustandslose Anwendung, Rechte in SQL, Tabellenteilung,
Zeilenbudget, Outbox, Minutenraster. Was fehlt, ist Betriebsumgebung (Cluster, Valkey, Helm) und der
Lastnachweis am Zielvolumen. Es gibt keinen bekannten Piloten mit 10 000 Benutzern. Deshalb bestimmt
Stufe L die Architektur, aber nicht den Termin von 1.0.

### 11.2 Lastprofil ab Stufe 0

- Datenbestand für M: Größenordnung 0,5 bis 1 Mio. Tickets. Für die Architekturgrenze zusätzlich ein
  Einzeltest mit 1 Mio. offenen Tickets (Entscheidung 5.5).
- Ein „heißes" Projekt mit vielen Bearbeitern und großem Abhängigkeitsnetz (Netzlimit 6.2).
- **Budgets:** 95. und 99. Perzentil je Kernoperation, Sperrwartezeit, Rückstand der Outbox. Zahlen setzt
  Stufe 0 nach der ersten Messung. Danach sind sie Freigabekriterium jeder Stufe.

### 11.3 Sicherung und Betrieb

- Tägliche Sicherung als Standard, Point-in-Time-Recovery dokumentiert. Datenbank und Dateiablage auf
  gemeinsamen Wiederherstellungspunkt.
- Wiederherstellung wird vor 1.0 geprobt.
- Ein Container-Image, Compose-Datei. Konfiguration über Umgebungsvariablen. Einrichtungsassistent.
- Admin-Seite mit Systemzustand, Vorfallsliste und Auftragsrückstand.
- Engine-Upgrade: ein Prozess migriert das Engine-Schema.

## 12. Sicherheit und Datenschutz

- Rechteprüfung serverseitig in SQL.
- Rich Text serverseitig bereinigt, strenge Content Security Policy.
  - Nachtrag 2026-12-25, Entwurf `docs/superpowers/specs/2026-12-20-s1-2a-arbeitspakete-design.md`: Beschreibung
    und Kommentar sind Markdown. Beim Schreiben entsteht daraus HTML nach einer Positivliste; gespeichert wird beides.
- Workflows: eigener Ausdrucksprüfer, geschützte Felder, keine Skripte.
- Plugins: Abschnitt 10.2. Fremde Dateiformate nur im Kindprozess.
- Geheimnisse verschlüsselt, rotierbar. Ratenbegrenzung. Audit-Log für administrative Aktionen.
- DSGVO in 1.0: Benutzer löschen mit Pseudonymisierung in der Historie, Export der eigenen Daten.
- Prüfung der Abhängigkeiten auf Schwachstellen, SBOM je Release.

## 13. Lizenz

**Entschieden (Auftraggeber, 2026-12-01):** Kern unter **AGPL-3.0**. Plugin-SDK, API-Beschreibung und
Manifest-Schema unter **Apache-2.0**.

**Zu prüfen vor Stufe 4:** bpmn-js trägt eine MIT-ähnliche Lizenz mit der Auflage, dass das
bpmn.io-Wasserzeichen sichtbar bleibt. Die Vereinbarkeit mit AGPL-3.0 braucht eine juristische Prüfung.
Der volle Editor kommt erst in Stufe 4. Die Prüfung wird in Stufe 0 beauftragt und muss vor Beginn von
Stufe 4 abgeschlossen sein. Ausweichweg bei Konflikt: Editor auf diagram-js (MIT) selbst bauen. Flowable, Spring (Apache-2.0) und SVAR React Gantt (MIT-Kern) sind vereinbar.

**Entschieden (Auftraggeber, 2026-12-25, E8):** Die juristische Prüfung entfällt. Grundlage sind die Antwort von
Camunda und eine Zusatzerlaubnis nach Abschnitt 7 der AGPL-3.0 für die Verbindung mit bpmn-js; Bedingungen in
`docs/auftraege/2026-12-lizenzpruefung-bpmn-js.md`.

## 14. Qualität

- Testgetriebene Entwicklung. Unit, Modul-Integration mit echter PostgreSQL, Ende-zu-Ende mit Playwright.
- Modulgrenzen, Tabellenbesitz und Leseviews im Build geprüft.
- **Terminrechnung:** Der Rechenkern ist eine reine Funktion. Property-basierte Tests (keine Zyklen,
  Vorgänger vor Nachfolger, Idempotenz), Vergleich mit Referenzplänen aus MS Project.
- **Workflow:** Pfadtests je Vorlage, Testfälle je Profilregel und je abgelehnter Ausdrucksform, Tests der
  Status-Invariante unter Nebenläufigkeit.
- **Plugins:** Sandbox-Tests, darunter der direkte Aufruf einer Plugin-Datei.
- Lasttests gegen das Lastprofil als Freigabekriterium jeder Stufe.
- Architektur-Dokumentation nach arc42, Entscheidungen als ADRs.
- Übersetzungsgerüst ab Stufe 1: kein Text fest im Code. Erste Sprache Deutsch, Englisch in Stufe 4.
- WCAG 2.1 AA als Ziel für 1.0; die gleichwertige Tabellenansicht des GANTT für Screenreader gehört dazu.

## 15. Umsetzungsstufen

Geschnitten für ein Team von 2 bis 5 Personen mit KI-Unterstützung. Jede Stufe liefert ein benutzbares
Produkt. Ab Stufe 1 nutzt das Team ProTrack für die eigene Entwicklung.

| Stufe | Inhalt | Beweist |
|---|---|---|
| **0 Nachweise und Fundament** | Modultabellen und Leseviews; Rechteprüfung in SQL; Übersetzungsgerüst; Lastprofil. Spikes: Laufzeit-Varianten A und B mit Entscheidung nach Regel (5.5); eigener Ausdrucksprüfer; Rechenkern mit Netzlimit (6.2); GANTT-Darstellung mit 5 000 Arbeitspaketen; Versionskombination Flowable/Spring/JDK. Lizenzprüfung bpmn-js beauftragen | Status-Invariante, Rechenlatenz und Architekturgrenze tragen, bevor Funktionen entstehen |
| **1 Kern-Tracker** | Projekte, Rollen, lokale Konten; feste und freie Typen mit Fähigkeiten und freien Feldern; `StatusProjector`, einfache Workflows mit Vorlagen und Listen-Editor, Migrationsauftrag, Vorfallsliste; Kanban-Board, Tabelle, Filter-Baukasten; REST-API mit Tokens im Auftrag; MCP-Server für lokale Agenten; Benachrichtigungen in der Anwendung und per E-Mail | alltagstauglicher Tracker auf getrennten Modultabellen; Eigennutzung beginnt |
| **2 Gemeinsame Datenbasis** | Planeintrag, Projektkalender, Abhängigkeit Ende-Anfang, Rechenkern, GANTT mit Bedienung und Rückgängig, Meilensteine, Rollup, Gliederungsnummer; Backlog, Sprints, abgeleitete Termine; Releases und Versionen mit Zuordnung, Release-Meilenstein im GANTT; Akzeptanztest Bedienbarkeit | **Kernnutzen:** Board, Sprint und GANTT arbeiten auf denselben Daten |
| **3 Planung und Team-Praxis** | übrige Abhängigkeitsarten, Versatz, Einschränkungen, kritischer Pfad; Ist-Daten und Soll-Ist; eine Baseline; Zuweisungen, Auslastung, Abwesenheitswarnung; Freigaberegeln; Burndown, Velocity; Release- und Versionsmanagement vollständig (Versions-API für Pipelines, Version abschließen, Änderungsprotokoll, Übersicht, Terminwarnung, Burnup, Veröffentlichen); Jira-Import und CSV-Import; E-Mail-Einstellungen und Sammelmail; OIDC, Zwei-Faktor | produktiver Einsatz mit verbindlicher Terminsteuerung; eigener Umstieg von Jira |
| **4 BPMN-Editor und Erweiterbarkeit** | bpmn-js-Editor im Profil, Timer-Boundarys, Aktionskatalog; Plugin-Stufe 1 und 2 mit Manifest, Signatur, Referenz-Plugin; Git-Anbindung mit Versionen aus Tags und „behoben in" aus Commits; E-Mail-Eingang; Englisch; DSGVO-Funktionen; Wiederherstellungsprobe; Lastfreigabe Stufe M | **Version 1.0** |

**Ausbau nach 1.0**, in vier unabhängigen Strängen. Die Reihenfolge richtet sich nach den ersten Nutzern:

| Strang | Inhalt |
|---|---|
| Großbetrieb | Cluster, Valkey, Helm, LDAP, Lastnachweis Stufe L mit 10 000 Benutzern |
| PMO | mehrere Baselines, Portfolio-Roadmap mit Kennzahlen, lose projektübergreifende Kopplung, MS-Project-Austausch, Personenkalender in der Rechnung, aufwandsgesteuerte Rechnung, Leitfaden Parallellauf |
| Workflow | parallele Gateways, Call Activities, Message-Events, jeweils mit Regel und Test für die Status-Invariante |
| Abfrage und Oberfläche | PQL-Textsprache, Suchtabellen, Sichtbarkeit je Ticket, Dashboards, berechnete Felder, Kalenderansicht, weitere Berichte |

### 15.1 Arbeiten mit 2 bis 5 Personen und KI-Unterstützung

- **Parallelisierung:** Die Modultabellen (3.2) erlauben, dass Personen an `workflow`, `planning` und
  `agile` arbeiten, ohne sich im Schema zu begegnen. Ab Stufe 2 laufen Planung und agile Funktionen
  nebeneinander; in Stufe 3 ist der Jira-Import ein eigenes Arbeitspaket.
- **KI-Unterstützung braucht harte Leitplanken**, sonst wächst Code schneller als Verständnis:
  Modulgrenzen und Tabellenbesitz im Build, Tests vor Code, Property-Tests für den Rechenkern,
  Entscheidungen als ADRs, jede Änderung durch einen Menschen geprüft.
- **Sicherheitskritische Teile** (Ausdrucksprüfer, `StatusProjector`, Rechte in SQL, Plugin-Sandbox,
  E-Mail-Eingang) erhalten immer eine menschliche Prüfung und eigene Angriffstests.
  - Nachtrag 2026-12-25 (E-S1-1): Ab S1-2a folgt die menschliche Prüfung nach dem Merge. Vor dem Merge stehen grüner
    Gesamtlauf, grünes `tb-ci` und die Prüfung durch einen Claude-Agenten.
- **Eigennutzung** ist das wichtigste Korrektiv: Was das Team selbst täglich stört, wird vor neuen
  Funktionen behoben.

## 16. Risiken

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Umfang übersteigt ein kleines Team | kein Release | fünf Stufen bis 1.0, Ausbau getrennt, Beweis des Kernnutzens schon in Stufe 2 |
| Stufe 3 ist durch Jira-Import sowie Release- und Versionsmanagement die größte Stufe | Verzug vor 1.0 | Jira-Import als eigenes, parallel bearbeitbares Arbeitspaket; Stufe 3 in zwei Lieferungen teilbar (Planung, dann Import und Release) |
| E-Mail-Eingang als Angriffsfläche | Spam-Tickets, gefälschte Absender | Antwort-Schlüssel, SPF/DKIM-Auswertung, Grenzen, Kindprozess, Standard „unbekannte Absender ablehnen" |
| Jira-Import trifft auf stark angepasste Instanzen | unvollständige Übernahme | Probelauf mit Bericht, wiederholbarer Lauf, eigener Umstieg als erster Testfall |
| 1.0 ohne Nachweis für 10 000 Benutzer | Großinstallationen müssen auf den Strang Großbetrieb warten | vom Auftraggeber akzeptiert; nicht nachrüstbare Teile ab Stufe 0 |
| Enges BPMN-Profil enttäuscht spätere Nutzer | „kein echtes BPMN" | offen benannt (5.4), Ausbaupfad; vom Auftraggeber für 1.0 bestätigt |
| Laufzeit-Variante B führt zu zwei Speicherorten | Abweichungen | gemeinsame Bausteine, Abgleich, Entscheidung nur nach Messregel |
| Status-Invariante bricht | falsche Boards | ein Token per Konstruktion, Projector, geschützte Felder, Abgleich |
| Produkt wirkt als „Jira mit GANTT" | Projektleiter lehnen ab | Minutenraster, Ist-Daten, Baseline, Auslastung in Stufe 3; PMO-Strang |
| Rechenmodus „feste Dauer", keine Personenkalender | Kritik erfahrener Planer | Grenze offen benannt, Aktion „um Abwesenheit verschieben", PMO-Strang |
| GANTT-Bibliothek ändert Lizenz oder reicht nicht | Nacharbeit | Adapter, Rechnung im Server |
| Lizenzkonflikt bpmn-js mit AGPL | Editor neu bauen | Prüfung vor Stufe 4; einfacher Editor ist unabhängig davon |

## 17. Dem Umsetzer überlassen

Paketstruktur, Tabellen- und Indexnamen, Form der Leseviews, UI-Komponentenbibliothek und Design,
Rich-Text-Editor, Format des Manifests und der Nachrichtenbrücke, Engine-API für Wiedereröffnen und
Migration, konkrete Zahlen der Lastbudgets und des Netzlimits nach Messung.

## 18. Getroffene Annahmen (eigene Festlegungen, bitte prüfen)

1. Workflow-Laufzeit: Variante A oder B entscheidet die Messung in Stufe 0 nach der Regel in 5.5.
2. Personenkalender rechnen in 1.0 nicht.
3. Eine Baseline je Projekt in 1.0.
4. Projektübergreifende Abhängigkeiten, Portfolio und MS-Project-Austausch nach 1.0.
5. Sichtbarkeit in 1.0 je Projekt und Container mit strikter Vererbung.
6. Abfragen in 1.0 über Filter-Baukasten; PQL-Textsprache danach.
7. Erste Sprache Deutsch, Englisch in Stufe 4.
8. Jira-Import liegt in Stufe 3, E-Mail-Eingang in Stufe 4, E-Mail-Versand ab Stufe 1.
9. Jira-Workflows werden nicht übernommen; je Typ entsteht ein einfacher Workflow aus den Status.
10. Unbekannte E-Mail-Absender werden standardmäßig abgelehnt.
11. PostgreSQL einzige Datenbank. Eine Instanz, eine Organisation. „ProTrack" ist Arbeitstitel.
12. Eine Version gehört zu höchstens einem Release; das Release ist optional. Korrekturversionen bleiben beim ursprünglichen Release.
13. Ein Ticket ist für genau ein Release geplant, kann aber in mehreren Versionen behoben sein.
14. Standard-Nummerierung ist Semantic Versioning, je Projekt änderbar.
15. Versionen entstehen vorrangig automatisch (Pipeline-API, Git-Tag); Handpflege ist Rückfall.

## 19. Entscheidungen des Auftraggebers

| Datum | Entscheidung |
|---|---|
| 2026-12-01 | Lösungsweg: eigener Kern, modularer Monolith, eingebettete BPMN-Engine |
| 2026-12-01 | Lizenz: AGPL-3.0 für den Kern |
| 2026-12-02 | Version 1.0 mit Nachweis bis 1 000 Benutzer reicht; Stufe L folgt danach |
| 2026-12-02 | Enges BPMN-Profil für 1.0 (kein paralleler Ablauf, keine Teilprozesse) |
| 2026-12-02 | Team: 2 bis 5 Personen mit KI-Unterstützung |
| 2026-12-02 | Erster Nutzer: das eigene Team |
| 2026-12-02 | E-Mail-Integration, Releaseplanung und Jira-Import gehören zu 1.0 |
| 2026-12-02 | Versionsmanagement gehört zu 1.0. Release ist das größere Ziel, Versionen entstehen auf dem Weg |
| 2026-12-02 | Version ohne Release erlaubt; Versionen entstehen automatisch aus Pipeline oder Git-Tag |
| 2026-12-15 | Agenten-API (Entscheidungsregister E-AG-1 bis E-AG-4): Lokale KI-Agenten arbeiten im Auftrag eines Entwicklers über `/api/v1` und schreiben nur in bestehende Objekte (E-AG-1). Je Projekt gilt eine Agentengrenze, Voreinstellung „aus“ (E-AG-2). Gebaut wird mit Tokens im Auftrag in derselben API und einem dünnen MCP-Server; Freigaben und Deploys bleiben bei Menschen (E-AG-3). Persönliche Tokens ohne Zuschnitt entfallen; jeder Token außer der Anmelde-Sitzung ist zugeschnitten und im Auftrag (E-AG-4) |
| 2026-12-18 | Konten und Sitzung (S1-1a): Konten entstehen per Einladungslink des Administrators (einmal nutzbar, 7 Tage gültig). Bis S1-1b gilt ein globales Admin-Kennzeichen, danach das Recht „verwalten“ auf Systemebene. Die Sitzung der Oberfläche liegt in PostgreSQL; Sperre und Passwort über Link beenden alle Sitzungen des Kontos, das eigene Passwort zu ändern beendet die anderen (die eigene erhält eine neue ID) |
| 2026-12-19 | Rechte und Sichtbarkeit (S1-1b): Rollen sind global. Zwei wiederverwendbare Schemata, das Rechteschema (Rolle → Aktionen, Vorgabewert der Agentengrenze) und das Sichtbarkeitsschema (geordnete Stufen, je Rolle die strengste sichtbare Stufe, Rang 0 sieht jede Rolle); ein Projekt nutzt je eines. Mitglieder sind Gruppen in Rollen je Projekt. Die Ordnung bestehender Stufen ändert sich nie |
| 2026-12-25 | Arbeitspakete (S1-2a): Geltungsbereich und Regeln freier Typen (4.2), Handelnder und Auslöser in der Historie (4.4), eine Stufe je Baum (9), Markdown mit bereinigtem HTML (12), Prüfung nach dem Merge (15.1, E-S1-1), Lizenz bpmn-js (13, E8) |
| 2026-12-26 | Tokens im Auftrag (S1-7 Teil 1): Modul `platform` und Besitz der Tokens (3.2), Umfang des Idempotenzschlüssels (3.3), Admin-Kennzeichen, Projektsperre und Widerruf (9), geschlossene Endpunkte, Grenzen und OpenAPI (10.1) |

## 20. Offene Punkte und nächster Schritt

Das Konzept ist abgeschlossen. Vier Punkte bleiben bewusst offen, weil sie sich nicht am Schreibtisch
entscheiden lassen:

| Punkt | Wird geklärt durch | Wann |
|---|---|---|
| Zeitrahmen | Auftraggeber, nach Aufwandsschätzung je Stufe | vor Beginn Stufe 1 |
| Workflow-Laufzeit, Variante A oder B (5.5) | Messung mit vorab festgelegter Regel | Stufe 0 |
| Netzlimit der Terminrechnung und Lastbudgets (6.2, 11.2) | Messung | Stufe 0 |
| Vereinbarkeit bpmn-js mit AGPL-3.0 (13) | entschieden ohne juristische Prüfung (E8, 2026-12-25); ADR zu den Bedingungen | vor Stufe 4 |

Alle Aussagen zu Rechenzeiten, Engine-Last und Hardware in diesem Dokument sind Schätzungen. Keine davon
ist gemessen.

**Nächster Schritt:** Umsetzungsplan für Stufe 0 (Fundament und Spikes) mit Aufgaben, Reihenfolge und
Abnahmekriterien je Spike.

## Quellen

- Flowable Engine, Releases und Lizenz: https://github.com/flowable/flowable-engine/releases
- bpmn.io-Lizenz, Wasserzeichen: https://forum.bpmn.io/t/license-questions/85
- SVAR React Gantt, Lizenzen: https://svar.dev/react/gantt/pricing
- Camunda 7 Community, End of Life: https://forum.camunda.io/t/camunda-7-community-end-of-life-eol-clarification/60208
- Erste Experten-Runde: `docs/review/protokoll.md`
- Diskussion mit Gemini (agy): `docs/review-v3/g1-agy.md`, `g2-claude.md`, `g2-agy.md`, `protokoll.md`
