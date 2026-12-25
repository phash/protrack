# S1-2a: Arbeitspakete, Typen, Hierarchie, Sichtbarkeit je Container, Kommentare, Historie – Entwurf

Stand: 2026-12-20. Paket S1-2a der Roadmap (Stufe 1, Größe G, Modul `workitem` und Oberfläche, Konzept v3
§4.1, §4.2, §4.4, §9, §12).

## 1. Zweck

Nach S1-1b gibt es Konten, Gruppen, Projekte, Rollen und Sichtbarkeitsstufen, aber noch keine Tickets, die
jemand anlegt. S1-2a macht das Arbeitspaket zur benutzbaren fachlichen Einheit: Typen mit Fähigkeiten,
Eltern und Kinder, Sichtbarkeit je Container, Kommentare und eine Historie, die auch Agenten im Auftrag
sauber ausweist. Darauf bauen S1-2b (freie Felder), S1-3 (Workflow), S1-5 (Abfragen) und S1-7 (REST-API,
Tokens) auf.

Nach G5 baut die KI, und der Auftraggeber prüft allein mit rund 5 Stunden je Woche. Der Entwurf hält den
Umfang deshalb knapp: Dienste, schlichte REST-Pfade und an Oberfläche nur die Verwaltung der Typen. Die
Ticketseite folgt mit S1-6a.

## 2. Ausgangslage

- Schema `workitem` aus Stufe 0:
  - `work_item_type (id, key UNIQUE, capabilities text[])` mit CHECK auf die sechs Fähigkeiten aus §4.2.
  - `work_item_number_seq (project_id, next_number)` mit dem Dienst `WorkItemNumbers` (atomarer Zähler).
  - `work_item` mit allen Spalten aus Konzept §4.1, darunter `description text`, `custom jsonb`,
    `parent_id`, `path ltree` aus den Nummern der Vorfahren, `security_level_id` und `revision`.
    Zusammengesetzter Fremdschlüssel `(project_id, parent_id)`: Eltern im selben Projekt.
  - Trigger `work_item_security_inheritance` (V0006): Die Stufe gehört zum Projekt; ein Kind ist nie
    restriktiver (höherer Rang) als sein Elternteil; beim Update ist ein Ticket nie offener als ein
    direktes Kind. Er liest Ränge über `v_project_security_level_v1`.
  - Leseviews `v_workitem_type_v1 (id, key, capabilities)` und `v_workitem_item_v1` (alle Spalten von
    `work_item`). Sie sind Verträge (`view-contracts/*.txt`) und ändern ihre Spalten nie.
- Es gibt keinen Kotlin-Dienst für Tickets, keine Tabellen für Kommentare und Historie, keine Startdaten
  für Typen. Testdaten und der Datengenerator in `perf` schreiben `work_item_type` und `work_item` direkt.
- Aus S1-1b: `PermissionAction` (13 Aktionen), `ProjectAccess.can`, die Rechteprüfung in SQL
  (`query.AccessPredicate`, liest Gruppen, Rollenrechte und Stufen), Sichtbarkeitsschema mit Vorgabestufe
  je Projekt, `ProjectGuard` (fremdes Projekt antwortet wie fehlendes), `ProjectException` mit `key` und
  Status, Fehlerkatalog der Oberfläche.
- Aus dem Agenten-Entwurf (`docs/superpowers/specs/2026-12-15-agenten-api-design.md` §6.6, §7): Ein Aufruf
  trägt einen Handelnden (Mensch, Agent im Auftrag, später autonomer Agent, System) und einen Auftraggeber;
  jede Änderung im Verlauf trägt Handelnden, Auftraggeber und Token-ID. Tokens selbst kommen mit S1-7.

## 3. Ziele

1. **Feste Typen** als Startdaten: Epic, Story, Task, Bug, Subtask, Phase, Arbeitspaket, Meilenstein, mit
   Fähigkeiten und erlaubten Eltern-Typen (7.2).
2. **Freie Typen** global (Administrator) oder je Projekt (Projektverwalter), mit Schlüssel, Name, Icon,
   Fähigkeiten, erlaubten Eltern-Typen und dem Kennzeichen „darf oben stehen“.
3. **Tickets** anlegen, Titel, Beschreibung, Verantwortlichen und Priorität ändern, innerhalb des Projekts
   umhängen. Die Typregeln (erlaubte Eltern, `subitem`, „darf oben stehen“) gelten bei jedem Schreiben.
4. **Sichtbarkeit je Container:** Die Stufe eines obersten Containers ist setzbar; der ganze Baum darunter
   hat immer dieselbe Stufe (Entscheidungen des Auftraggebers, 7.4).
5. **Kommentare** schreiben, eigene bearbeiten, weich löschen.
6. **Historie** als Anfüge-Protokoll mit Handelndem, Auftraggeber, Token-ID und Auslöser, für jedes
   geänderte Feld und jede Kommentaränderung.
7. **Rich Text** in Beschreibung und Kommentar als Markdown, serverseitig in bereinigtes HTML umgewandelt.
8. **Verwaltung der Typen** in der Oberfläche: global unter „Verwaltung“, je Projekt in den
   Projekteinstellungen.

## 4. Nicht-Ziele

- Ticketseite, Ticketliste, Editor mit Vorschau in der Oberfläche: S1-6a.
- Freie Felder (`custom`, Feldbindungen): S1-2b.
- Status, Workflow, Transitionen: S1-3. Tickets aus S1-2a haben noch keinen Status.
- Planeintrag, Termine, Hochrollen (`schedulable`, `container` für Termine): Stufe 2.
- Sprint, Rang, Board (`sprintable`): S1-6b und Stufe 2.
- Tickets löschen oder archivieren, Typ eines Tickets ändern, Tickets in ein anderes Projekt verschieben.
- Links zwischen Tickets, Anhänge (S1-10), Erwähnungen in Kommentaren, Benachrichtigungen (S1-8).
- Tokens, OpenAPI, Idempotenzschlüssel, Outbox und Echtzeit-Invalidierung: S1-7.
- Abweichende Stufen je Einzelticket (nicht-Container): nach 1.0 (Konzept §9).
- Neuumwandlung aller Texte nach einer Änderung der Positivliste (Auftrag): später; S1-2a speichert nur die
  Version der Umwandlung.
- Pseudonymisierung der Historie (DSGVO): später, eigener Entwurf.
- Historie für Tabellen anderer Module (`work_item_workflow`, `work_item_schedule`, `work_item_agile`): mit
  dem jeweiligen Paket.
- Projektprofile mit Typvorlagen (Konzept §9): später.
- Englische Texte: Stufe 4.

## 5. Anti-Ziele

Was S1-2a scheitern ließe, auch wenn es technisch läuft:

- Ein Benutzer sieht nach dem Setzen einer Container-Stufe oder nach dem Umhängen ein Ticket, das er nach
  dem Modell nicht sehen darf, oder die Antwort verrät die Existenz eines unsichtbaren Tickets.
- Beschreibung oder Kommentar führen in der Oberfläche Skript aus (XSS), auch über Links, Attribute oder
  rohes HTML im Markdown.
- Eine Änderung fehlt in der Historie, oder ein Eintrag lässt sich nachträglich ändern oder fälschen.
- Ein Agent im Auftrag erscheint in Historie oder Kommentar wie ein Mensch.
- Typen eines Projekts werden in einem anderen Projekt sichtbar oder nutzbar.
- Ein Benutzer sperrt sich durch eine Stufenwahl selbst aus seinem Container aus.
- Umhängen öffnet einen vertraulichen Teilbaum ohne das Recht „verwalten“.

## 6. Bauweisen

Entschieden im Gespräch am 2026-12-20 (MR, Auftraggeber; Zusage im Chat, eingetragen durch Claude):

| Frage | Varianten | Gewählt | Grund |
|---|---|---|---|
| Was passiert mit den Nachfahren, wenn die Stufe eines Containers sich ändert? | A: ganzer Teilbaum folgt; B: nur neue Kinder erben | **A** | einfach verständlich (Ticket hat die Stufe seines nächsten Containers); B ließe ein vertrauliches Epic mit öffentlichen Storys zurück |
| Format von Beschreibung und Kommentar | A: Markdown speichern, HTML serverseitig bereinigt; B: HTML aus WYSIWYG-Editor | **A** | Agenten schreiben Markdown; Historie bleibt lesbar; WYSIWYG später möglich |
| Wer schreibt die Historie? | A: der Dienst; B: Datenbank-Trigger mit Sitzungsvariablen | **A** | Handelnder kommt direkt aus dem Kotlin-Kontext, kein stiller leerer Handelnder, testbar, keine Last auf dem heißen Schreibweg (G3) |
| Wann wird Markdown in HTML umgewandelt? | beim Schreiben (beides speichern); beim Lesen | **beim Schreiben** | Lesen bleibt billig für Board und Listen; Positivliste kann über einen späteren Auftrag neu angewandt werden |

Nach der Prüfung durch einen Bauenden entschieden (MR, Auftraggeber, 2026-12-20; Zusage im Chat,
eingetragen durch Claude):

| Frage | Varianten | Gewählt | Grund |
|---|---|---|---|
| Ein sichtbares Kind unter einem unsichtbaren Elternteil: was zeigt die Schnittstelle? | A: Elternteil, Pfad und Historie verbergen; B: Kinder haben immer die Stufe ihres Elternteils | **B** | Das Leck entsteht nicht; kein Verbergen in Antworten und Historie nötig; Kosten: eine vertrauliche Phase kann kein offeneres Epic enthalten |
| Umhängen ändert Stufen im Teilbaum | erlaubt mit „bearbeiten“; ablehnen; „verwalten“ verlangen | **„verwalten“ verlangen** | sonst Umweg um das Setzen der Stufe, auch für Agenten |
| Eine Kaskade nimmt einem Verantwortlichen die Sicht | ablehnen; Verantwortlichen leeren; hinnehmen | **leeren, mit Historie** | ein Einzelner kann Vertraulichkeit nicht blockieren; niemand verantwortet ein Ticket, das er nicht sieht |

Ebenfalls im Gespräch bestätigt: die Vorschläge zu Typen, Tickets, Rechten, Kommentaren, Historie und
Oberfläche, wie sie in 7.1 bis 7.8 stehen.

## 7. Entwurf

### 7.1 Datenmodell (Modul `workitem`, neue Migrationen im Ordner `workitem`)

**`work_item_type` erweitert:**

| Spalte | Bedeutung |
|---|---|
| `name text NOT NULL` | Anzeigename |
| `icon text NOT NULL` | Schlüssel aus einem festen Satz von Icons der Oberfläche |
| `project_id uuid NULL` | `NULL` = global, sonst Typ dieses Projekts (Fremdschlüssel auf `project`, `RESTRICT`) |
| `is_fixed boolean NOT NULL` | fester Typ aus den Startdaten |
| `may_be_root boolean NOT NULL` | darf ohne Elternteil stehen |

- Schlüssel: Regel `KEY` wie bei Gruppen und Rollen. Eindeutig unter den globalen Typen und je Projekt;
  der Schlüssel eines Projekttyps kollidiert nie mit einem globalen Typ. Die bestehende globale
  Eindeutigkeit von `key` wird dafür ersetzt.
- `work_item_type_parent (type_id, parent_type_id)`: erlaubte Eltern-Typen. Ein Projekttyp darf globale
  Typen und Typen desselben Projekts als Eltern nennen; ein globaler Typ nur globale Typen.
- `v_workitem_type_v1` bleibt unverändert; eine neue `v_workitem_type_v2` liefert die zusätzlichen
  Spalten, sobald ein anderes Modul sie braucht.

**`work_item` erweitert:**

- `description` bleibt der Markdown-Quelltext; neu `description_html text` (bereinigtes HTML) und
  `render_version smallint NOT NULL` (Version der Umwandlung).
- `title` 1 bis 255 Zeichen, Beschreibung höchstens 100 000 Zeichen (Festlegung Claude).
- `priority`: optional, 1 (höchste) bis 5 (Festlegung Claude; Konzept nennt keine Skala).
- `reporter_id` = anlegender Auftraggeber.
- `v_workitem_item_v1` bleibt unverändert. `description_html` kommt in eine `v_workitem_item_v2`, wenn
  `query` es braucht (spätestens S1-6a).

**`work_item_comment` (neu):** `id` (UUIDv7), `work_item_id`, `body` (Markdown, höchstens 50 000 Zeichen),
`body_html`, `render_version`, Handelnder (siehe unten), `created_at`, `edited_at`, `deleted_at`,
`deleted_by_principal_id`, `revision`. Ein gelöschter Kommentar behält seine Zeile; Text und HTML werden
geleert.

**`activity` (neu):** `id` (UUIDv7), `work_item_id`, `created_at`, Handelnder, `field` (Schlüssel des
Felds, zum Beispiel `title`, `security_level`, `parent`, `comment`), `old_value jsonb`, `new_value jsonb`,
`cause_kind` (`direct`, `container_level`, `move`), `cause_work_item_id` (Container oder umgehängtes
Ticket, sonst `NULL`), `comment_id` (bei Kommentaränderungen). Index auf (`work_item_id`, `created_at`).
Reines Anfüge-Protokoll: Ein Trigger weist `UPDATE` und `DELETE` ab.

**Handelnder** (gleiche Spalten in `work_item_comment` und `activity`):

| Spalte | Bedeutung |
|---|---|
| `actor_kind text NOT NULL` | `human`, `agent`, `system` (später `autonomous_agent`) |
| `principal_id uuid NULL` | Auftraggeber, Fremdschlüssel auf `app_user` mit `RESTRICT`; `NULL` nur bei `system` |
| `token_id uuid NULL` | Token des Agenten; bis S1-7 immer `NULL`, Fremdschlüssel kommt mit S1-7 |

Ein CHECK verlangt: `human` hat `principal_id` und keinen Token; `agent` hat beides; `system` hat keinen
Auftraggeber. Der Handelnde ist bei `human` der Auftraggeber selbst, bei `agent` der Token.

### 7.2 Startdaten (per Migration)

Feste Typen (global, `is_fixed`), Festlegung Claude nach Konzept §4.2, vom Auftraggeber zu prüfen:

| Schlüssel | Name | Fähigkeiten | erlaubte Eltern | darf oben stehen |
|---|---|---|---|---|
| `epic` | Epic | `container`, `estimable` | `phase` | ja |
| `story` | Story | `estimable`, `sprintable` | `epic`, `phase`, `work_package` | ja |
| `task` | Task | `estimable`, `sprintable` | `epic`, `story`, `phase`, `work_package` | ja |
| `bug` | Bug | `estimable`, `sprintable` | `epic`, `story`, `phase`, `work_package` | ja |
| `subtask` | Subtask | `subitem`, `estimable`, `sprintable` | `story`, `task`, `bug` | nein |
| `phase` | Phase | `container`, `schedulable` | `phase` | ja |
| `work_package` | Arbeitspaket | `container`, `schedulable`, `estimable` | `phase`, `work_package` | ja |
| `milestone` | Meilenstein | `milestone`, `schedulable` | `phase`, `work_package` | ja |

### 7.3 Regeln für Typen

- Feste Typen: Schlüssel, Fähigkeiten, erlaubte Eltern und „darf oben stehen“ sind unveränderlich; Name
  und Icon sind änderbar; nicht löschbar.
- Freie Typen: Name, Icon, erlaubte Eltern und „darf oben stehen“ sind jederzeit änderbar; Fähigkeiten nur,
  solange kein Ticket den Typ nutzt; löschbar nur, solange kein Ticket den Typ nutzt und kein anderer Typ
  ihn als Eltern nennt.
- Ein Typ mit `subitem` darf nicht oben stehen. `milestone` und `container` schließen sich aus.
- Änderungen an erlaubten Eltern wirken nur auf künftiges Anlegen und Umhängen; bestehende Tickets bleiben.
- In einem Projekt nutzbar sind alle globalen Typen und die Typen dieses Projekts.

### 7.4 Regeln für Tickets und Sichtbarkeit

- **Anlegen:** Typ im Projekt nutzbar; mit Elternteil muss der Typ dessen Typ als Eltern erlauben; ohne
  Elternteil muss der Typ oben stehen dürfen. Nummer aus `WorkItemNumbers`, `path` = Pfad des Elternteils
  plus eigene Nummer.
- **Stufe beim Anlegen:** die Stufe des Elternteils, sonst die Vorgabestufe des Projekts. Sieht der
  Anlegende die entstehende Stufe nicht, wird abgelehnt.
- **Gleiche Stufe im ganzen Baum:** Ein Ticket mit Elternteil hat immer genau die Stufe seines Elternteils
  (Entscheidung des Auftraggebers, 6). Wer ein Ticket sieht, sieht damit auch alle seine Vorfahren;
  Elternteil, `path` und Verweise in der Historie verraten nie ein unsichtbares Ticket. Der Dienst sichert
  die Gleichheit; der Trigger aus V0006 (nie restriktiver als das Elternteil) bleibt als Sicherung in der
  Datenbank unverändert.
- **Stufe setzen:** nur an obersten Tickets (ohne Elternteil), deren Typ `container` trägt. Der Container und
  alle Nachfahren bekommen die neue Stufe, in einer Transaktion. Die Zielstufe muss im Sichtbarkeitsschema
  des Projekts liegen und für den Handelnden sichtbar sein. Oberste Tickets ohne `container` behalten die
  Vorgabestufe ihres Anlegens; abweichende Stufen je Einzelticket folgen nach 1.0.
- **Umhängen:** innerhalb des Projekts; das neue Elternteil liegt nicht im eigenen Teilbaum; Typregeln wie
  beim Anlegen; `path` des Teilbaums wird neu geschrieben. Unter ein neues Elternteil gehängt bekommt der
  ganze Teilbaum dessen Stufe. Nach oben gehängt behält der Teilbaum seine Stufe.
- Der Dienst ändert Stufen in einer Reihenfolge, die den Trigger aus V0006 nie verletzt (restriktiver: von
  oben nach unten; offener: von unten nach oben), und sperrt den Teilbaum vorher in fester Reihenfolge.
- **Verantwortlicher:** muss das Ticket sehen dürfen. Verliert ein Verantwortlicher durch Stufe setzen oder
  Umhängen die Sicht auf ein Ticket des Teilbaums, wird er dort geleert; die Historie vermerkt das als
  Änderung des Felds `owner` mit Auslöser (Entscheidung des Auftraggebers, 6).
- Jede Änderung erhöht `revision` jeder betroffenen Zeile. Schreibende Aufrufe tragen die erwartete
  Revision (`If-Match`); passt sie nicht, antwortet der Server mit 412 (Festlegung Claude; S1-7
  verallgemeinert das).

### 7.5 Rechte

Alle Prüfungen nutzen dieselbe Quelle wie die Rechteprüfung in SQL (Rollenrechte und Stufen); ein Ticket,
das der Benutzer nicht sieht, antwortet wie ein fehlendes (404).

| Vorgang | Recht |
|---|---|
| Ticket lesen, Kommentare und Historie lesen | „ansehen“ am Ticket |
| Ticket anlegen | „anlegen“ im Projekt, Elternteil sichtbar |
| Felder ändern, umhängen | „bearbeiten“ am Ticket; beim Umhängen auch am neuen Elternteil |
| Umhängen, das Stufen im Teilbaum ändert | zusätzlich „verwalten“ im Projekt (sonst wäre Umhängen ein Umweg um das Setzen der Stufe, auch für Agenten) |
| Stufe eines obersten Containers setzen | „verwalten“ im Projekt, Container sichtbar, Zielstufe sichtbar |
| Kommentar schreiben | „bearbeiten“ am Ticket |
| eigenen Kommentar bearbeiten oder löschen | Autor (gleicher Auftraggeber) und „bearbeiten“ |
| fremden Kommentar löschen | „verwalten“ im Projekt |
| globale Typen verwalten | Admin-Kennzeichen |
| Typen eines Projekts verwalten | „verwalten“ im Projekt oder Admin |

Die Agentengrenze und der Zuschnitt von Tokens greifen ab S1-7; die Dienste nehmen den Handelnden schon
jetzt als Parameter entgegen.

### 7.6 Rich Text

- Eingang ist Markdown (CommonMark mit Tabellen und Durchstreichen). Rohes HTML im Markdown wird als Text
  ausgegeben, nicht übernommen.
- Umwandlung mit commonmark-java, danach Bereinigung des HTML mit dem OWASP Java HTML Sanitizer über eine
  Positivliste: Absätze, Zeilenumbruch, Überschriften, Hervorhebung, Code, Codeblock, Zitat, Listen,
  Tabellen, Trennlinie, Links. Links nur `http`, `https`, `mailto`, mit `rel="nofollow noopener
  noreferrer"`. Keine Bilder (Anhänge erst S1-10), keine Attribute für Stil oder Ereignisse.
- Gespeichert werden Quelltext, HTML und `render_version`. Die Oberfläche zeigt nur das gespeicherte HTML.
- Neue Abhängigkeiten (Lizenzen BSD-2-Clause und Apache-2.0, verträglich mit AGPL-3.0) kommen in
  `gradle/libs.versions.toml`.

### 7.7 Historie

- Der Dienst schreibt sie in derselben Transaktion wie die Änderung: ein Eintrag je geändertem Feld und
  Ticket; beim Anlegen ein Eintrag `created`.
- Werte in `old_value`/`new_value`: Text als Zeichenkette, Verweise als ID (Stufe, Elternteil,
  Verantwortlicher), Beschreibung als Markdown-Quelltext.
- Setzen einer Container-Stufe und Umhängen schreiben für jedes betroffene Ticket einen eigenen Eintrag mit
  `cause_kind` und `cause_work_item_id`, als eine SQL-Anweisung (`INSERT … SELECT` über den Teilbaum).
- Kommentare: `comment_added`, `comment_edited` (alter und neuer Text), `comment_deleted`.
- Ein Architekturtest stellt sicher, dass nur die Dienste in `workitem.internal` in `work_item`,
  `work_item_comment` und `activity` schreiben.

### 7.8 Modulschnitt und HTTP-Schnittstelle

- Alles liegt im Modul `workitem` (Tabellen, Dienste, `workitem.http`). Lesen aus `project` und `identity`
  nur über deren versionierte Views und öffentliche Schnittstellen; keine Zyklen zwischen Modulen.
- Ein gemeinsamer Typ für den Handelnden (`Actor`: Art, Auftraggeber, Token) liegt dort, wo ihn auch
  `workflow` und spätere Module nutzen können, ohne Zyklus (Festlegung dem Bauenden überlassen, 9).
- REST unter `/api/v1`, JSON, Fehler als `problem+json` mit `key`:
  - `GET/POST /projects/{key}/work-items`, `GET/PATCH /projects/{key}/work-items/{number}`
  - `GET /projects/{key}/work-items/{number}/children`
  - `PUT /projects/{key}/work-items/{number}/parent`, `PUT …/security-level`
  - `GET/POST …/comments`, `PATCH/DELETE …/comments/{id}`, `GET …/activity`
  - `GET/POST/PATCH/DELETE /admin/work-item-types…` (global)
  - `GET/POST/PATCH/DELETE /projects/{key}/work-item-types…` (Typen des Projekts; `GET` liefert auch die
    globalen)
- Die Liste `GET /projects/{key}/work-items` liefert nur oberste Tickets mit Seitenweise-Abruf; Filter und
  Suche folgen mit S1-5.

### 7.9 Oberfläche

- Verwaltung → Typen (Administrator): Liste fester und freier globaler Typen; freie anlegen, bearbeiten,
  löschen; feste nur Name und Icon. Formular: Schlüssel, Name, Icon aus festem Satz, Fähigkeiten,
  erlaubte Eltern, „darf oben stehen“. Gesperrte Felder sind als gesperrt erkennbar, mit Grund.
- Projekteinstellungen → Typen (Projektverwalter): dieselbe Maske für Typen des Projekts, globale Typen nur
  lesend.
- Alle Texte über den Katalog, neue Fehlerschlüssel in `errorKeys.ts`, `errors.json` und
  `errorKeys.test.ts`.

### 7.10 Nachtrag in Konzept und Roadmap

- Konzept §4.2: Geltungsbereich und Verwaltung freier Typen, „darf oben stehen“, Regeln aus 7.3.
- Konzept §4.4: Handelnder, Auftraggeber, Token-ID, Auslöser; Schreiben durch den Dienst.
- Konzept §9: In 1.0 hat ein Kind immer die Stufe seines Elternteils; gesetzt wird sie am obersten
  Container und zieht den ganzen Baum mit; Umhängen übernimmt die Stufe des neuen Elternteils und braucht
  „verwalten“, wenn sich Stufen ändern; Verantwortliche ohne Sicht werden geleert.
- Konzept §12: Markdown als Format, Umwandlung und Bereinigung beim Schreiben.
- Roadmap: S1-6a nennt den Editor mit Vorschau; Stand-Block und Prüfhistorie.

## 8. Prüfung

- Stufe setzen: restriktiver und offener, tiefer Baum mit verschachtelten Containern (alle gleich),
  Setzen an einem Ticket mit Elternteil (abgelehnt), Zielstufe nicht sichtbar (abgelehnt), Trigger nie
  verletzt, Rechteprüfung in SQL zeigt danach genau die erwarteten Tickets, Verantwortliche ohne Sicht
  geleert mit Historie.
- Umhängen: in den eigenen Teilbaum (abgelehnt), Typregeln, Stufe des neuen Elternteils im ganzen
  Teilbaum, `path` korrekt, Nachher-Sichtbarkeit, Stufenänderung nur mit „verwalten“, nach oben ohne
  Stufenänderung mit „bearbeiten“.
- Gleichzeitig: zwei Stufenänderungen im selben Teilbaum, Umhängen während Stufenänderung, ohne 500 und
  ohne verletzten Trigger.
- Typen: Regeln aus 7.3, Projekttypen in fremdem Projekt nicht sichtbar und nicht nutzbar, Startdaten auf
  separat migrierter Datenbank.
- Rich Text: Angriffssammlung (Skript, `javascript:`-Links, Ereignis-Attribute, `data:`-URIs, rohes HTML,
  verschachtelte und kodierte Tricks); erwartetes HTML für jedes erlaubte Element.
- Historie: Eintrag je Feld, Auslöser bei Kaskade und Umhängen, Handelnder für `human`, CHECK-Regeln für
  `agent` und `system`, `UPDATE`/`DELETE` auf `activity` abgewiesen.
- Kommentare: Rechte für eigene und fremde, weiches Löschen, Historie.
- HTTP: unsichtbares Ticket antwortet wie fehlendes, auf allen Pfaden; 412 bei falscher Revision.
- Planform und Datengenerator in `perf` laufen weiter; neue Pflichtspalten sind im Generator befüllt.
- Oberfläche: Typverwaltung mit Vitest und einem Playwright-Fall.
- Rauchtest auf der testbox über REST: Typ anlegen, Epic mit Story und Subtask, Epic vertraulich, Mitglied
  ohne Freigabe sieht nichts mehr, Kommentar, Historie.

## 9. Dem Bauenden überlassen

- Nummern der Migrationen, Namen der Fehlerschlüssel, genaue Körper der REST-Aufrufe.
- Wo der Typ `Actor` liegt (Modul `common` oder ein eigenes kleines Modul), solange keine Zyklen entstehen.
- Wie die Reihenfolge beim Ändern der Stufen im Teilbaum umgesetzt wird.
- Genaue Versionen von commonmark-java und OWASP Java HTML Sanitizer (aktuelle stabile Fassung).
- Der Satz der Icons (rund 20, aus einer bereits genutzten oder freien Icon-Sammlung).
- Anpassung bestehender Testdaten, die Typen mit Schlüsseln wie `epic` anlegen.

## 10. Nachträge aus dem Bau (2026-12-25)

- **Höchstens 50 Ebenen je Baum.** `phase` und `work_package` dürfen in sich selbst liegen. Ohne Grenze wuchs
  PostgreSQL 18.7 beim Einfügen in den GiST-Index über `path` ab rund 254 Ebenen auf etwa 6 GB und wurde beendet,
  der ganze Server ging in die Wiederherstellung. Anlegen und Umhängen antworten darüber mit 409
  `workItem.tooDeep`; ein CHECK auf `work_item.path` sichert dasselbe in der Datenbank.
- **Sperrreihenfolge** beim Umhängen und beim Setzen der Stufe: Zählerzeile des Projekts, Zeile des
  Sichtbarkeitsschemas und Projektzeile (beide `FOR SHARE`), beim Setzen der Stufe die Zielstufe, dann die Tickets.
  Sonst verklemmen sich beide Vorgänge mit einem Schemawechsel oder dem Löschen einer Stufe. Die Schemazeile sperrt
  auch das Anlegen, damit sich Ränge nicht mitten in der Prüfung des Triggers verschieben.
- **`inUse` eines Typs** ist im Projektpfad nur für projekteigene Typen und nur für Verwaltende gesetzt, sonst
  `null`. Sonst ließe sich daran erkennen, dass es unsichtbare Tickets dieses Typs gibt. Bewusste Ausnahme von
  Abschnitt 5: Verwaltende ohne Freigabe für eine Stufe erfahren bei eigenen Typen, Administratoren bei globalen, dass
  irgendein Ticket den Typ nutzt, aber weder Nummer noch Titel noch Stufe. Sonst wäre die Sperre nicht erklärbar.
- **Historie:** Beim Umhängen bekommt jeder Nachfahre einen Eintrag `path` ohne alten und neuen Wert, weil alte Pfade
  Nummern unsichtbarer Tickets verraten könnten. Frühere Fassungen eines gelöschten Kommentars bleiben in `activity`
  gespeichert und werden beim Lesen ausgeblendet; aus der Kommentarzeile selbst ist der Text entfernt.
- **HTTP:** Fehlt `If-Match`, ist die Antwort 428 `request.ifMatchMissing`.
- **Offen: Verantwortliche ohne Sicht.** Geleert wird nur beim Umhängen und beim Ändern der Stufe (7.4). Verliert jemand
  die Sicht durch geänderte Gruppen, Rollen, Freigaben oder Mitgliedschaften, bleibt der Eintrag stehen.
- **Offen: Verklemmung zweier Schemawechsel.** Wechseln zwei Administratoren gleichzeitig das Sichtbarkeitsschema
  desselben Projekts, während ein dritter Vorgang dessen Stufen ändert, kann der zweite Wechsel beim Wiederholen
  verklemmen (`JdbcProjects.assignSecurityScheme`, älter als S1-2a, durch Lesen gefunden, nicht nachgestellt).
- **Für die Messung (E-G3-16):** Jedes Anlegen, Umhängen und Setzen der Stufe sperrt die Schemazeile `FOR SHARE`, die sich
  viele Projekte teilen können.
- **Offen bis S1-7:**
  - Die Listen der Kindtickets und der Kommentare haben keine Seiten und liefern Beschreibung und Text mit. Eine Seite der
    Historie kann alte und neue Beschreibungen in voller Länge enthalten. Vor der OpenAPI-Beschreibung ist zu entscheiden,
    ob die Listen Seiten bekommen und lange Texte weglassen.
  - Bearbeitet ein Agent im Auftrag den Kommentar eines Menschen, nennt die Historie den Agenten, der Kommentar selbst
    aber weiter den Menschen. Vor den Tokens im Auftrag ist zu entscheiden, ob der letzte Bearbeiter am Kommentar steht
    oder Agenten menschliche Kommentare nicht bearbeiten dürfen.
  - In `identity.http` und `project.http` wird bei unpassendem `Accept` vermutlich erst geschrieben und dann 406
    gemeldet (im Quelltext gesehen, nicht getestet); `workitem.http` lehnt vorher ab.
