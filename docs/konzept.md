# ProTrack – Technisches Konzept

Stand: 2026-12-01 · Status: Konzept, Lizenz entschieden (AGPL-3.0) · Arbeitstitel „ProTrack"

## 1. Absicht

ProTrack ist ein freies, quelloffenes Projektmanagement-Werkzeug zum Selbsthosten. Es deckt zwei
Arbeitswelten in einem System ab:

- **Entwicklung:** Bug-Tracking, feingranulare technische Tasks, Kanban, Scrum mit Backlog und Sprints.
- **Klassisches Projektmanagement:** GANTT, Abhängigkeiten, Meilensteine, Terminplanung, Auslastung, Portfolio.

**Warum:** In Jira ist Projektmanagement ein Aufsatz. Terminplanung, Abhängigkeiten und GANTT kommen
über Zusatzprodukte und Plugins und wirken zusammengestückelt. ProTrack behandelt Projektmanagement
als Kernfunktion. Es gibt ein einziges Datenmodell für alle Arbeitspakete. Board, Backlog, Sprint,
GANTT und Roadmap sind Sichten auf dieselben Daten.

### 1.1 Ziele

1. Ein gemeinsames Arbeitspaket-Modell für Entwicklung und Projektmanagement.
2. Terminplanung im Kern: Abhängigkeiten, kritischer Pfad, Baselines, Meilensteine, Auslastung.
3. Feste und frei definierbare Ticket-Typen mit eigenen Feldern.
4. Workflows je Ticket-Typ nach BPMN 2.0, ausgeführt von einer echten Process Engine.
5. Mehrere Projekte mit getrennten Benutzergruppen, Rollen und Rechten.
6. Erweiterbar durch Plugins, die den Kern nicht destabilisieren können.
7. Betrieb von 1 bis 10 000 Benutzern mit derselben Software.
8. Free und Open Source, ohne „Open Core"-Funktionssperren.

### 1.2 Nicht-Ziele (Version 1)

- Kostenrechnung, Budgetierung, Zeiterfassung mit Abrechnung (später als Plugin).
- Wiki und Dokumentenmanagement (später als Plugin oder Integration).
- Mandantenfähiges SaaS mit mehreren Organisationen je Instanz. Eine Instanz gehört einer Organisation.
- Automatischer Ressourcenabgleich (Leveling). Version 1 zeigt Überlast, löst sie aber nicht automatisch.
- Native Mobile-Apps. Die Weboberfläche ist responsiv.

### 1.3 Anti-Ziele

- Projektmanagement als nachträglicher Aufsatz. GANTT und Board dürfen nie auseinanderlaufende Daten zeigen.
- Plugins im Kernprozess mit vollem Zugriff. Ein fehlerhaftes Plugin darf die Instanz nicht bremsen.
- Konfigurationshölle. Wer nur ein Kanban-Board will, sieht kein BPMN und keine Schemata.
- Kleininstallation, die fünf Dienste braucht. Minimum ist Anwendung plus Datenbank.

## 2. Lösungswege

| | A. Eigener Kern + eingebettete BPMN-Engine | B. Eigener Kern + eigene Engine | C. Auf OpenProject aufbauen |
|---|---|---|---|
| Stack | Kotlin, Spring Boot, Flowable, PostgreSQL | Go oder Rust, ein Binary, SQLite/PostgreSQL | Ruby on Rails (Fork oder Plugins) |
| BPMN 2.0 | vollständige, erprobte Engine (ProTrack-Profil regelt Status-Elemente, Abschnitt 5.3) | nur Teilmenge, Eigenbau | nicht vorhanden |
| Betrieb klein | App + DB; Anwendung allein etwa 1 GB RAM, Host gesamt 4 GB | minimal | mittel |
| Risiko | JVM-Speicherbedarf | Engine-Korrektheit (Timer, parallele Gateways, Migration) | fremdes Datenmodell, Plugins im Kernprozess |

**Gewählt: A** (Entscheidung des Auftraggebers am 2026-12-01). BPMN ist harte Anforderung. Eine fertige
Engine entfernt das größte Einzelrisiko. Weg B würde Monate in den Engine-Bau stecken. Weg C liefert
schnell GANTT und Boards, verfehlt aber BPMN, freie Typen und Plugin-Isolation.

## 3. Architektur

### 3.1 Stil: modularer Monolith

Eine deploybare Anwendung mit hart getrennten Modulen. Gründe:

- Kleininstallation bleibt ein Prozess plus Datenbank.
- 10 000 Benutzer sind für einen horizontal skalierten Monolithen unkritisch (Abschnitt 11).
- Modulgrenzen werden im Build geprüft (Spring Modulith, ArchUnit). Ein Modul lässt sich später
  herauslösen, falls nötig.
- Eingebettete Engine und Fachdaten teilen eine Datenbank-Transaktion. Statuswechsel und
  Ticket-Änderung sind atomar.

```mermaid
flowchart TB
  subgraph Client
    SPA[Web-App React/TypeScript]
    PUI[Plugin-UI in Sandbox-iframes]
  end
  subgraph App[ProTrack-Anwendung, zustandslos]
    API[REST-API + SSE]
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
    BUS[interner Event-Bus + Outbox]
  end
  DB[(PostgreSQL)]
  OBJ[(Dateiablage: lokal oder S3)]
  EXT[externe Plugins / Integrationen]
  SPA --> API
  PUI --> API
  API --> Module
  Module --> BUS
  Module --> DB
  FILE --> OBJ
  BUS -- Webhooks --> EXT
  EXT -- REST/OAuth2 --> API
```

### 3.2 Module

| Modul | Aufgabe |
|---|---|
| `identity` | Benutzer, Gruppen, Anmeldung (lokal, OIDC, LDAP), API-Tokens |
| `project` | Projekte, Projektvorlagen, Rollen, Berechtigungsschemata, Projektprofil |
| `workitem` | Arbeitspakete, Typen, Felder, Hierarchie, Verknüpfungen, Kommentare, Historie |
| `workflow` | BPMN-Deployment, Prozessinstanzen, Status-Abbildung, Aktionen, Migration |
| `planning` | Abhängigkeiten, Terminrechnung, Kalender, Baselines, Auslastung, Portfolio |
| `agile` | Boards, Backlog, Rangfolge, Sprints, Berichte |
| `query` | Abfragesprache PQL, gespeicherte Filter, Volltextsuche |
| `notification` | In-App, E-Mail, Abos, Erwähnungen |
| `plugin-host` | Manifest, Installation, Rechte, Webhook-Zustellung, WASM-Laufzeit, UI-Erweiterungspunkte |
| `attachment` | Datei-Upload, Ablage, Vorschau |

Regeln: Module sprechen nur über veröffentlichte Schnittstellen und Domain-Events miteinander. Kein
Modul liest Tabellen eines anderen. Events landen in einer Outbox-Tabelle in derselben Transaktion.
Daraus speisen sich Webhooks, Benachrichtigungen, Suchindex und Echtzeit-Updates.

### 3.3 Technologie-Stack

| Schicht | Wahl | Begründung |
|---|---|---|
| Sprache/Laufzeit | Kotlin auf aktuellem LTS-JDK | Flowable ist eine Java-Bibliothek; Kotlin senkt Boilerplate |
| Framework | Spring Boot 4, Spring Modulith | Flowable 8 setzt Spring Boot 4 voraus |
| Process Engine | Flowable 8 (Apache 2.0), eingebettet | BPMN 2.0, Timer, Instanz-Migration, ausgereift |
| Datenbank | PostgreSQL (einzige unterstützte DB) | JSONB, Volltext, `ltree`, `SKIP LOCKED`, `LISTEN/NOTIFY` |
| Schema-Migration | Flyway | versionierte, geprüfte Migrationen |
| Frontend | React, TypeScript, Vite, TanStack Query | großes Ökosystem, bpmn-js und GANTT-Bibliotheken verfügbar |
| Workflow-Editor | bpmn-js | De-facto-Standard; Lizenzauflage siehe Abschnitt 13 |
| GANTT-Darstellung | SVAR React Gantt (MIT-Kern) hinter eigenem Adapter | Terminrechnung liegt ohnehin im Server; Bibliothek ist austauschbar |
| Echtzeit | Server-Sent Events | einfacher als WebSocket, reicht für Push vom Server |
| Suche | PostgreSQL-Volltext; OpenSearch optional für Großinstallation | kein Zusatzdienst im Kleinbetrieb |
| Cache/Pub-Sub | keiner im Kleinbetrieb; Valkey optional im Cluster | Anti-Ziel „fünf Dienste" |
| Hintergrundjobs | Flowable Async Executor + Outbox-Worker auf PostgreSQL | kein zusätzlicher Broker |
| Dateiablage | lokales Dateisystem oder S3-kompatibel | Cluster braucht gemeinsame Ablage |
| Beobachtbarkeit | OpenTelemetry, Micrometer, strukturierte Logs | Standard |

SQLite wird bewusst nicht unterstützt. Eine einzige Datenbank hält Testmatrix und Abfragecode klein.

## 4. Datenmodell

### 4.1 Arbeitspaket (WorkItem) als einzige Einheit

Epic, Story, Bug, Task, Phase, Meilenstein und jeder frei definierte Typ sind dieselbe Entität. Der
Typ bestimmt Felder, Workflow und Verhalten.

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
  WORK_ITEM ||--o{ ASSIGNMENT : ressourcen
  PROJECT ||--o{ BASELINE : sichert
  BASELINE ||--o{ BASELINE_ENTRY : enthält
  WORK_ITEM_TYPE ||--o{ WORKFLOW_BINDING : gebunden_über
  PROJECT ||--o{ WORKFLOW_BINDING : gilt_in
  WORKFLOW_DEFINITION ||--o{ WORKFLOW_BINDING : steuert
```

`workflow_binding` ordnet einem Paar aus Projekt und Typ eine Workflow-Definition zu. Fehlt ein
Eintrag für das Projekt, gilt die globale Standardbindung des Typs (`project_id` leer).

Kernspalten von `work_item`:

- Identität: `id` (UUIDv7), `project_id`, `number` (ergibt Schlüssel `PROJ-123`), `type_id`.
- Inhalt: `title`, `description` (Rich Text), `custom` (JSONB für freie Felder).
- Ablauf: `status_id`, `process_instance_id`, `assignee_id`, `reporter_id`, `priority`.
- Struktur: `parent_id`, `path` (`ltree` für Teilbaum-Abfragen), `rank` (LexoRank für Reihenfolge).
- Planung: `start_date`, `end_date`, `duration`, `schedule_mode` (auto/manuell), `constraint_type`,
  `constraint_date`, `percent_done`, `estimate`, `remaining`, `story_points`.
- Agil: `sprint_id`, `fix_version_id`.
- Technik: `version` (optimistisches Locking), `created_at`, `updated_at`.

Planungsfelder sind echte Spalten, keine freien Felder. Terminrechnung und GANTT brauchen sie indiziert
und typisiert. Genau hier liegt der Unterschied zu Jira.

### 4.2 Ticket-Typen: fest und frei

Verhalten hängt nicht am Typnamen, sondern an **Fähigkeiten** (Traits), die ein Typ trägt:

| Fähigkeit | Wirkung |
|---|---|
| `schedulable` | hat Termine, erscheint im GANTT, nimmt an Terminrechnung teil |
| `milestone` | Dauer 0, Rautendarstellung |
| `container` | fasst Kinder zusammen, Termine und Fortschritt rollen hoch |
| `estimable` | Aufwand, Restaufwand, Story Points |
| `sprintable` | kann in Sprint und Backlog |
| `subitem` | existiert nur unter einem Elternteil |

- **Feste Typen** (mitgeliefert, nicht löschbar): Epic, Story, Task, Bug, Subtask, Phase, Arbeitspaket,
  Meilenstein. Sie sind vorkonfigurierte Kombinationen von Fähigkeiten.
- **Freie Typen:** Administratoren legen Typen global oder je Projekt an. Sie wählen Fähigkeiten, Felder,
  Icon, Workflow und erlaubte Eltern-Typen.

Ein freier Typ „Change Request" mit `schedulable` + `estimable` erscheint damit ohne Sonderbehandlung
im GANTT. Plugins können weitere Fähigkeiten nicht definieren, aber Typen und Felder anlegen.

### 4.3 Freie Felder

- `field_definition`: Schlüssel, Name, Datentyp (Text, Zahl, Datum, Benutzer, Auswahl, Mehrfachauswahl,
  Verknüpfung, URL, berechnet), Validierungsregeln, Optionen.
- `field_binding`: ordnet ein Feld einem Typ zu, mit Pflichtangabe, Standardwert und Position im Formular.
- Werte liegen in `work_item.custom` (JSONB). Ein GIN-Index deckt nur Gleichheit und Enthält ab.
- Bereichsvergleiche und Sortierung auf Zahlen und Daten brauchen einen typisierten B-Tree-Ausdrucksindex.
  Das System legt ihn für Felder an, die Administratoren als „filter- und sortierbar" markieren.
- Textfelder fließen in die Volltext-Spalte des Tickets ein. Teilstring-Suche läuft über den Volltext.
- Abfragen auf nicht indizierte Felder sind erlaubt, laufen aber nur innerhalb der bereits
  eingeschränkten Treffermenge (Projekt, Typ, Status).
- Validierung erfolgt in der Anwendung gegen die Felddefinition, nicht in der Datenbank.
- **Berechnete Felder** nutzen eine kleine eingebaute Formelsprache (Arithmetik, Datumsdifferenz,
  Aggregate über Kinder). Sie teilt Parser und Ausdrucksmodell mit PQL. Lieferung in Stufe 3. Plugins
  können später weitere Funktionen beisteuern.

Begründung gegen EAV-Tabellen: JSONB spart Joins, bleibt mit einer Zeile je Ticket schnell und ist in
PostgreSQL gut indizierbar.

### 4.4 Historie

`activity` ist ein reines Anfüge-Protokoll: wer, wann, welches Feld, alter und neuer Wert. Es dient als
Ticket-Historie, Audit-Log und Datenquelle für Berichte (Burndown, Cumulative Flow, Durchlaufzeit). Hauptzugriff
ist die Historie je Ticket über einen Index auf (`work_item_id`, `created_at`). Die Tabelle wird
deshalb standardmäßig nicht partitioniert. Berichte lesen aus täglich verdichteten Tabellen, nicht
aus dem Rohprotokoll. Die Flowable-eigene Historie läuft auf niedrigster Stufe, damit
nichts doppelt gespeichert wird.

## 5. Workflows nach BPMN

### 5.1 Grundprinzip

Jeder Ticket-Typ in einem Projekt ist an eine Workflow-Definition gebunden. Eine Workflow-Definition
ist ein BPMN-2.0-Prozess, in Flowable deployt. Beim Anlegen eines Tickets startet eine Prozessinstanz.

**Abbildung Status ↔ BPMN:**

- Ein **Status** ist ein Wartezustand im Prozess: ein User Task mit Erweiterungsattribut
  `protrack:status="in_progress"`. Beim Betreten setzt ein Listener `work_item.status_id`.
- Eine **Transition** ist das Abschließen des User Tasks mit einem benannten Ergebnis. Ein exklusives
  Gateway dahinter wählt den Pfad. Jede Transition hat Schlüssel, Namen und Ziel-Status.
- **Erlaubte nächste Status** sind nur die direkt folgenden: Status-Tasks, die vom aktuellen aus
  erreichbar sind, ohne einen anderen Status-Task zu durchlaufen. In Offen → In Arbeit → Erledigt
  bietet „Offen" also nur „In Arbeit" an. Die statische Analyse läuft je Definitionsversion einmal und
  wird gecacht.
- **Bedingungen** (Rolle, Feldwerte) filtern diese Liste zur Laufzeit je Benutzer und Ticket. Die API
  liefert je Ticket die aktuell ausführbaren Transitionen.
- **Drag & Drop auf dem Board** löst die Transition zum Ziel-Status aus. Führen mehrere Transitionen
  zum selben Status, fragt das Board nach. Gibt es keine, lehnt das Board den Zug ab.
- Jeder Status gehört zu einer **Statuskategorie** (offen, in Arbeit, erledigt). Berichte, Fortschritt
  und Rollup rechnen mit Kategorien, nicht mit Statusnamen.

### 5.2 Zwei Stufen der Bedienung

| Stufe | Für wen | Oberfläche |
|---|---|---|
| Einfach | Projekt-Admins | Status-Editor: Status und Übergänge als Liste oder einfaches Diagramm. Das System erzeugt daraus BPMN. |
| Voll | Prozessverantwortliche | bpmn-js-Modeler mit ProTrack-Eigenschaftenpanel |

Beide Stufen erzeugen dasselbe Artefakt. Ein einfacher Workflow lässt sich jederzeit im vollen Editor
öffnen. Mitgelieferte Vorlagen: „Einfach" (Offen → In Arbeit → Erledigt), „Software" (mit Review),
„Bug" (mit Triage), „Freigabe" (mit Genehmigung).

### 5.3 Unterstützter BPMN-Umfang

- User Tasks (Status und Nebenaufgaben), exklusive und parallele Gateways.
- Timer-Events: Fristen, Eskalation, SLA („nach 3 Tagen ohne Reaktion Priorität erhöhen").
- Service Tasks als **Aktionen** aus einem Katalog: Feld setzen, zuweisen, benachrichtigen,
  Unter-Ticket anlegen, Webhook auslösen, Plugin-Aktion ausführen.
- Boundary Events, Call Activities (wiederverwendbare Teilprozesse), Signal- und Message-Events.
- Bedingungen an Sequenzflüssen über Ticket-Felder und Benutzerrollen.

**Parallele Zweige:** Ein Ticket hat immer genau einen Hauptstatus. In einem parallelen Abschnitt bleibt
der Hauptstatus stehen. Die parallelen User Tasks erscheinen als „offene Aufgaben" am Ticket, zum
Beispiel zwei gleichzeitige Freigaben. Erst nach dem Join wechselt der Status.

**ProTrack-Profil:** Die Engine führt vollständiges BPMN aus. Für Status-Tasks gelten aber strukturelle
Regeln, die das Deployment prüft und die „genau ein Hauptstatus" garantieren:

- Status-Tasks liegen nur auf dem Hauptpfad des Prozesses, nie innerhalb paralleler Abschnitte.
- Nicht unterbrechende Boundary Events, Event-Subprozesse und Call Activities enthalten keine Status-Tasks.
- Signal- und Message-Events dürfen den Hauptpfad nur unterbrechend verlassen.

Alle übrigen Elemente sind in Nebenzweigen frei verwendbar. Ein Modell, das die Regeln verletzt, wird
mit Hinweis auf das betroffene Element abgelehnt.

**Transaktionen und Fehler:** Eingebaute Aktionen (Feld setzen, zuweisen, Unter-Ticket anlegen) laufen
synchron in der Transaktion des Statuswechsels. Webhooks und Aktionen externer Plugins laufen
asynchron als Flowable-Job nach dem Commit, mit Wiederholungen. Der Statuswechsel wartet nicht auf sie.
Schlägt ein Job endgültig fehl, erscheint ein Vorfall am Ticket und in der Admin-Übersicht. Soll ein
Fehler den Ablauf steuern, modelliert man ein Error Boundary Event. WASM-Hooks (Stufe 3 der Plugins)
laufen synchron mit hartem Zeitlimit.

**Bewusst gesperrt:** Script Tasks und freie Ausdrücke mit Zugriff auf Anwendungsobjekte. Ausdrücke
laufen gegen eine Positivliste (Ticket-Felder, Benutzer, Datum). Eigene Logik gehört in Plugin-Aktionen.

### 5.4 Versionierung und Migration

- Jede Änderung erzeugt eine neue Definitionsversion. Neue Tickets nutzen die neue Version.
- Laufende Tickets bleiben auf ihrer Version, bis ein Administrator migriert.
- Migration: Das System vergleicht alte und neue Version, schlägt eine Status-Zuordnung vor und nutzt
  die Instanz-Migration von Flowable. Vor der Ausführung zeigt es, wie viele Tickets betroffen sind.
- Wechselt ein Ticket den Typ oder das Projekt, endet die alte Instanz und eine neue startet im
  zugeordneten Status.

### 5.5 Lebenszyklus und Datenmenge

End-Status sind End-Events. Die Prozessinstanz endet und verschwindet aus den Laufzeittabellen der
Engine. Nur offene Tickets belasten Flowable. Wiedereröffnen startet eine neue Instanz direkt im
Zielstatus.

## 6. Planung und GANTT

### 6.1 Terminrechnung (eigener Baustein im Server)

- **Abhängigkeiten:** Ende-Anfang, Anfang-Anfang, Ende-Ende, Anfang-Ende, jeweils mit Versatz (Lag/Lead).
  Abhängigkeiten sind projektübergreifend erlaubt.
- **Verfahren:** Critical Path Method mit Vorwärts- und Rückwärtsrechnung. Ergebnis: früheste und
  späteste Termine, Puffer, kritischer Pfad.
- **Kalender:** Arbeitstage und Feiertage je Instanz, Projekt und Person.
- **Planungsmodus je Arbeitspaket:** automatisch (System rechnet) oder manuell (Termin fest, System
  warnt bei Konflikt).
- **Einschränkungen:** so früh wie möglich, nicht früher als, muss beginnen am, muss enden am.
- **Container:** Start, Ende und Fortschritt ergeben sich aus den Kindern.
- **Zyklen** werden beim Anlegen einer Abhängigkeit erkannt und abgelehnt.

**Festlegungen zur Semantik:**

- Dauer zählt in Arbeitstagen, kleinste Einheit ein Tag. Aufwand und Restaufwand zählen in Stunden.
- Für die Terminrechnung gilt der Projektkalender. Persönliche Kalender wirken in Version 1 nur in der
  Auslastungsansicht.
- Vom Sprint geerbte Termine sind reine Anzeige. Sie speisen weder Abhängigkeiten noch Rollup.
- Rollup folgt nur der Eltern-Kind-Hierarchie, nicht Verknüpfungen.

**Ablauf:** Die Rechnung läuft im Server in derselben Transaktion wie die Änderung. Sie rechnet das
gesamte zusammenhängende Abhängigkeitsnetz neu, da Rückwärtsrechnung, Puffer und kritischer Pfad vom
ganzen Netz abhängen. Das Netz wird dafür in den Speicher geladen. Bei 10 000 Arbeitspaketen dauert
das Millisekunden. Geschrieben werden nur geänderte Zeilen.

**Projektübergreifend:** Reicht das Netz über mehrere Projekte, sperrt die Rechnung alle beteiligten
Projekte per Advisory Lock in fester Reihenfolge. Das Planungsrecht wird nur für das direkt bearbeitete
Arbeitspaket geprüft. Folgeänderungen in anderen Projekten sind Systemänderungen und stehen so in der
Historie, mit Verweis auf den Auslöser. Wer ein fremdes Arbeitspaket nicht sehen darf, sieht es im
GANTT als anonyme „externe Abhängigkeit" mit Termin, ohne Inhalt.

Der Server ist die einzige Wahrheit. Der Client zeigt eine optimistische Vorschau und übernimmt das
Serverergebnis.

Die GANTT-Bibliothek zeichnet nur. Automatische Terminplanung ist bei gängigen Bibliotheken ohnehin
kostenpflichtigen Editionen vorbehalten. Der eigene Baustein macht ProTrack davon unabhängig.

### 6.2 Brücke zwischen Entwicklung und Projektmanagement

Das ist der Kern der Leitidee:

- Stories, Tasks und Bugs hängen als Kinder oder über Verknüpfung an einem Arbeitspaket oder Epic.
- Fortschritt rollt nach oben. Regel je Container wählbar: nach Anzahl erledigter Kinder, nach Aufwand
  oder nach Story Points.
- Ein Sprint hat Start und Ende. Tickets ohne eigene Termine erben im GANTT den Zeitraum ihres Sprints.
- Verschiebt sich ein Arbeitspaket über seinen Meilenstein, sieht es das Entwicklungsteam am Ticket und
  die Projektleitung im GANTT. Beide blicken auf denselben Datensatz.

### 6.3 Weitere Planungsfunktionen

- **Baselines:** Momentaufnahme aller Termine eines Projekts. Der GANTT zeigt Soll gegen Ist.
- **Auslastung:** Zuweisungen mit Anteil je Person, Histogramm je Person und Woche, Markierung von Überlast.
- **Portfolio:** Programme bündeln Projekte. Eine Roadmap zeigt Meilensteine und Phasen über Projekte hinweg.
- **Austausch:** Import und Export von MS-Project-XML (Bibliothek MPXJ) und CSV.

### 6.4 Ansichten auf dieselben Daten

| Ansicht | Zeigt | Bearbeitet |
|---|---|---|
| Liste/Tabelle | beliebige Abfrage, Spalten frei | Felder direkt in der Zeile |
| Board | Spalten = Status oder Statusgruppen | Status, Rang, Zuweisung |
| Backlog | Rangfolge, Sprints | Rang, Sprint-Zuordnung, Schätzung |
| GANTT | Baum, Balken, Abhängigkeiten, Baseline, kritischer Pfad | Termine, Dauer, Abhängigkeiten, Hierarchie |
| Roadmap/Portfolio | Epics, Phasen, Meilensteine über Projekte | Termine auf oberer Ebene |
| Kalender | Fälligkeiten, Sprints, Meilensteine | Termine |
| Auslastung | Personen × Zeit | Zuweisungen |

Jede Ansicht ist eine gespeicherte Abfrage plus Darstellungskonfiguration. Änderungen erscheinen per
Server-Sent Events sofort in allen offenen Ansichten.

## 7. Agile Funktionen

- **Boards:** gespeicherte Abfrage, Spalten mit Status-Zuordnung, Swimlanes (nach Person, Epic,
  Priorität, freiem Feld), WIP-Limits, Kartenlayout konfigurierbar. Ein Board kann mehrere Projekte umfassen.
- **Rangfolge:** LexoRank-Schlüssel. Umsortieren ändert im Normalfall eine Zeile. Werden Schlüssel zu
  lang, verteilt ein Hintergrundjob sie neu.
- **Scrum:** Backlog, Sprint-Planung, Sprint-Ziel, Abschluss mit Übertrag offener Tickets.
- **Berichte:** Burndown, Burnup, Velocity, Cumulative Flow, Durchlauf- und Zykluszeit. Quelle ist die Historie.
- **Versionen/Releases:** Zielversion je Ticket, Release-Übersicht mit Fortschritt.

## 8. Abfragesprache PQL

Eine textuelle Abfragesprache, an JQL angelehnt:

```
project = WEB AND type in (Bug, Story) AND status.category != done
  AND assignee = currentUser() AND due < endOfWeek() ORDER BY rank
```

- Parser erzeugt einen Syntaxbaum. Ein Übersetzer erzeugt parametrisiertes SQL. Rechte werden immer als
  Zusatzbedingung eingefügt.
- Freie Felder sind über ihren Schlüssel abfragbar.
- PQL ist Grundlage für Boards, GANTT-Filter, Dashboards, Abos und die API.
- Die Oberfläche bietet daneben einen Filter-Baukasten, der PQL erzeugt.
- Plugins können Funktionen registrieren.

## 9. Benutzer, Gruppen, Rechte

- **Anmeldung:** lokale Konten, OpenID Connect, LDAP. SAML und SCIM später. Zwei-Faktor über TOTP und WebAuthn.
  Kein Zwang zu einem externen Identity-Dienst.
- **Modell:** Benutzer → Gruppen → Projektrollen → Berechtigungen. Ein Berechtigungsschema ist
  wiederverwendbar über mehrere Projekte.
- **Granularität:** Projekt, Ticket-Typ, Aktion (ansehen, anlegen, bearbeiten, Transition ausführen,
  planen, verwalten).
- **Sichtbarkeitsstufen je Ticket** sind ab Stufe 1 im Datenmodell und in jeder Abfrage verankert: Spalte
  `security_level_id` am Ticket, Stufe ist an Rollen gebunden. Nachrüsten wäre teuer, da PQL, Suche,
  Echtzeit-Verteilung und Rollup betroffen sind. Rollup-Werte zählen verborgene Kinder mit, zeigen sie
  aber nicht einzeln.
- **Projektprofile** lösen die Anforderung „verschiedene Benutzergruppen":

| Profil | Aktive Bereiche | Standard-Typen |
|---|---|---|
| Software | Board, Backlog, Sprints, Releases | Epic, Story, Task, Bug, Subtask |
| Klassisches Projekt | GANTT, Meilensteine, Auslastung, Baselines | Phase, Arbeitspaket, Meilenstein |
| Hybrid | alles | alle |
| Einfach | Board, Liste | Task |

  Ein Profil ist eine Vorlage. Es bestimmt Navigation, Typen, Workflows und Standardansichten. Jeder
  Bereich lässt sich nachträglich je Projekt ein- und ausschalten.
- **Durchsetzung:** zentral im Server, in jeder Abfrage und jeder Aktion. Die Oberfläche blendet nur aus.

## 10. Schnittstellen und Plugins

### 10.1 API

- **REST mit OpenAPI-Beschreibung.** Die Weboberfläche nutzt ausschließlich diese API. Es gibt keine
  private Schnittstelle.
- **Authentifizierung:** Sitzung für die Oberfläche, persönliche Tokens und OAuth2 für Integrationen.
- **Ereignisse:** Webhooks mit Signatur, Wiederholung und Zustellprotokoll. Server-Sent Events für Echtzeit.
- **Versionierung:** `/api/v1`, abwärtskompatible Änderungen innerhalb einer Hauptversion.

### 10.2 Plugin-Modell in drei Stufen

Grundsatz: Kein Plugin-Code läuft ungeschützt im Kernprozess.

| Stufe | Läuft wo | Geeignet für | Isolation |
|---|---|---|---|
| 1. Integration | eigener Dienst außerhalb | Git-Anbindung, Chat, CI, Synchronisation | Netzwerkgrenze, OAuth2-Scopes |
| 2. UI-Erweiterung | Browser, Sandbox-iframe | Panels, Dashboard-Widgets, Feld-Darstellung, Projektseiten | iframe-Sandbox, CSP, Nachrichtenbrücke |
| 3. Server-Hook | WASM-Sandbox im Kernprozess | Validierung, berechnete Felder, Workflow-Aktionen, PQL-Funktionen | Speicher- und Zeitlimit, nur freigegebene Host-Funktionen |

**Manifest:** Jedes Plugin beschreibt sich in einer Datei: Name, Version, benötigte API-Version,
angeforderte Rechte, Erweiterungspunkte, Webhook-Abos, eigene Typen und Felder. Der Administrator sieht
die Rechte vor der Installation und bestätigt sie.

**Erweiterungspunkte der Oberfläche:** Ticket-Seitenleiste, Ticket-Reiter, Projekt-Navigation,
Dashboard-Widget, Board-Karten-Zusatz, Feld-Editor, Admin-Seite, Aktionsmenü.

**Erweiterungspunkte im Server:** Workflow-Aktion (im BPMN-Editor als Service Task wählbar),
Feld-Validierung, berechnetes Feld, PQL-Funktion, Import/Export-Format.

**Plugin-Daten:** Schlüssel-Wert-Speicher je Plugin und Eigenschaften an Tickets und Projekten in einem
eigenen Namensraum. Kein direkter Datenbankzugriff.

**WASM-Laufzeit:** Extism für die JVM. Die native Variante ist ausgereift. Die reine JVM-Variante auf
Basis von Chicory ist noch experimentell. Die Wahl fällt nach einem Spike (Abschnitt 15). Synchrone
Hooks haben ein hartes Zeitlimit. Bei Überschreitung gilt der Hook als fehlgeschlagen und der Vorgang
läuft nach konfigurierter Regel weiter oder bricht ab.

**Verteilung:** Plugin-Verzeichnis als öffentliches Git-Repository mit Index. Installation per URL oder
Datei-Upload. Signaturprüfung optional erzwingbar.

**Mitgelieferte Erweiterungen:** Git-Integration (GitHub, GitLab, Gitea), E-Mail-Eingang und
Jira-Import liegen im selben Container-Image und laufen im Anwendungsprozess. Sie brauchen keinen
Zusatzdienst. Sie dürfen aber nur die öffentliche Plugin-Schnittstelle nutzen (dieselben
API-Operationen, Events und Manifest-Rechte, über einen In-Process-Adapter statt HTTP). Der Build prüft
das. Das beweist, dass die Schnittstelle trägt. Dieses Privileg gilt nur für Code aus dem
ProTrack-Repository. Fremde Plugins laufen nie ungeschützt im Prozess.

## 11. Betrieb und Skalierung

### 11.1 Größenstufen

| Stufe | Benutzer | Aufbau | Richtwert |
|---|---|---|---|
| S | 1–50 | Docker Compose: Anwendung + PostgreSQL | 2 vCPU, 4 GB RAM |
| M | 50–1 000 | wie S, dazu Reverse Proxy, Backup, Monitoring | 4 vCPU, 8–16 GB RAM |
| L | 1 000–10 000 | 2–4 Anwendungsknoten hinter Load Balancer, PostgreSQL mit Replik, S3-Ablage, Valkey, optional OpenSearch; Helm-Chart | je Knoten 4 vCPU, 8 GB; DB 8+ vCPU, 32+ GB |

Die Richtwerte sind Schätzungen und müssen durch Lasttests bestätigt werden.

### 11.2 Lastannahme für 10 000 Benutzer

- 10 000 registrierte Benutzer bedeuten etwa 1 000 bis 2 000 gleichzeitig aktive.
- Erwartete Spitzenlast: wenige hundert Anfragen je Sekunde. Das ist für eine zustandslose
  Spring-Anwendung auf wenigen Knoten unkritisch.
- Datenmenge: Größenordnung 5 bis 10 Millionen Tickets und einige hundert Millionen Historienzeilen.
  PostgreSQL trägt das mit passenden Indizes und Partitionierung der Historie.
- Engpass ist die Datenbank, nicht die Anwendung. Maßnahmen: Lese-Replik für Berichte und Suche,
  Keyset-Paginierung, Verbindungs-Pooling, keine N+1-Abfragen (im Test geprüft).

### 11.3 Cluster-Fähigkeit

- Anwendungsknoten halten keinen Zustand. Sitzungen liegen in der Datenbank oder in Valkey.
- Echtzeit-Verteilung zwischen Knoten: PostgreSQL `LISTEN/NOTIFY` im Kleinbetrieb, Valkey Pub/Sub im Cluster.
- Flowable Async Executor und Outbox-Worker sind über Datenbank-Sperren cluster-sicher.
- Updates: rollierend. Schema-Migrationen sind abwärtskompatibel über eine Version (expand/contract).

### 11.4 Betrieb

- Auslieferung: ein Container-Image, Docker-Compose-Datei, Helm-Chart.
- Konfiguration über Umgebungsvariablen. Sinnvolle Standardwerte. Erststart mit Einrichtungsassistent.
- Backup: PostgreSQL-Sicherung plus Dateiablage. Dokumentierte Wiederherstellung.
- Metriken, Traces, Health-Endpunkte, Admin-Seite mit Systemzustand.

## 12. Sicherheit und Datenschutz

- Rechteprüfung serverseitig in jeder Abfrage (Abschnitt 9).
- Eingaben: Rich Text wird serverseitig bereinigt. Strenge Content Security Policy.
- Plugins: Sandbox, Rechte nach Manifest, Ratenbegrenzung je Plugin.
- BPMN: keine Skripte, Ausdrücke nur gegen Positivliste.
- Geheimnisse (Tokens, Webhook-Schlüssel) verschlüsselt in der Datenbank.
- Ratenbegrenzung an API und Anmeldung. Audit-Log für administrative Aktionen.
- DSGVO: Auskunft und Export je Benutzer, Löschung mit Pseudonymisierung in der Historie.
- Abhängigkeiten: automatisierte Prüfung auf bekannte Schwachstellen, SBOM je Release.

## 13. Lizenz

**Entschieden (Auftraggeber, 2026-12-01):**

- Kern unter **AGPL-3.0**. Verhindert geschlossene SaaS-Ableger und hält Verbesserungen im Projekt.
- Plugin-SDK, API-Beschreibung und Manifest-Schema unter **Apache-2.0**. Plugins dürfen jede Lizenz
  tragen, auch proprietär. Sie laufen außerhalb des Kerns oder in der Sandbox und sind keine Ableitung.

Verworfen: alles unter Apache-2.0. Das maximiert die Verbreitung in Unternehmen, erlaubt aber
geschlossene Ableger.

**Zu prüfen in Stufe 0:**

- **bpmn-js** trägt eine MIT-ähnliche Lizenz mit Zusatzauflage: Das bpmn.io-Wasserzeichen muss im Editor
  sichtbar bleiben. Die Vereinbarkeit dieser Auflage mit AGPL-3.0 braucht eine juristische Prüfung.
  Ausweichweg: Editor auf Basis von diagram-js (MIT) selbst bauen, mit deutlich mehr Aufwand.
- **Flowable** (Apache-2.0), **Spring** (Apache-2.0), **SVAR React Gantt** (MIT-Kern), **MPXJ** (LGPL)
  sind mit beiden Varianten vereinbar. Lizenzstand jeder Bibliothek beim Einbau erneut prüfen, da
  GANTT-Bibliotheken ihre Lizenzen mehrfach gewechselt haben.
- Camunda scheidet aus: Camunda 7 Community erhält seit Oktober 2025 keine Updates mehr.

## 14. Qualität

- Testgetriebene Entwicklung. Testpyramide: Unit, Modul-Integration mit echter PostgreSQL
  (Testcontainers), Ende-zu-Ende mit Playwright.
- Modulgrenzen im Build geprüft.
- Terminrechnung: Property-basierte Tests (keine Zyklen, Vorgänger immer vor Nachfolger, Idempotenz).
- Workflow: jede mitgelieferte Vorlage hat Pfadtests. Deployment-Validierung hat eigene Testfälle.
- Lasttests mit einem Datensatz der Stufe L vor jedem Hauptrelease.
- Architektur-Dokumentation nach arc42, Entscheidungen als ADRs.
- Oberfläche: Deutsch und Englisch von Beginn an, WCAG 2.1 AA, vollständige Tastaturbedienung.

## 15. Umsetzungsstufen

| Stufe | Inhalt | Ergebnis |
|---|---|---|
| 0 Spikes | (a) Status-Abbildung auf Flowable inklusive paralleler Zweige und Migration. (b) GANTT mit 5 000 Arbeitspaketen flüssig. (c) WASM-Hook mit Zeitlimit. (d) Lizenzprüfung bpmn-js. | Risiken bestätigt oder Konzept angepasst |
| 1 Kern | identity (lokale Konten), project, workitem mit Typen, freien Feldern und Sichtbarkeitsstufen; Workflows auf Flowable mit Vorlagen und einfachem Status-Editor; Kanban-Board, Liste, PQL-Grundumfang, REST-API | benutzbarer Tracker |
| 2 Planung | Abhängigkeiten, Terminrechnung, GANTT, Meilensteine, Hierarchie-Rollup, Baselines, Kalenderansicht; Backlog, Sprints, Versionen/Releases | Leitidee erfüllt: eine Datenbasis, zwei Welten |
| 3 Workflow voll | BPMN-Editor, Timer, Aktionen, Migrationswerkzeug mit Status-Zuordnung; berechnete Felder; Benachrichtigungen; Berichte und Dashboards | BPMN-Anforderung erfüllt |
| 4 Plugins | Plugin-Stufe 1 und 2, Manifest, Verzeichnis; Git-Integration, E-Mail-Eingang, Jira-Import, MS-Project-Austausch | erweiterbar |
| 5 Großbetrieb | Cluster, OIDC/LDAP, Zwei-Faktor, OpenSearch, Helm, Lasttests; DSGVO-Funktionen; Plugin-Stufe 3; Auslastung und Portfolio | Stufe L freigegeben = Version 1.0 |

Version 1.0 ist der Stand nach Stufe 5. Die Stufen 1 bis 4 erscheinen als Vorabversionen 0.x.

**Workflow-Änderung in Stufe 1:** Der einfache Status-Editor erzeugt bereits neue Definitionsversionen.
Offene Tickets wandern automatisch mit, solange jeder belegte Status in der neuen Version unter
demselben Schlüssel existiert. Entfernt eine Änderung einen belegten Status, verlangt der Editor einen
Ersatz-Status. Das volle Migrationswerkzeug für beliebige BPMN-Änderungen folgt in Stufe 3.

## 16. Risiken

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| Status-Abbildung auf BPMN wird für Anwender zu komplex | Workflows unbenutzbar | einfache Stufe als Standard, Vorlagen, Spike 0a |
| Millionen Prozessinstanzen belasten Flowable | langsame Transitionen | Instanz endet mit End-Status, Historie minimal, Lasttest |
| GANTT-Bibliothek ändert Lizenz oder reicht nicht | Nacharbeit | Adapter-Schicht, Terminrechnung im Server, eigener Renderer als Rückfall |
| WASM-Laufzeit auf der JVM unreif | Stufe 3 verzögert | Stufe 3 liegt spät im Plan, Stufen 1 und 2 decken die meisten Fälle |
| Lizenzkonflikt bpmn-js mit AGPL | Lizenz oder Editor ändern | Prüfung in Stufe 0 |
| Umfang insgesamt sehr groß | kein Release | Stufen liefern jeweils ein benutzbares Produkt |
| JVM-Speicherbedarf schreckt Kleinstnutzer ab | weniger Verbreitung | Speicher-Tuning, klare Mindestanforderung, schneller Start per Compose |

## 17. Dem Umsetzer überlassen

- Paketstruktur innerhalb der Module, konkrete Tabellen- und Indexnamen.
- Wahl der UI-Komponentenbibliothek und des visuellen Designs.
- Rich-Text-Editor, Diagramm-Bibliothek für Berichte.
- Genaue PQL-Grammatik und Funktionsumfang über das Beispiel hinaus.
- Technik für Wiedereröffnen (neue Instanz mit Sprung in Zielaktivität) nach Ergebnis von Spike 0a.
- Format des Plugin-Manifests im Detail.

## 18. Getroffene Annahmen (eigene Festlegungen, bitte prüfen)

1. Kostenrechnung, Zeiterfassung und Wiki gehören nicht in den Kern.
2. Eine Instanz dient einer Organisation. Kein mandantenfähiges SaaS.
3. PostgreSQL ist die einzige Datenbank.
4. Automatischer Ressourcenabgleich entfällt in Version 1.
5. Oberfläche zweisprachig Deutsch und Englisch ab der ersten Stufe.
6. Script Tasks in BPMN sind gesperrt.
7. Apache-2.0 für Plugin-SDK, API-Beschreibung und Manifest-Schema (Kern-Lizenz AGPL-3.0 ist entschieden).
8. Der Name „ProTrack" ist Arbeitstitel.
9. Sichtbarkeitsstufen je Ticket sind ab Stufe 1 enthalten.
10. Mitgelieferte Erweiterungen laufen im Anwendungsprozess, fremde Plugins nie.
11. Terminrechnung in ganzen Arbeitstagen nach Projektkalender.
12. Folgeänderungen der Terminrechnung in fremden Projekten brauchen dort kein Planungsrecht.
13. Version 1.0 ist der Stand nach Stufe 5.

## 19. Offene Entscheidungen des Auftraggebers

1. **Team und Zeitrahmen:** Das Konzept nennt bewusst keine Dauern. Teamgröße bestimmt, ob die Stufen
   nacheinander oder teilweise parallel laufen.

## Quellen

- Flowable Engine, Releases und Lizenz: https://github.com/flowable/flowable-engine/releases
- Flowable Open-Source-Dokumentation: https://flowable.com/open-source/docs/oss-introduction
- bpmn.io-Lizenz, Wasserzeichen: https://forum.bpmn.io/t/license-questions/85
- SVAR React Gantt, Lizenzen: https://svar.dev/react/gantt/pricing
- DHTMLX Gantt, Open-Source-Edition: https://dhtmlx.com/docs/products/dhtmlxGantt/open-source/
- Camunda 7 Community, End of Life: https://forum.camunda.io/t/camunda-7-community-end-of-life-eol-clarification/60208
- Extism Java SDK: https://github.com/extism/java-sdk
- Extism Chicory SDK: https://github.com/extism/chicory-sdk
- Chicory: https://github.com/dylibso/chicory
