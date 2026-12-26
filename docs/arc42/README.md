# ProTrack – Architekturdokumentation nach arc42

Stand: 2026-12-16 (Ende Stufe 0). Quelle der Wahrheit für Absicht und Umfang ist das technische Konzept
`docs/konzept-v3.md`; für Reihenfolge und Stand die Roadmap `docs/roadmap.md`; für Entscheidungen die ADR
unter `docs/adr/`. Dieses Dokument fasst die Architektur zusammen und verweist dorthin. Es wird bei jeder
architekturrelevanten Änderung nachgezogen.

## 1. Einführung und Ziele

ProTrack ist ein selbst gehostetes, quelloffenes Werkzeug (AGPL-3.0-only) für Tickets, Kanban, Scrum und
klassische Terminplanung (GANTT) auf **einer** Datenbasis, mit konfigurierbaren Workflows nach BPMN 2.0.
Lokale KI-Agenten auf den Rechnern der Entwickler lesen und dokumentieren über die API im Auftrag eines
Entwicklers. Eine Anforderungsanalyse ist als Erweiterung angekündigt, aber noch nicht eingeplant.

**Wesentliche Anforderungen** (Konzept 1.1):

- Ein Arbeitspaket-Modell für Entwicklung und Projektmanagement; Board, Sprint und GANTT zeigen nie
  auseinanderlaufende Daten.
- Terminplanung im Kern: Abhängigkeiten, kritischer Pfad, Soll-Ist, Baseline, Meilensteine, Auslastung.
- Feste und frei definierbare Ticket-Typen mit eigenen Feldern; Workflows je Typ im engen BPMN-Profil.
- Mehrere Projekte mit getrennten Gruppen, Rollen und Rechten; Sichtbarkeitsstufen.
- E-Mail-Integration, Release- und Versionsmanagement, Jira-Import.
- Erweiterbar durch Plugins, die den Kern nicht destabilisieren.
- API für lokale KI-Agenten mit feingranularen Rechten (Nachtrag 2026-12-15).

**Qualitätsziele** (Reihenfolge = Priorität):

| Nr. | Ziel | Bedeutung |
|---|---|---|
| Q1 | Konsistenz | Status, Plan und Board widersprechen sich nie; die Status-Invariante gilt per Konstruktion |
| Q2 | Sicherheit | Rechte in SQL, kein Leck über Listen, Summen oder Agenten; fremder Code nie im Kernprozess |
| Q3 | Skalierbarkeit | Architektur trägt 1 bis 10 000 Benutzer; Version 1.0 nachgewiesen bis Größenstufe M |
| Q4 | Wartbarkeit | Modulgrenzen und Tabellenbesitz im Build erzwungen, damit ein kleines Team mit KI-Unterstützung den Überblick behält |
| Q5 | Betreibbarkeit | Kleininstallation = Anwendung plus PostgreSQL, ein Image, eine Compose-Datei |

**Stakeholder:**

| Rolle | Erwartung |
|---|---|
| Auftraggeber (MR) | Version 1.0 mit kleinem Team; prüft jede Änderung, nimmt ADR an |
| Entwicklungsteam (2–5 Personen, KI-Agenten bauen) | klare Grenzen, Tests vor Code, ADR für Entscheidungen |
| Projektleitung | belastbare Terminplanung, Baseline, Auslastung |
| Entwickler im Alltag | Board, Tabelle, Sprints; Agenten, die Tickets lesen und dokumentieren |
| Betreiber | einfache Installation, Sicherung, Admin-Seite |
| Plugin-Autoren | Manifest, API, Sandbox, Referenz-Plugin |

## 2. Randbedingungen

| Art | Randbedingung |
|---|---|
| Lizenz | Kern AGPL-3.0-only; Plugin-SDK, API-Beschreibung und Manifest-Schema Apache-2.0; nur verträgliche Abhängigkeiten |
| Technik | Kotlin auf JDK 25, Spring Boot 4.2, Spring Modulith 2.2, Flowable 8.0 (eingebettet), PostgreSQL 18.7 als einzige Datenbank, React/TypeScript/Vite (ADR 0001) |
| Betrieb | Größenstufe S und M ohne zusätzlichen Dauerdienst; Konfiguration über Umgebungsvariablen |
| Organisation | Strikte Roadmap: Stufe 0 bis 4 bis 1.0, Gates G1 bis G5; Code erst in der vorgesehenen Stufe |
| Vorgehen | Tests vor Code; sicherheitskritische Teile mit menschlicher Prüfung und Angriffstests; Entscheidungen als ADR |
| Sprache | Kein Text fest im Code (i18next); erste Sprache Deutsch, Englisch in Stufe 4; WCAG 2.1 AA für 1.0 |
| Offen | ADR zu den Bedingungen für bpmn-js (Wasserzeichen, Zusatzerlaubnis zur AGPL-3.0; G4 entschieden mit E8), vor Stufe 4 |

## 3. Kontextabgrenzung

```mermaid
flowchart LR
  U[Benutzer im Browser] -->|HTTPS, Sitzung| PT[ProTrack]
  AG[Lokale KI-Agenten / Skripte] -->|REST, Token im Auftrag| PT
  MCP[MCP-Server auf dem Entwickler-PC] -->|REST, Token im Auftrag| PT
  AG -.->|MCP stdio| MCP
  INT[Integrationen, Plugins Stufe 1] -->|REST, OAuth2| PT
  PT -->|Webhooks, signiert| INT
  PT -->|SMTP| MAIL[Mailserver]
  MAIL -->|IMAP / Weiterleitung| PT
  GIT[GitHub, GitLab, Gitea] -->|signierte Webhooks| PT
  JIRA[Jira Cloud / Data Center] -->|REST, Import| PT
  IDP[OpenID-Connect-Anbieter] <-->|OIDC| PT
  PT --> DB[(PostgreSQL)]
  PT --> OBJ[(Dateiablage lokal oder S3)]
```

| Nachbar | Schnittstelle | Ab |
|---|---|---|
| Benutzer (Web-App) | `/api/v1`, Sitzung, SSE nur zur Invalidierung | Stufe 1 |
| Lokale KI-Agenten, Skripte | `/api/v1` mit Token im Auftrag; MCP-Server als dünne Übersetzung | Stufe 1 (S1-7, S1-13) |
| Integrationen | `/api/v1` mit OAuth2; Webhooks mit Signatur, Zustell-ID, Wiederholung | Stufe 1 / 3 |
| E-Mail | Versand per SMTP; Eingang per IMAP oder Weiterleitung | Stufe 1 / 4 |
| Git-Hosting | signierte JSON-Webhooks; Versionen aus Tags, „behoben in“ aus Commits | Stufe 4 |
| Jira | REST-Import, wiederholbar, Schlüssel bleiben erhalten | Stufe 3 |
| Identitätsanbieter | OpenID Connect, Zwei-Faktor | Stufe 3 |

## 4. Lösungsstrategie

| Ziel | Ansatz |
|---|---|
| Ein Datenmodell für Entwicklung und Planung (Q1) | Arbeitspaket als einzige fachliche Einheit; physisch nach Modulen geteilt (`work_item`, `work_item_workflow`, `work_item_schedule`, `work_item_agile`) |
| Konsistente Status (Q1) | `StatusProjector` als einzige Schreibstelle für `status_id`; Workflow-Laufzeit Variante B: Zustand in Tabellen, Engine-Instanzen nur für Timer und asynchrone Aktionen (ADR 0003) |
| Sicherheit (Q2) | Rechteprüfung in SQL vor Sortierung, Paginierung, Aggregation; eigener Ausdrucksprüfer mit Positivliste; Plugins außerhalb des Prozesses oder im Sandbox-iframe; Tokens im Auftrag mit Schnittmenge der Rechte |
| Skalierung ohne Umbau (Q3) | zustandslose Anwendung, Outbox statt Broker, Tabellenteilung gegen Sperrkonflikte, Netzlimit für synchrone Rechnung (ADR 0004) |
| Wartbarkeit (Q4) | modularer Monolith mit Spring Modulith; Tabellenbesitz und Leseviews im Build geprüft; Lesen über Modulgrenzen nur über versionierte SQL-Views, verbunden nur in `query` |
| Einfacher Betrieb (Q5) | ein Prozess plus PostgreSQL; Volltext, Jobs und Sperren in PostgreSQL; kein Zusatzdienst in S und M |
| Entscheidungen durch Messung | Stufe 0 mit Spikes und Lastprofil; Gates G1 bis G3 nach vorab festgelegten Regeln |

## 5. Bausteinsicht

### Ebene 1: Anwendung

```mermaid
flowchart TB
  subgraph Client
    SPA[Web-App React/TypeScript]
    PUI[Plugin-UI im Sandbox-iframe]
  end
  subgraph App[ProTrack-Anwendung, zustandslos]
    API[REST-API /api/v1 + SSE]
    subgraph Module
      WEB[web]
      ID[identity]
      PRJ[project]
      WI[workitem]
      WF[workflow]
      PLAN[planning]
      AGL[agile]
      QRY[query]
      NOT[notification]
      PLG[plugin-host]
      FILE[attachment]
      PLT[platform]
    end
    BUS[Outbox + Worker]
    CHILD[Kindprozesse: Importer, MIME-Parser]
  end
  DB[(PostgreSQL)]
  OBJ[(Dateiablage)]
  SPA --> API
  PUI -- gebundenes Token --> API
  API --> Module
  Module --> BUS
  Module --> DB
  QRY -- Leseviews --> DB
  FILE --> OBJ
  Module --> CHILD
```

| Modul | Verantwortung | Eigene Tabellen (Auszug) | Stand |
|---|---|---|---|
| `identity` | Konten, Gruppen, Anmeldung | `app_user`, `user_group`, `group_member`, `password_link`, `spring_session` | Konten, Gruppen, Einladungs- und Rücksetzlinks, erster Administrator, REST-Controller unter `identity.http` (S1-1a) |
| `web` | Spring Security, Spring Session JDBC, CSRF, Fehler als `problem+json`, Ende von Sitzungen (`SessionRevocationListener`), eigene Filterkette für Tokens, Tor vor jedem Endpunkt, Körpergrenze, OpenAPI; nutzt nur die öffentlichen APIs von `identity` und `project` | keine | S1-1a, S1-7 Teil 1 |
| `platform` | Technik für alle Fachmodule, kennt nur `common`: Idempotenzschlüssel | `idempotency_key` | S1-7 Teil 1; Outbox mit Teil 2 |
| `project` | Projekte, globale Rollen, Rechteschemata, Sichtbarkeitsschemata, Projektmitglieder, Agentengrenze, Tokens im Auftrag | `role`, `permission_scheme`, `permission_scheme_grant`, `security_scheme`, `security_scheme_level`, `security_scheme_clearance`, `security_level`, `project_member`, `project_agent_limit`, `access_token`, `access_token_project`, `access_token_action`, `project_token_block`, `project_token_use` | Tabellen, versionierte Leseviews, Aktionskatalog (`PermissionAction`); Dienste, Prüfung `ProjectAccess` und REST-Controller unter `project.http` (S1-1b); Tokens (S1-7 Teil 1) |
| `workitem` | Identität, Typ, Titel, freie Felder, Hierarchie, Sichtbarkeit, Kommentare, Historie | `work_item`, `work_item_type`, `work_item_type_parent`, `field_definition`, `field_option`, `field_binding`, `work_item_comment`, `activity`, `work_item_search`, `work_item_comment_search` | Dienste für Typen, Tickets, Kommentare und Historie, Markdown mit bereinigtem HTML, REST-Controller unter `workitem.http` (S1-2a); freie Felder mit Bindung an Typen, geprüften Werten und Wechsel des Datentyps mit Probelauf (S1-2b) |
| `workflow` | Definitionen mit Versionen, Zuordnung zu Typen, Status, Transitionen, Ausdrucksprüfer, `StatusProjector`, Migration von Workflows | `workflow_definition`, `workflow_definition_version`, `workflow_status`, `workflow_binding`, `work_item_workflow` | Laufzeit A und B, Projektor, Ausdrucksprüfer (Stufe 0); Verwaltung, Vorlagen, Ablauf und Wiedereröffnen am Ticket, REST-Controller unter `workflow.http` (S1-3) |
| `planning` | Plan-, Ist-, Aufwandsfelder, Abhängigkeiten, Kalender, Rechenkern | `work_item_schedule` | Rechenkern als reine Funktion |
| `agile` | Rang, Sprint, Release, Boards, Versionen | `work_item_agile` | Tabelle mit Kopie von `status_key` (ADR 0008) |
| `query` | liest nur: verbindet Leseviews, Rechteprüfung in SQL (`AccessPredicate`), Abfragebaum mit Übersetzer in SQL | keine | Listen, Board, Zählung (Stufe 0); Suche mit Filtern und Volltext, REST-Controller unter `query.http` (S1-5) |
| `notification` | Benachrichtigungen in der Anwendung und per E-Mail | | Stufe 1 |
| `plugin-host` | Manifest, Rechte, Erweiterungspunkte, Webhooks | | Stufe 4 |
| `attachment` | Anhänge, Dateiablage | | Stufe 1 |

Rollen sind global: Ein Rechteschema ordnet jeder Rolle eine Menge von Aktionen zu, ein Sichtbarkeitsschema
nennt geordnete Stufen (Rang 0 ist die offenste) und je Rolle die strengste Stufe, die sie sieht. Jedes Projekt
verweist auf genau ein Rechteschema und ein Sichtbarkeitsschema; `project_member` verbindet Projekt, Rolle und
Gruppe, `project_agent_limit` hält die wirksame Agentengrenze (`off`, `read`, `read_write`, Vorgabe `off`).
`V0023` löst die Projektrollen aus `V0003` ab und bricht ab, wenn schon Projektdaten vorhanden sind, statt sie zu
verwerfen. Die Views `v_project_security_level_v1` und `v_project_role_grant_v1` behalten Namen, Spalten und
Bedeutung, ihre Quelle ist in `V0023` neu definiert; der Wortlaut von `AccessPredicateSql` und der Trigger
`work_item_security_inheritance` bleiben unverändert. Seit `V0023` tragen beide Views zusätzliche Joins (`project`,
`security_scheme_clearance`, `security_scheme_level`); die Planform-Tests sind grün, und `ReadPathPlanShapeIT`
begrenzt die Zugriffe auf `project` getrennt. Die Messung ist bei der G3-Nacharbeit (E-G3-16) neu zu bewerten.

Zwei Kanten zwischen den Modulen sind bewusst eng gehalten. Erstens liest `project` als neue, eng benannte Ausnahme in
`OwnershipScanner` den View `v_identity_group_member_v1` (`ProjectAccess` prüft mit denselben Views wie die Rechteprüfung
in SQL). Zweitens sperrt `identity` beim Löschen einer Gruppe zuerst deren Zeile und veröffentlicht dann synchron und in
derselben Transaktion das Ereignis `GroupDeleting`; `project` entfernt darauf die Mitgliedschaften der Gruppe, weil `project_member.group_id` per
`ON DELETE RESTRICT` auf eine Tabelle von `identity` zeigt. Lesepfade für die Oberfläche unter
`/api/v1/projects/{key}`: `security-levels` und `roles` (mit „ansehen“), `groups` und `members` (nur mit „verwalten“
oder als Administrator). Verwaltungspfade für Rollen und Schemata liegen unter `/api/v1/admin/…` und stehen nur
Administratoren offen.

Alle Tickets eines Baums haben dieselbe Sichtbarkeitsstufe. Gesetzt wird sie am obersten Ticket und gilt dann für den
ganzen Baum; beim Umhängen gilt die Stufe des neuen Elternteils. Ein Baum hat höchstens 50 Ebenen (`workItem.tooDeep`, dazu
ein CHECK auf `work_item.path`), weil der GiST-Index über `path` bei rund 250 Ebenen den Datenbankserver zum Absturz bringt.
Anlegen, Umhängen und Stufe setzen laufen je Projekt nacheinander. Alle Vorgänge sperren in derselben Reihenfolge: Typ, freie
Felder nach ID, Zählerzeilen der Projekte, Sichtbarkeitsschema, Projektzeile, Stufe, Tickets, Workflow-Definition, Ablaufzeile, zuletzt über
die Historie das Konto (Einzelheiten: Entwurf S1-3, Abschnitt 7.3). Ein unsichtbares Ticket antwortet auf jedem Pfad wie eine Nummer, die es nicht gibt; das
Administratorrecht allein öffnet keine Tickets. Die Historie (`activity`) wird nur angefügt. Markdown wird beim Schreiben in
bereinigtes HTML umgewandelt (`RichText`, Positivliste); Grenzen für Klammern und Bilder halten die Laufzeit klein und sind
bei jedem Wechsel von commonmark-java neu zu messen.

Daneben: Web-App unter `web/` (React, i18next, GANTT-Adapter mit DHTMLX Gantt nach ADR 0006),
Messkette unter `perf/` (Lastprofil, Datengenerator, Auswertung der Gates), MCP-Server als eigenes
Programm (Stufe 1, S1-13).

### Ebene 2: Workflow

| Baustein | Aufgabe |
|---|---|
| `WorkflowRuntime` | Schnittstelle zu Variante A (Engine je Ticket) und B (Zustand in Tabelle); gilt: B |
| `Workflows` | Definitionen, Versionen und Zuordnungen; global durch Administratoren, im Projekt mit `deploy_workflow` |
| `TicketWorkflow` | Status, Transitionen und Wiedereröffnen am Ticket, mit Rechten, Sperren und Historie; einziger Weg für das Produkt (`TransitionCatalog` des Konzepts) |
| `ConditionRules` | prüft Bedingungen gegen heutige Felder und Rollen, beim Speichern und vor jeder Auswertung |
| `BpmnGenerator`, `BpmnReader` | schreiben und lesen eine Version als BPMN; der Leser nimmt nur an, was der Generator erzeugt |
| Ausdrucksprüfer (`workflow/expression`) | lässt nur Feldvergleich, Rollenprüfung, Datumsfunktion, Literal zu |
| `StatusProjector` | einzige Schreibstelle für `status_id`, in der Transaktion des Zustandswechsels; löst `StatusProjected` aus |
| `WorkflowMigrationJob` | migriert offene Tickets auf neue Workflow-Versionen; Probelauf und Bedienung folgen mit S1-4 |

Jedes Ticket startet seinen Ablauf beim Anlegen (`WorkItemCreated`, synchron in derselben Transaktion). Ohne Zuordnung gilt die
feste Definition „Einfach“. Name und Kategorie eines Status stehen in `workflow_status` und gelten für alle Versionen; Aufbau und
Bedingungen stehen unveränderlich im BPMN der Version.

Geschützte Felder (`status_id`, `process_instance_id`, `definition_version_id`, `security_level_id`,
`project_id`, `type_id`) schreiben weder Aktionen noch Plugins noch Massenänderungen.

## 6. Laufzeitsicht

### Status-Transition (Variante B)

```mermaid
sequenceDiagram
  participant C as Client
  participant API as REST-API
  participant WF as workflow
  participant SP as StatusProjector
  participant AG as agile (Listener)
  participant DB as PostgreSQL
  C->>API: POST transition (If-Match, Idempotenzschlüssel)
  API->>WF: fire(ticket, transition)
  WF->>DB: SELECT ... FOR UPDATE work_item_workflow
  WF->>WF: TransitionCatalog + Ausdrucksprüfer
  WF->>SP: project(neuer Status, Revision)
  SP->>DB: UPDATE status_id, Revision + 1
  SP-->>AG: StatusProjected (synchron)
  AG->>DB: UPDATE work_item_agile.status_key
  WF->>DB: INSERT Outbox-Ereignis
  API-->>C: 200 / 412 bei Revisionskonflikt
```

Eine Transition nimmt nie eine Planungssperre und schreibt nie in `work_item_schedule`.

### Anmeldung und Ende von Sitzungen (S1-1a)

```mermaid
sequenceDiagram
  participant B as Browser
  participant W as web (Spring Security)
  participant ID as identity
  participant DB as PostgreSQL
  B->>W: GET /api/v1/session (holt XSRF-TOKEN-Cookie)
  B->>W: POST /api/v1/session {login, password} + X-XSRF-TOKEN
  W->>ID: Konto nach Anmeldename (ohne Groß-/Kleinschreibung)
  W->>W: bcrypt prüfen, danach nur Status active, neue Sitzungs-ID, neues CSRF-Token
  W->>DB: Sitzung in spring_session
  W-->>B: 200 Konto / 401 auth.invalid
```

Bei jeder Anfrage mit Sitzung prüft `web`, ob das Konto noch aktiv ist; sonst endet die Sitzung, und es gibt
401 `auth.required`; nur auf den offenen Pfaden (`GET`/`POST /api/v1/session`, `/api/v1/password-links/**`) läuft
die Anfrage unangemeldet weiter.
Sperre, Passwortwechsel und Einlösung eines Links veröffentlichen in `identity` das Ereignis
`SessionsRevoked`; `SessionRevocationListener` in `web` löscht nach dem Commit die Sitzungen des Kontos in
`spring_session`. Beim eigenen Passwortwechsel bleibt nur die laufende Sitzung, mit neuer ID. Fehlt beim Start
ein aktiver Administrator, schreibt `identity` einen Einladungslink für das Konto `admin` ins Log.

### Zugriff auf ein Projekt prüfen (S1-1b)

```mermaid
sequenceDiagram
  participant B as Browser
  participant C as project.http (ProjectGuard)
  participant A as ProjectAccess
  participant DB as PostgreSQL
  B->>C: GET /api/v1/projects/PT (mit Sitzung)
  C->>A: kann Konto „ansehen“ in PT?
  A->>DB: Gruppen des Kontos, project_member, Aktionen der Rolle im Rechteschema
  DB-->>A: Treffer oder keiner
  A-->>C: ja / nein
  C-->>B: 200 Projekt / 404 project.notFound
```

Ein Administrator darf jedes Projekt lesen und ändern, auch ohne Mitgliedschaft; sein Kennzeichen erweitert aber
nicht die Projektliste unter `GET /api/v1/projects`, die nur Projekte mit „ansehen“ zeigt. Wer ein Projekt nicht sehen
darf, bekommt dieselbe Antwort wie bei einem nicht vorhandenen Projekt (404 `project.notFound`), damit sich der
Schlüssel nicht erraten lässt. Wer es sehen darf, aber eine Änderung ohne „verwalten“ versucht, bekommt 403.
Die Agentengrenze (`off`, `read`, `read_write` mit wählbaren Aktionen; harte Sperre für `approve`, `publish_release`,
`deploy_workflow`, `start_migration`, `approve_plugin` und `administer`) wertet der View `v_project_token_grant_v1` zusammen mit
Zuschnitt, Projektsperre, Widerruf und Ablauf aus. Für Agenten hängt `AccessPredicate` diese Bedingung an dieselbe SQL-Anweisung;
für Menschen bleibt der Wortlaut gleich.

### Board laden

`query` liest `v_agile_item_v2` und `v_workflow_item_v2`, wendet die Rechtebedingung in SQL an und
sortiert nach `status_key, rank` über `work_item_agile_board_idx` (ADR 0008). Ein Ergebnis = eine
SQL-Abfrage.

### Agent dokumentiert im Auftrag (Stufe 1)

Der Agent ruft über den MCP-Server oder direkt `/api/v1` auf. Die API prüft: Rechte des Entwicklers ∩
Zuschnitt des Tokens ∩ Agentengrenze des Projekts, abzüglich der harten Sperre (zustimmen, ablehnen,
Release veröffentlichen, Workflow deployen, Migration starten, Plugin freigeben, verwalten, Tokens
verwalten). Der Verlauf zeigt „Agent X im Auftrag von Y“. Entwürfe:
`docs/superpowers/specs/2026-12-15-agenten-api-design.md` und
`docs/superpowers/specs/2026-12-26-s1-7-api-tokens-ereignisse-design.md`.

Reihenfolge je Aufruf: Token gültig (sonst 401), Endpunkt mit `@TokenAccess` gekennzeichnet (sonst 403), Projekt sichtbar (sonst 404),
Vermerk der Nutzung, Idempotenzschlüssel, Ticket sichtbar, Aktion erlaubt. Schlüssel und Wirkung stehen in einer Transaktion. Die Nutzung wird
nach der Antwort geschrieben, höchstens einmal je Minute, Token und Projekt; Suchen über alle Projekte zählen in jedem lesbaren Projekt.

### Hintergrundarbeit

Domain-Ereignisse landen in derselben Transaktion in der Outbox. Worker (PostgreSQL, `SKIP LOCKED`)
speisen Webhooks, Benachrichtigungen, Planungsaufträge und SSE-Invalidierung. Timer und asynchrone
Aktionen laufen über den Flowable Async Executor.

## 7. Verteilungssicht

| Größenstufe | Benutzer | Aufbau | Nachweis |
|---|---|---|---|
| S | 1–50 | Docker Compose: Anwendung + PostgreSQL; 2 vCPU, 4 GB | Version 1.0 |
| M | 50–1 000 | wie S, dazu Reverse Proxy, Sicherung, Monitoring; 4 vCPU, 8–16 GB | Version 1.0 |
| L | 1 000–10 000 | 2–4 Anwendungsknoten, PostgreSQL mit Replik, S3, Valkey, Helm | nach 1.0 |

Ein Container-Image. Flyway migriert das Fachschema; genau ein Prozess migriert beim Start das
Engine-Schema (Engine startet nach Flyway). Tägliche Sicherung, Datenbank und Dateiablage auf
gemeinsamem Wiederherstellungspunkt. Entwicklung und Tests: Testläufe auf `testbox` über `tb-run`,
lokale CI `tb-ci` über `./ci.sh`; Lastmessungen für G3 auf eigenem Messrechner (E-G3-17).

## 8. Querschnittliche Konzepte

- **Rechte und Sichtbarkeit:** Benutzer → Gruppen → Projektrollen → Berechtigungen; `security_level_id`
  an jedem Ticket, strikte Vererbung (Kind nie restriktiver als Container), Prüfung in SQL (`AccessPredicate`).
- **Tokens im Auftrag:** jeder Zugang außer Sitzung, OAuth2 und Plugins ist auf Projekte und Aktionen
  zugeschnitten, läuft höchstens 90 Tage, ist widerrufbar; Agentengrenze je Projekt, Voreinstellung „aus“. Gespeichert wird nur
  der SHA-256-Wert. Jeder Endpunkt ist für Tokens geschlossen, bis er gekennzeichnet ist; `token-endpoints.txt` hält die Liste fest.
- **Nebenläufigkeit:** `If-Match` mit Revision je Teilressource (Inhalt, Plan, Ablauf, Rang), `412` bei
  Konflikt; Idempotenzschlüssel für Ticket, Kommentar, Übergang und Wiedereröffnen (`platform`); Webhooks mindestens einmal.
- **Vertrag der Schnittstelle:** `docs/api/openapi.json` entsteht im Test aus dem Code (`:app:openApiTest`); Leser und Beschreibung
  nutzen dasselbe Schema, und die Tests über MockMvc prüfen jede Antwort dagegen.
- **Tabellenbesitz:** Kein Modul schreibt fremde Tabellen; einzige Ausnahme die synchrone Kopie von
  `status_key` in `work_item_agile` (ADR 0008, Ablauf mit S1-6b).
- **Ereignisse:** Outbox in derselben Transaktion; SSE trägt nur Invalidierungen, keine Daten.
- **Ausdrücke:** eigener Prüfer mit Positivliste statt Flowable-Ausdrücken; keine Skripte in Workflows.
- **Plugins:** Integrationen als eigener Dienst; UI-Erweiterungen im Sandbox-iframe ohne
  `allow-same-origin`; Aufrufe nur in der Schnittmenge aus Plugin- und Benutzerrechten.
- **Internationalisierung:** i18next, Übersetzungskatalog, kein Text im Code.
- **Sicherheit:** Rich Text serverseitig bereinigt, strenge Content Security Policy, Geheimnisse
  verschlüsselt und rotierbar, Ratenbegrenzung, Audit-Log, SBOM und Schwachstellenprüfung je Release.
- **Tests:** TDD; Unit, Modul-Integration mit echter PostgreSQL (Testcontainers), Ende-zu-Ende mit
  Playwright; Property-Tests für den Rechenkern; Angriffstests für sicherheitskritische Teile; Plan-Form-Tests
  für Leseabfragen.

## 9. Architekturentscheidungen

| ADR | Entscheidung | Status |
|---|---|---|
| [0001](../adr/0001-versionskombination.md) | Versionskombination Flowable 8.0.0, Spring Boot 4.2.0, Modulith 2.2.0, JDK 25, PostgreSQL 18.7; Kotlin 2.4.21; JdbcClient statt jOOQ; i18next | angenommen |
| [0002](../adr/0002-schwellen-und-lastbudgets.md) | Schwellen zu 5.5 und Lastbudgets; Nachträge zur Messung bis E-G3-17 | angenommen; G3 zurückgestellt (E-G3-16) |
| [0003](../adr/0003-workflow-laufzeit.md) | Workflow-Laufzeit Variante B (G1) | angenommen |
| [0004](../adr/0004-netzlimit.md) | Netzlimit 5 000 Aufgaben für synchrone Rechnung (G2 günstig) | angenommen |
| [0005](../adr/0005-gantt-schwelle-bedienbar.md) | Schwellen für „bedienbar“ bei 5 000 Arbeitspaketen | angenommen |
| [0006](../adr/0006-gantt-bibliothek.md) | DHTMLX Gantt 10.1.1 (MIT) statt SVAR hinter dem Adapter | angenommen |
| [0008](../adr/0008-status-key-kopie-im-board.md) | `project_id` in Agile und Workflow, Kopie von `status_key` in Agile, `_v2`-Views | angenommen |

Weitere Entscheidungen des Auftraggebers stehen in `docs/vorlagen/entscheidungen-vor-beginn.md`
(E1–E10, E-G3-1–17, E-AG-1–4) und im Konzept, Abschnitt 19.

## 10. Qualitätsanforderungen

| Ziel | Szenario | Maß / Nachweis |
|---|---|---|
| Q1 Konsistenz | Zwei Benutzer verschieben dasselbe Ticket gleichzeitig | genau einer gewinnt, der andere erhält `412`; Tests der Status-Invariante unter Nebenläufigkeit |
| Q2 Sicherheit | Benutzer oder Agent fragt Liste, Summe oder Board ab | nie Tickets oberhalb seiner Sichtbarkeit; Angriffstests ohne Leck (Abnahme Stufe 1) |
| Q2 Sicherheit | Workflow-Autor schreibt bösartigen Ausdruck | Ausdrucksprüfer lehnt jede Form außerhalb der Positivliste ab (41 Angriffsfälle) |
| Q3 Leistung | Kernoperationen bei 1 Mio. offenen Tickets auf Stufe S | 95./99. Perzentil je Budget aus ADR 0002; Messung zurückgestellt (E-G3-16) |
| Q3 Leistung | Terminrechnung im heißen Projekt | synchron bis 5 000 Aufgaben unter 1 000 ms p95 auf S (ADR 0004) |
| Q3 Leistung | GANTT mit 5 000 Arbeitspaketen | Scrollen und Ziehen innerhalb ADR 0005 (ADR 0006) |
| Q4 Wartbarkeit | Code verletzt Modulgrenze oder Tabellenbesitz | Build bricht |
| Q5 Betrieb | Wiederherstellung nach Ausfall | Datenbank und Dateiablage auf gemeinsamem Punkt; Probe vor 1.0 |

## 11. Risiken und technische Schulden

| Risiko / Schuld | Wirkung | Maßnahme |
|---|---|---|
| G3 nicht gemessen (zurückgestellt) | Budgets kein Freigabekriterium; Nacharbeit an Schema und Leseviews möglich | Nachholung auf manuelcachyPC; Kontrolllauf ausstehend |
| Lizenz bpmn-js nicht juristisch geprüft (G4, E8) | bei Beanstandung Editor auf diagram-js selbst bauen, S4-2 grob doppelt | Antwort von Camunda (2026-12-23); Zusatzerlaubnis und ADR vor Stufe 4 |
| Ausnahme vom Tabellenbesitz (ADR 0008) | Kopie von `status_key` kann abweichen | synchron in derselben Transaktion; Ablauf mit S1-6b, Abgleich |
| Variante B mit zwei Speicherorten bei Timern | Abweichungen zwischen Tabelle und Engine | gemeinsame Bausteine, Abgleich-Job (S1-11) |
| Rechteprüfung CPU-gebunden bei großen Projekten | lange Board- und Zähllaufzeiten | Umbau E-1a; weitere Optimierung nach G3 |
| Prüfung durch eine Person | KI baut schneller als geprüft wird | sicherheitskritische Teile nur nach Vermerk in `docs/nachweise/sicherheitspruefungen.md` |
| Enges BPMN-Profil, feste Dauer ohne Personenkalender | Kritik von Nutzern und Planern | offen benannt, Ausbaustränge nach 1.0 |

## 12. Glossar

| Begriff | Bedeutung |
|---|---|
| Arbeitspaket / Ticket | einzige fachliche Einheit; physisch auf Modultabellen verteilt |
| Agentengrenze | Einstellung je Projekt: Agenten aus, nur lesen, lesen und schreiben |
| Gate (G1–G5) | Entscheidungspunkt der Roadmap mit vorab festgelegter Regel |
| Größenstufe S/M/L | Ausbaustufe nach Benutzerzahl und Hardware |
| Heißes Projekt | Projekt im Lastprofil mit vielen Bearbeitern und großem Abhängigkeitsnetz |
| Leseview | versionierte SQL-View, über die ein Modul Daten für andere bereitstellt |
| Netzlimit | größte Zahl von Aufgaben, die synchron gerechnet wird |
| Outbox | Tabelle für Domain-Ereignisse in derselben Transaktion; Quelle für Worker |
| Status-Invariante | Ein Ticket hat zu jedem Zeitpunkt genau einen gültigen Status |
| `StatusProjector` | einzige Schreibstelle für `status_id` |
| Token im Auftrag | zugeschnittener API-Zugang eines Agenten oder Skripts für einen Entwickler |
| Variante A / B | Workflow-Laufzeit mit Engine-Instanz je Ticket (A) oder Zustand in Tabelle (B, gewählt) |
