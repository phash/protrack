# S1-2a Arbeitspakete, Typen, Hierarchie, Sichtbarkeit je Container, Kommentare, Historie – Umsetzungsplan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Tickets mit festen und freien Typen, Hierarchie, einheitlicher Sichtbarkeitsstufe je Baum, Kommentaren und Anfüge-Historie, dazu REST-Pfade und die Verwaltung der Typen in der Oberfläche.

**Architecture:** Alles im Modul `workitem` (öffentliche Schnittstellen in `org.protrack.workitem`, JDBC in `workitem.internal`, Controller in `workitem.http`). Rechte fragt `workitem` über eine neue Methode von `project.ProjectAccess` ab, die dieselben Views liest wie die Rechteprüfung in SQL. Änderungen an der Baumstruktur sind je Projekt über die Zeile in `work_item_number_seq` serialisiert.

**Tech Stack:** Kotlin 2.4, Spring Boot 4.2, Jackson 3, PostgreSQL 18.7 (ltree), Flyway, commonmark-java, OWASP Java HTML Sanitizer, Testcontainers; React 19, i18next, Vitest, Playwright.

**Spec:** `docs/superpowers/specs/2026-12-20-s1-2a-arbeitspakete-design.md`

## Global Constraints

- Nichts aus S1-2b (freie Felder), S1-3 (Status), S1-6a (Ticketseite) oder S1-7 (Tokens, OpenAPI, Outbox) vorwegnehmen (Spec §4).
- Unverändert bleiben: `query.internal.AccessPredicateSql`, der Trigger `work_item_security_inheritance` (V0006), die Views `v_workitem_type_v1` und `v_workitem_item_v1` samt `view-contracts/*.txt`. Keine neue Ausnahme in `OwnershipScanner`.
- Rang 0 ist die offenste Stufe, höherer Rang ist restriktiver.
- Ein Ticket mit Elternteil hat immer genau die Stufe seines Elternteils.
- Grenzen: Titel 1 bis 255 Zeichen (nach `trim`), Beschreibung 100 000, Kommentar 50 000 Zeichen, Priorität 1 bis 5 oder leer.
- Das Admin-Kennzeichen öffnet keine Tickets, Kommentare oder Historie; es erlaubt nur die Verwaltung der Typen.
- Ein unsichtbares Ticket antwortet auf jedem Pfad wie ein fehlendes: 404 `workItem.notFound`; ein unsichtbares Projekt 404 `project.notFound`.
- SQL nur in `workitem.internal`; Schlüssel von Typen nach derselben Regel wie `project.internal.KEY` (`^[a-z][a-z0-9-]{1,31}$`), feste Typen dürfen `_` enthalten (`work_package`).
- Fremdschlüssel über Modulgrenzen nur `ON DELETE RESTRICT`.
- Fehler: `WorkItemException(key, status)` analog `ProjectException`, Abbildung in `web.ProblemHandler`. Jeder neue Schlüssel steht in `web/src/api/errorKeys.ts`, `web/src/locales/de/errors.json` und `web/src/api/errorKeys.test.ts`.
- Ein roter Planform-Test wird nicht durch Anpassen der Erwartung grün gemacht, sondern gemeldet.
- `PostgresTestBase.cleanDatabase()` leert auch Startdaten; Startdaten nur auf einer eigens migrierten Datenbank prüfen (Muster `ProjectSchemeSchemaIT`).
- Testläufe nur auf testbox über `tb-run` (rsync-Vorlage im Plan S1-1b, Global Constraints). Nie `./gradlew --stop`, keine fremden Queue-Einträge anfassen.
- Kein Text fest im Code. Commits auf Deutsch, Ende `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`.

## Review Focus

1. Umhängen und Stufe setzen laufen gleichzeitig im selben Baum: beide enden ohne 500, danach hat der ganze Baum eine Stufe. – Test in Task 5.
2. `PATCH` setzt einen Verantwortlichen, während eine Kaskade ihm die Sicht nimmt: am Ende ist er geleert oder die Zuweisung abgelehnt, nie bleibt ein Verantwortlicher ohne Sicht. – Test in Task 5.
3. `PATCH` mit fehlendem Feld ändert nichts, mit `null` leert es; `title: null` ist 400. – Test in Task 7.
4. Elternteil, das der Benutzer nicht sieht, beim Anlegen oder Umhängen: Antwort wie bei nicht vorhandener Nummer. – Test in Task 7.
5. Geänderter Wert gleich altem Wert: kein Historieneintrag, `revision` bleibt. – Test in Task 4.

---

### Task 0: Konzept und Roadmap

**Files:** Modify `docs/konzept-v3.md` (§4.2, §4.4, §9, §12, Änderungstabelle), `docs/roadmap.md` (Zeile S1-6a, Prüfhistorie)

- [x] **Step 1:** Nachträge nach Spec 7.10, je Abschnitt als Punkt „Nachtrag 2026-12-25, Entwurf `docs/superpowers/specs/2026-12-20-s1-2a-arbeitspakete-design.md`“. §15.1 erhält den Hinweis, dass die menschliche Prüfung ab S1-2a nach dem Merge folgt (E-S1-1).
- [x] **Step 2:** Roadmap: S1-6a nennt „Editor mit Vorschau für Beschreibung und Kommentar“; Prüfhistorie ergänzen. Größen bleiben.
- [x] **Step 3:** Doku-Tests (`*RepositoryLayoutTest*`, `*DecisionRecordTest*`) grün, Commit `docs: Nachträge zu S1-2a in Konzept und Roadmap`.

### Task 1: Schema, Startdaten, Testdaten, Datengenerator

**Files:**
- Create: `app/src/main/resources/db/migration/workitem/V0024__workitem_types_comments_activity.sql`
- Modify: `app/src/test/kotlin/org/protrack/testsupport/TestData.kt`, `app/src/test/kotlin/org/protrack/workitem/WorkItemSchemaIT.kt`, `perf/src/main/kotlin/org/protrack/perf/data/CopyDataGenerator.kt` und seine Tests
- Test: `app/src/test/kotlin/org/protrack/workitem/WorkItemTypeSchemaIT.kt`, `ActivitySchemaIT.kt`

**Interfaces – Produces:**
- `work_item_type` neu: `name text NOT NULL`, `icon text NOT NULL`, `project_id uuid NULL REFERENCES project ON DELETE RESTRICT`, `is_fixed boolean NOT NULL DEFAULT false`, `may_be_root boolean NOT NULL DEFAULT true`. Statt `UNIQUE (key)` zwei partielle eindeutige Indizes: `(key) WHERE project_id IS NULL`, `(project_id, key) WHERE project_id IS NOT NULL`. CHECKs: `subitem` schließt `may_be_root` aus; `milestone` und `container` schließen sich aus; `is_fixed` nur mit `project_id IS NULL`.
- `work_item_type_parent (type_id, parent_type_id, PK beide)`, `type_id` mit `ON DELETE CASCADE`, `parent_type_id` mit `ON DELETE RESTRICT`.
- `work_item` neu: `description_html text`, `render_version smallint NOT NULL DEFAULT 1`, CHECKs auf Titel- und Beschreibungslänge und Priorität. Index auf `(project_id, parent_id)`, falls keiner besteht.
- `work_item_comment` und `activity` mit den Spalten aus Spec 7.1; `activity.cause_kind` mit CHECK auf `direct`, `container_level`, `move`; Index `activity (work_item_id, created_at)`; Trigger `activity_append_only` weist `UPDATE` und `DELETE` mit SQLSTATE 23514 ab. (`TRUNCATE` der Testbasis bleibt möglich.)
- CHECK für den Handelnden in beiden Tabellen: `human` mit `principal_id` ohne `token_id`; `agent` mit beiden; `system` ohne beide.
- Startdaten: acht feste Typen nach Spec 7.2 mit festen UUIDs, dazu die erlaubten Eltern.
- Die Migration bricht wie V0023 mit `RAISE EXCEPTION` ab, wenn `work_item_type` oder `work_item` schon Zeilen enthält.
- `TestData.type(key, capabilities, parents: Set<UUID> = emptySet(), mayBeRoot: Boolean = "subitem" !in capabilities, projectId: UUID? = null)`; `name` = Schlüssel, `icon` = `task`.
- Der Datengenerator füllt die neuen Pflichtspalten und kollidiert nicht mit den Startdaten (Schlüssel mit Präfix `perf_`, sofern keine Abfrage die Schlüssel nennt; sonst die Startdaten nutzen). Zahl und Verteilung der Tickets bleiben gleich.

- [x] **Step 1: Failing tests.** `WorkItemTypeSchemaIT`: acht feste Typen mit genau den Fähigkeiten, Eltern und `may_be_root` aus Spec 7.2 (eigens migrierte Datenbank); gleicher Schlüssel in zwei Projekten erlaubt, zweimal global oder zweimal im selben Projekt nicht; `subitem` mit `may_be_root` und `milestone` mit `container` abgelehnt. `ActivitySchemaIT`: `UPDATE` und `DELETE` abgewiesen; jede verbotene Kombination von `actor_kind`, `principal_id`, `token_id` abgewiesen, je erlaubte angenommen.
- [x] **Step 2:** Tests laufen lassen, Expected: FAIL.
- [x] **Step 3:** Migration, `TestData`, Generator.
- [x] **Step 4:** `./gradlew ktlintCheck :app:test :app:integrationTest :perf:test :perf:integrationTest` grün.
- [x] **Step 5:** Commit `feat(workitem): Schema für Typen, Kommentare und Historie`.

### Task 2: Rich Text

**Files:**
- Create: `app/src/main/kotlin/org/protrack/workitem/internal/RichText.kt`
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts`, `THIRD-PARTY-NOTICES.md`
- Test: `app/src/test/kotlin/org/protrack/workitem/internal/RichTextTest.kt`, `app/src/test/resources/richtext-attacks.tsv`

**Interfaces – Produces:** `class RichText { fun render(markdown: String): String; companion object { const val VERSION: Short = 1 } }` (Spring-Komponente, zustandslos, threadsicher). commonmark-java mit Tabellen und Durchstreichen, `escapeHtml(true)`, danach OWASP-Positivliste aus Spec 7.6.

- [x] **Step 1: Failing tests:** erwartetes HTML je erlaubtem Element; Link mit `http`, `https`, `mailto` erhält `rel="nofollow noopener noreferrer"`; Bilder entfallen; je Zeile der Angriffssammlung (mindestens 25: `<script>`, `<svg onload>`, `javascript:` in Groß-/Kleinschreibung, mit Tab, Zeilenumbruch und HTML-Entities, `data:`, `vbscript:`, Autolinks, Referenzlinks, Ausbruch aus Codeblock-Infozeile und Linktitel) ergibt das geparste Ergebnis nur Elemente und Attribute der Positivliste. Geprüft wird am geparsten Baum, nicht per Textsuche. 100 000 Zeichen tief verschachtelter Zitate und Listen brechen nicht mit `StackOverflowError` ab und dauern unter 5 s.
- [x] **Step 2:** FAIL bestätigen, implementieren, grün.
- [x] **Step 3:** Commit `feat(workitem): Markdown mit bereinigtem HTML`.

### Task 3: Typen (Fachlogik)

**Files:** Create `workitem/WorkItemException.kt`, `workitem/WorkItemTypes.kt`, `workitem/internal/JdbcWorkItemTypes.kt`; Test `workitem/WorkItemTypesIT.kt`

**Interfaces – Produces:**
- `class WorkItemException(val key: String, val status: Int) : RuntimeException(key)`
- `enum class Capability(val key: String)` mit den sechs Fähigkeiten und `fromKey`
- `data class WorkItemType(id: UUID, key: String, name: String, icon: String, projectId: UUID?, isFixed: Boolean, mayBeRoot: Boolean, capabilities: Set<Capability>, parentTypeIds: Set<UUID>, inUse: Boolean)`
- `data class TypeDraft(key, name, icon, capabilities, parentTypeIds, mayBeRoot)`, `data class TypeChange(name, icon, capabilities, parentTypeIds, mayBeRoot)`
- `interface WorkItemTypes { fun global(): List<WorkItemType>; fun usableIn(projectId: UUID): List<WorkItemType>; fun create(projectId: UUID?, draft: TypeDraft): WorkItemType; fun update(projectId: UUID?, id: UUID, change: TypeChange): WorkItemType; fun delete(projectId: UUID?, id: UUID); companion object { val ICONS: Set<String> } }`. `projectId` ist der Geltungsbereich: Ein Typ außerhalb davon ist `type.notFound`.
- Fehler: `type.keyInvalid` 400, `type.keyTaken` 409, `type.notFound` 404, `type.fixed` 409, `type.inUse` 409, `type.usedAsParent` 409, `type.capabilitiesConflict` 400, `type.parentInvalid` 400, `type.iconUnknown` 400.
- Anlegen nimmt `LOCK TABLE work_item_type IN SHARE ROW EXCLUSIVE MODE`, damit globaler und Projektschlüssel nicht gleichzeitig entstehen. Ändern der Fähigkeiten sperrt die Typzeile `FOR UPDATE`; Anlegen von Tickets nimmt sie `FOR SHARE` (Task 4), damit kein Ticket zwischen Prüfung und Änderung entsteht.

- [x] **Step 1: Failing tests:** jede Regel aus Spec 7.3 einzeln; Schlüssel eines Projekttyps gleich einem globalen und umgekehrt abgelehnt, auch bei zwei gleichzeitigen Transaktionen; Projekttyp aus Projekt A ist in B weder sichtbar noch als Eltern-Typ nennbar; globaler Typ nennt keinen Projekttyp als Eltern.
- [x] **Step 2:** FAIL bestätigen, implementieren, grün, Commit `feat(workitem): feste und freie Typen`.

### Task 4: Tickets anlegen, lesen, ändern; Historie

**Files:**
- Create: `common/Actor.kt`, `workitem/WorkItems.kt`, `workitem/internal/JdbcWorkItems.kt`, `workitem/internal/ActivityLog.kt`
- Modify: `project/ProjectAccess.kt`, `project/internal/JdbcProjectAccess.kt`
- Test: `workitem/WorkItemsIT.kt`, `workitem/WorkItemWriteSiteTest.kt`, `project/ProjectAccessIT.kt`

**Interfaces – Produces:**
- `common.Actor`: `enum class ActorKind(key) { HUMAN, AGENT, SYSTEM }`, `class Actor private constructor(kind, principalId: UUID?, tokenId: UUID?)` mit `Actor.human(principalId)`, `Actor.agent(principalId, tokenId)`, `Actor.SYSTEM`; andere Kombinationen sind nicht konstruierbar.
- `ProjectAccess.clearedLevels(userId: UUID, projectId: UUID, action: PermissionAction): Set<UUID>`: Projektstufen (`v_project_security_level_v1.id`), an denen der Benutzer die Aktion hat. Gleiche Views und gleiche Bedingung wie `AccessPredicateSql` (`sl.rank <= rg.clearance_rank`).
- `data class WorkItem(id, projectId, number, typeId, title, description, descriptionHtml, parentId, parentNumber, path, ownerId, reporterId, priority, securityLevelId, revision)`
- `data class NewWorkItem(typeId, title, description?, parentNumber?, ownerId?, priority?)`
- `sealed interface Change<out T> { data object Keep; data class Set<T>(val value: T) }`, `data class WorkItemChange(title: Change<String>, description: Change<String?>, ownerId: Change<UUID?>, priority: Change<Int?>)`
- `interface WorkItems { fun create(actor, projectId, new): WorkItem; fun find(actor, projectId, number): WorkItem; fun roots(actor, projectId, afterNumber: Long?, limit: Int): List<WorkItem>; fun children(actor, projectId, number): List<WorkItem>; fun update(actor, projectId, number, expectedRevision: Long, change): WorkItem; … Task 5 }`. `roots` nach `number` aufsteigend, `limit` 1 bis 100.
- Rechte nach Spec 7.5, geprüft in derselben Transaktion nach der Zeilensperre. Sichtbar ohne „bearbeiten“: 403 `auth.forbidden`.
- `ActivityLog` schreibt nur innerhalb einer laufenden Transaktion (`Propagation.MANDATORY`).
- Fehler: `workItem.notFound` 404, `workItem.titleInvalid` 400, `workItem.descriptionTooLong` 400, `workItem.priorityInvalid` 400, `workItem.typeNotAllowedHere` 409 (Elternregel), `workItem.typeNotRoot` 409, `workItem.ownerCannotSee` 409, `workItem.levelNotVisible` 409, `workItem.revisionConflict` 412, `type.notFound` 404.
- Strukturänderungen (anlegen, umhängen, Stufe setzen) sperren zuerst die Zeile des Projekts in `work_item_number_seq` `FOR UPDATE` (vorher anlegen, falls sie fehlt); `update` sperrt nur die eigene Ticketzeile.

- [x] **Step 1: Failing tests:** Anlegen mit und ohne Elternteil (Pfad, Nummer, Stufe, `reporter`, Eintrag `created`); jede Typregel; Vorgabestufe nicht sichtbar → abgelehnt; Eintrag je geändertem Feld mit altem und neuem Wert und Handelndem; unveränderter Wert ohne Eintrag und ohne neue Revision (Review Focus 5); falsche Revision; Verantwortlicher ohne Sicht abgelehnt; schlägt die Historie fehl, ist auch die Änderung zurückgerollt. `clearedLevels` liefert für zufällige Rollen, Freigaben und Benutzer dieselbe Menge wie `AccessPredicate` (mindestens 100 Seeds). `WorkItemWriteSiteTest` (Muster `StatusWriteSiteTest`): nur Dateien in `workitem/internal` schreiben `work_item`, `work_item_comment`, `activity`.
- [x] **Step 2:** FAIL bestätigen, implementieren, grün, Commit `feat(workitem): Tickets mit Historie`.

### Task 5: Umhängen und Stufe setzen

**Files:** Modify `workitem/WorkItems.kt`, `workitem/internal/JdbcWorkItems.kt`; Create `workitem/internal/SubtreeWriter.kt`; Test `workitem/WorkItemTreeIT.kt`, `workitem/WorkItemTreeConcurrencyIT.kt`

**Interfaces – Produces:** `fun move(actor, projectId, number, expectedRevision, newParentNumber: Long?): WorkItem`, `fun setSecurityLevel(actor, projectId, number, expectedRevision, schemeLevelId: UUID): WorkItem`. Fehler zusätzlich: `workItem.moveIntoSubtree` 409, `workItem.levelNotRootContainer` 409, `workItem.levelUnknown` 400.

**Algorithmus:** Projektzeile sperren, Teilbaum (`path <@ wurzel`) nach `path` sortiert `FOR UPDATE` sperren. Neue Stufe restriktiver: Tiefe für Tiefe von oben nach unten, je Tiefe eine `UPDATE`-Anweisung; offener: von unten nach oben. Beim Umhängen wechselt `parent_id` der Wurzel in derselben Anweisung wie ihre Stufe. `path` = Pfad des neuen Elternteils plus `subpath(path, nlevel(alter Wurzelpfad) - 1)`. `revision` jeder betroffenen Zeile steigt je Vorgang genau um 1. Verantwortliche: je verschiedenem `owner_id` im Teilbaum `clearedLevels(owner, projekt, VIEW)`; fehlt die neue Stufe, wird er geleert. Historie als `INSERT … SELECT` mit `cause_kind` und `cause_work_item_id`; die Wurzel selbst trägt `direct`.

- [x] **Step 1: Failing tests:** alle Fälle aus Spec §8 „Stufe setzen“, „Umhängen“; Umhängen mit Stufenänderung ohne „verwalten“ → 403 und nichts geändert; Umhängen auf dasselbe Elternteil ändert nichts; nach jeder Operation prüft ein Helfer für den ganzen Baum: gleiche Stufe wie das Elternteil, `path` stimmt mit der `parent_id`-Kette überein, kein Verantwortlicher ohne Sicht. Nebenläufig (Review Focus 1 und 2): je 20 Runden mit zwei Threads für Stufe gegen Stufe, Stufe gegen Umhängen, Umhängen über Kreuz (A unter B, B unter A), Kaskade gegen `PATCH owner`, Anlegen eines Kindes gegen Stufe; erlaubt sind nur Erfolg oder `WorkItemException`, danach gilt der Helfer.
- [x] **Step 2:** FAIL bestätigen, implementieren, grün, Commit `feat(workitem): Umhängen und Sichtbarkeitsstufe je Container`.

### Task 6: Kommentare und Lesen der Historie

**Files:** Create `workitem/Comments.kt`, `workitem/internal/JdbcComments.kt`; Test `workitem/CommentsIT.kt`

**Interfaces – Produces:**
- `data class Comment(id, workItemId, body: String?, bodyHtml: String?, actorKind, principalId, tokenId, createdAt, editedAt, deletedAt, revision)`; bei gelöschten sind `body` und `bodyHtml` `null`.
- `interface Comments { list(actor, projectId, number): List<Comment>; add(actor, projectId, number, body); edit(actor, projectId, number, id, expectedRevision, body); delete(actor, projectId, number, id, expectedRevision) }`
- `WorkItems.activity(actor, projectId, number, before: UUID?, limit: Int): List<ActivityEntry>` (neueste zuerst, Seiten über die `id`).
- Fehler: `comment.notFound` 404, `comment.empty` 400, `comment.tooLong` 400, `comment.revisionConflict` 412, sonst 403 `auth.forbidden`.
- **Festlegung:** `comment_deleted` trägt keinen Text, die früheren Einträge `comment_added` und `comment_edited` ebenfalls nicht: Sie nennen nur `comment_id`; nur `comment_edited` enthält nach Spec 7.7 alten und neuen Text. Wird der Kommentar gelöscht, liefert `activity(…)` für seine Einträge keine Texte mehr aus; die Zeilen selbst bleiben unverändert.

- [x] **Step 1: Failing tests:** Rechte aus Spec 7.5 (Autor, fremder mit und ohne „verwalten“); weiches Löschen; gelöschter Kommentar nicht bearbeitbar; Text eines gelöschten Kommentars erscheint weder in `list` noch in `activity`; Kommentar über ein anderes, sichtbares Ticket angesprochen → `comment.notFound`.
- [x] **Step 2:** FAIL bestätigen, implementieren, grün, Commit `feat(workitem): Kommentare`.

### Task 7: HTTP-Schnittstelle

**Files:** Create `workitem/http/WorkItemController.kt`, `CommentController.kt`, `AdminWorkItemTypeController.kt`, `ProjectWorkItemTypeController.kt`, `Requests.kt`; Modify `web/ProblemHandler.kt`; Test `workitem/http/WorkItemApiIT.kt`, `WorkItemTypeApiIT.kt`

**Interfaces – Produces:** Pfade aus Spec 7.8. Antworten mit einem Ticket oder Kommentar tragen `ETag: "<revision>"`; `PATCH`, `PUT` und `DELETE` darauf verlangen `If-Match` (fehlt: 428 `request.ifMatchMissing`, nicht lesbar: 400 `request.invalid`). `PATCH` unterscheidet fehlendes Feld und `null`; unbekannte Felder 400 `request.invalid`. `PUT …/parent` mit `{"parentNumber": 12|null}`, `PUT …/security-level` mit `{"levelId": <Schemastufe>}`. Der Handelnde ist `Actor.human(CurrentAccount.require().id)`. Typen ändern: `/admin/work-item-types` nur Administrator, `/projects/{key}/work-item-types` „verwalten“ oder Administrator; `GET` mit „ansehen“.

- [x] **Step 1: Failing tests:** Durchlauf Epic → Story → Subtask → Stufe → Kommentar → Historie; für **jeden** Ticketpfad und jede Methode ist die Antwort auf ein unsichtbares Ticket nach Status und Körper gleich der auf eine fehlende Nummer; Administrator ohne Mitgliedschaft sieht kein Ticket; Review Focus 3 und 4; 412, 428, CSRF; Projekttyp über fremdes Projekt 404.
- [x] **Step 2:** FAIL bestätigen, implementieren, grün (`./gradlew check`), Commit `feat(workitem): REST-Schnittstelle`.

### Task 8: Oberfläche der Typen

**Files:** Create `web/src/pages/workItemTypes/TypeManager.tsx`, `icons.tsx`, `web/src/pages/admin/WorkItemTypesPage.tsx`, `web/src/locales/de/workitem.json`, jeweils mit Tests; Modify `routes.tsx`, Verwaltungsnavigation, `ProjectSettingsPage.tsx`, i18n-Registrierung, Fehlerkatalog, Playwright-Fall im vorhandenen e2e-Ordner

**Interfaces:** Consumes API aus Task 7. Route `/verwaltung/typen` (Administrator), Abschnitt „Typen“ in den Projekteinstellungen. Beide nutzen `TypeManager` mit `scope: 'global' | { projectKey: string }`. Icons: eigene schlichte SVG, Schlüssel gleich `WorkItemTypes.ICONS`; ein Test vergleicht beide Listen.

- [x] **Step 1: Failing tests:** feste Typen nur Name und Icon änderbar; Fähigkeiten gesperrt mit Grund, wenn `inUse`; im Projekt globale Typen nur lesend; `subitem` sperrt „darf oben stehen“; `milestone` und `container` schließen sich aus; Fehlerschlüssel erscheint als Katalogtext. Playwright: freien Typ anlegen, bearbeiten, löschen.
- [x] **Step 2:** FAIL bestätigen, implementieren, `pnpm --dir web run ci` grün, Commit `feat(web): Verwaltung der Ticket-Typen`.

### Task 9: Gesamtlauf, Rauchtest, Nachweise, Merge

- [x] **Step 1:** `./ci.sh` über tb-run, Exit 0.
- [x] **Step 2:** Rauchtest über REST auf testbox nach Spec §8 (freier hoher Port, danach `docker compose down` ohne `-v`).
- [x] **Step 3:** `docs/nachweise/stufe-1-ist-aufwand.md`, `docs/nachweise/sicherheitspruefungen.md` (Rich Text, Stufenkaskade, `clearedLevels`: „Prüfung offen“ nach E-S1-1), Roadmap-Stand, `README.md`, arc42.
- [x] **Step 4:** Prüfung des ganzen Zweigs durch einen Claude-Agenten, Befunde beheben, Pull Request, `tb-ci` grün, Merge.
