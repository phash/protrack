# S1-2b Freie Felder – Umsetzungsplan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Freie Felder global und je Projekt definieren, an Typen binden, Werte am Ticket prüfen und den Datentyp mit Probelauf wechseln.

**Architecture:** Alles im Modul `workitem`, wie in S1-2a: öffentliche Schnittstellen in `org.protrack.workitem`, JDBC in `workitem.internal`, Controller in `workitem.http`. Prüfung und Umwandlung von Werten sind reine Funktionen ohne Datenbank; Dienste, Tickets und Migration nutzen dieselben Funktionen.

**Tech Stack:** wie S1-2a (Kotlin 2.4, Spring Boot 4.2, Jackson 3, PostgreSQL 18.7, Flyway, Testcontainers; React 19, i18next, Vitest, Playwright). Keine neue Abhängigkeit.

**Spec:** `docs/superpowers/specs/2026-12-25-s1-2b-freie-felder-design.md`

## Global Constraints

- Nichts aus S1-5 (Filter), S1-6a (Eingabe am Ticket) oder S1-7 (Worker, Tokens) vorwegnehmen.
- Unverändert bleiben: `AccessPredicateSql`, Trigger V0006, alle Views `v_*_v1` samt `view-contracts/*.txt`.
- Grenzen: Text 2 000 Zeichen; Zahl höchstens 15 Stellen, davon 6 Nachkommastellen; 50 Felder je Typ und Projekt; 200 Auswahlwerte je Feld; Name eines Felds und einer Auswahl 1 bis 100 Zeichen nach `trim`; Migration höchstens 100 000 Tickets mit Wert.
- Schlüssel eines Felds: `^[a-z][a-z0-9-]{1,31}$`, eindeutig global und je Projekt, ohne Überschneidung, unveränderlich.
- Zahlen laufen als `BigDecimal`, nie über `Double`.
- Sperrreihenfolge nach Spec 7.1: Typ, Felder nach ID, Zählerzeilen, Schema, Projekt, Stufe, Tickets.
- Ein unsichtbares Ticket oder Projekt antwortet wie ein fehlendes. Ein unbekanntes und ein nicht gebundenes Feld antworten gleich.
- Rechte nach Spec 6.3; das Admin-Kennzeichen öffnet keine Tickets.
- Fehler über `WorkItemException(key, status)`; jeder neue Schlüssel in `errorKeys.ts`, `errors.json`, `errorKeys.test.ts`.
- NUL-Zeichen in jedem Text ergeben 400, nie 500. Unbekannte und doppelte JSON-Felder ergeben 400.
- Fremdschlüssel über Modulgrenzen nur `ON DELETE RESTRICT`; keine neue Ausnahme in `OwnershipScanner`.
- testbox nur über `.superpowers/sdd/tb-sync.sh` und `tb-run`, eigener Ordner je Agent; Proben mit Datenbank höchstens 700 MB Speicher.
- Commits auf Deutsch, Ende `Co-Authored-By: Claude Opus 5.6 <noreply@anthropic.com>`.

## Review Focus

1. Migration läuft, während jemand ein Ticket umhängt, eine Stufe setzt oder einen Wert schreibt: kein 500, kein Wert in alter Form. – Test in Task 5.
2. Projektfeld an einem globalen Typ: in einem anderen Projekt weder in der Feldliste noch am Ticket, Schreiben antwortet wie bei unbekanntem Feld. – Test in Task 3 und 4.
3. Zahl `0.1`, `123456789012345` und `1e2` kommt genau so zurück, wie sie gemeint war, auch in der Historie. – Test in Task 2 und 3.
4. Neues Pflichtfeld: Ein altes Ticket ohne Wert bleibt am Titel änderbar; das Pflichtfeld zu leeren ist 400. – Test in Task 3.
5. Ein Betrachter ohne „verwalten“ sieht an keiner Antwort, ob ein Feld oder eine Auswahl von einem unsichtbaren Ticket benutzt wird. – Test in Task 4.

---

### Task 1: Schema

**Files:** Create `db/migration/workitem/V0025__workitem_custom_fields.sql`; Test `workitem/FieldSchemaIT.kt`; Modify `testsupport/TestData.kt`

**Interfaces – Produces:** Tabellen `field_definition`, `field_option`, `field_binding` nach Spec 5, dazu:
- `field_definition`: `project_id` mit `ON DELETE RESTRICT`; `data_type` mit CHECK auf die sieben Datentypen; `validation jsonb NOT NULL DEFAULT '{}'`; `revision bigint NOT NULL DEFAULT 1`; zwei partielle eindeutige Indizes wie bei `work_item_type`.
- `field_option`: `field_id` mit `ON DELETE CASCADE`; `archived boolean NOT NULL DEFAULT false`; `(field_id, position)` eindeutig und erst am Ende der Transaktion geprüft (`DEFERRABLE INITIALLY DEFERRED`); Name je Feld eindeutig.
- `field_binding`: beide Fremdschlüssel `ON DELETE RESTRICT`; `project_id uuid NULL`: `NULL` = gilt in allen Projekten, sonst nur in diesem. Ein Projektfeld hat immer die `project_id` seines Projekts. Ein globales Feld an einem Projekttyp trägt die `project_id` des Typs.
- `activity`: `cause_kind` erlaubt zusätzlich `field_migration`; dieser Auslöser hat wie `direct` keine `cause_work_item_id`.
- `TestData.field(key, dataType, projectId = null, validation = "{}")`, `TestData.option(fieldId, name, position)`, `TestData.binding(typeId, fieldId, projectId = null, required = false, defaultValue = null, position = 0)`.

- [ ] **Step 1: Failing tests** in `FieldSchemaIT`: gleicher Schlüssel in zwei Projekten erlaubt, zweimal global oder im selben Projekt nicht; unbekannter Datentyp abgewiesen; Tausch zweier Positionen in einer Transaktion möglich; Löschen eines gebundenen Felds und eines gebundenen Typs abgewiesen; `field_migration` ohne `cause_work_item_id` angenommen, mit abgewiesen; die Migration läuft auf einer Datenbank mit vorhandenen Tickets und Historie durch.
- [ ] **Step 2:** FAIL bestätigen, umsetzen, `ktlintCheck`, `FieldSchemaIT`, `ActivitySchemaIT` und Perf-Suite grün. Commit `feat(workitem): Schema für freie Felder`.

### Task 2: Werte prüfen und umwandeln

**Files:** Create `workitem/FieldType.kt`, `workitem/internal/FieldValues.kt`, `workitem/internal/FieldConversion.kt`; Test `workitem/internal/FieldValuesTest.kt`, `FieldConversionTest.kt`

**Interfaces – Produces:**
- `enum class FieldType(val key: String) { TEXT("text"), NUMBER("number"), DATE("date"), BOOLEAN("boolean"), SELECT("select"), MULTI_SELECT("multi_select"), USER("user") }` mit `fromKey`.
- `sealed interface FieldValidation`: `Text(maxLength: Int?)`, `Number(min: BigDecimal?, max: BigDecimal?)`, `Date(earliest: LocalDate?, latest: LocalDate?)`, `None`; lesen und schreiben als JSON; `field.validationInvalid` 400 bei falscher Form oder leerem Bereich.
- `FieldValues.parse(type, validation, options: List<OptionRef>, input: JsonNode, current: JsonNode?): JsonNode?` – normalisierte Form nach Spec 5 oder `null` für leer; `field.valueInvalid` 400. Leerer oder nur aus Leerraum bestehender Text und eine leere Liste sind leer. Eine archivierte Auswahl ist nur gültig, wenn sie schon in `current` steht. Ob ein Konto das Ticket sehen darf, prüft der Aufrufer.
- `data class OptionRef(val id: UUID, val name: String, val position: Int, val archived: Boolean)`
- `FieldConversion.convert(from, to, value: JsonNode, options: List<OptionRef>, userNames: Map<UUID, String>): Converted` mit `Converted.Value(JsonNode)`, `Converted.MissingOption(name: String)`, `Converted.Impossible`; `FieldConversion.allowed(from, to): Boolean` genau nach der Tabelle in Spec 7.4. Text über 2 000 Zeichen ist `Impossible`.

- [ ] **Step 1: Failing tests:** je Datentyp gültige, ungültige und Randwerte (Text mit 2 000 und 2 001 Zeichen, auch mit Emoji, NUL; Zahl mit 15 und 16 Stellen, 6 und 7 Nachkommastellen, `1e2` wird `100`, `1e999999999` wird schnell abgewiesen; Datum `2028-02-29`, `2027-02-29`, `2026-1-1`; Mehrfachauswahl mit Dopplung abgewiesen, Reihenfolge nach Position). Jede erlaubte Umwandlung mit Treffer und Fehlschlag; jede nicht genannte Kombination ist nicht erlaubt.
- [ ] **Step 2:** FAIL bestätigen, umsetzen, grün. Commit `feat(workitem): Werte freier Felder prüfen und umwandeln`.

### Task 3: Felder, Auswahl, Bindungen und Werte am Ticket

**Files:** Create `workitem/Fields.kt`, `workitem/internal/JdbcFields.kt`, `workitem/internal/CustomValues.kt`; Modify `workitem/WorkItems.kt`, `workitem/internal/JdbcWorkItems.kt`, `ActivityLog.kt`, `JdbcWorkItemTypes.kt`; Test `workitem/FieldsIT.kt`, `CustomValuesIT.kt`, `CustomValuesConcurrencyIT.kt`

**Interfaces – Produces:**
- `data class Field(id, key, name, dataType: FieldType, projectId: UUID?, validation, options: List<FieldOption>, inUse: Boolean, revision: Long)`, `data class FieldBinding(typeId, fieldId, projectId: UUID?, required, defaultValue: JsonNode?, position: Int)`.
- `interface Fields`: `global()`, `usableIn(projectId)`, `create(projectId: UUID?, draft)`, `update(projectId, id, expectedRevision, change)` (Name, Prüfung), `delete(projectId, id)`, `setOptions(projectId, id, expectedRevision, options: List<OptionDraft>)` (vollständige geordnete Liste; `OptionDraft(id: UUID?, name, archived)`; fehlt eine benutzte Auswahl, ist das `field.optionInUse` 409), `bindings(projectId: UUID?, typeId)`, `bind(projectId: UUID?, typeId, fieldId, required, defaultValue, position)`, `unbind(projectId: UUID?, typeId, fieldId)`. `projectId` ist wie in `WorkItemTypes` der Geltungsbereich; Rechte prüft der Aufrufer.
- Fehler: `field.notFound` 404, `field.keyInvalid` 400, `field.keyTaken` 409, `field.nameInvalid` 400, `field.revisionConflict` 412, `field.inUse` 409 (Bindung oder Wert), `field.optionInvalid` 400, `field.optionInUse` 409, `field.limitReached` 409, `field.valueInvalid` 400, `field.required` 400, `field.unknown` 400 (unbekannt oder nicht gebunden).
- `WorkItem.fields: Map<UUID, JsonNode>`, nur gebundene Felder; `NewWorkItem.fields: Map<UUID, JsonNode> = emptyMap()`; `WorkItemChange.fields: Map<UUID, JsonNode?> = emptyMap()` (`null` leert).
- Historie: Feld `custom:<Feld-ID>` mit altem und neuem Wert.
- Ein gebundenes Feld verhindert das Löschen des Typs nicht: Löschen des Typs löst seine Bindungen.

- [ ] **Step 1: Failing tests:** Regeln aus Spec 6.1 und 6.2 einzeln; Review Focus 2, 3 und 4; Standardwert füllt nur beim Anlegen; gleicher Wert ergibt weder Historie noch Revision; Lösen und erneutes Binden zeigt den alten Wert; Benutzerfeld lehnt ein Konto ohne Sicht wie ein unbekanntes Konto ab; ein Fehler am Feld verrät kein unsichtbares Elternteil.
- [ ] **Step 2: Failing tests, gleichzeitig (deterministisch):** Wert schreiben gegen Archivieren der Auswahl, gegen Lösen der Bindung, gegen engere Prüfung; Anlegen gegen neue Bindung mit Pflicht. Kein Ergebnis verletzt die Regel, die beim Commit galt.
- [ ] **Step 3:** FAIL bestätigen, umsetzen, App-Suite grün. Commit `feat(workitem): freie Felder, Bindungen und Werte am Ticket`.

### Task 4: HTTP für Felder und Werte

**Files:** Create `workitem/http/AdminFieldController.kt`, `ProjectFieldController.kt`; Modify `WorkItemController.kt`, `Requests.kt`; Test `workitem/http/FieldApiIT.kt`, `WorkItemFieldsApiIT.kt`

**Interfaces – Produces:** Pfade aus Spec 7.2 ohne die Migration. `ETag` und `If-Match` für Felder und Auswahl wie bei Tickets. Auswahl als `PUT …/fields/{id}/options` mit vollständiger Liste. `inUse` am Feld und an der Auswahl nur für Verwaltende im eigenen Geltungsbereich, sonst `null`. Ein Ticket nennt `fields` als Abbildung Feld-ID auf Wert.

- [ ] **Step 1: Failing tests:** Durchlauf Feld → Auswahl → Bindung → Ticket mit Wert → Änderung → Historie; Rechte je Pfad als Tabelle; Review Focus 2 und 5 (Antwort vor und nach einem unsichtbaren Ticket bytegleich); `fields` fehlend, `null`, falscher JSON-Typ, unbekannte ID.
- [ ] **Step 2:** FAIL bestätigen, umsetzen, App-Suite grün. Commit `feat(workitem): REST-Schnittstelle für freie Felder`.

### Task 5: Migration des Datentyps

**Files:** Create `workitem/FieldMigrations.kt`, `workitem/internal/JdbcFieldMigrations.kt`, `workitem/http/FieldMigrationController.kt`; Test `workitem/FieldMigrationIT.kt`, `FieldMigrationConcurrencyIT.kt`, `workitem/http/FieldMigrationApiIT.kt`

**Interfaces – Produces:**
- `interface FieldMigrations { fun dryRun(actor, projectId: UUID?, fieldId, request): MigrationReport; fun run(actor, projectId: UUID?, fieldId, expectedRevision, request, onImpossible: OnImpossible, expectedImpossible: Long): MigrationReport }`
- `MigrationRequest(target: FieldType, createMissingOptions: Boolean)`, `OnImpossible { ABORT, CLEAR }`, `MigrationReport(total, convertible, impossible, examples: List<Example>, missingOptions: List<String>, clearedDefaults: Int)`; `Example(projectKey, number, value: JsonNode)` höchstens 20, nur sichtbare Tickets.
- Fehler: `fieldMigration.notAllowed` 400, `fieldMigration.tooLarge` 409, `fieldMigration.impossibleValues` 409 (ABORT), `fieldMigration.reportOutdated` 409, `fieldMigration.tooManyOptions` 409.
- Fehlende Auswahlnamen im Bericht stammen aus Werten, können also aus unsichtbaren Tickets kommen: Der Bericht nennt nur Namen aus sichtbaren Tickets und zählt die übrigen.

- [ ] **Step 1: Failing tests:** jede Umwandlung über den Dienst; Probelauf ändert nichts und liefert dieselben Zahlen wie der Lauf; ABORT und jeder Fehler lassen alles unverändert; CLEAR leert und schreibt Historie; Beispiele und Namen aus unsichtbaren Tickets fehlen; Revision je geändertem Ticket plus 1; 2 500 Tickets über mehrere Blöcke.
- [ ] **Step 2: Failing tests, gleichzeitig (deterministisch):** Migration gegen Wert schreiben, Anlegen, Umhängen, Stufe setzen, Bindung lösen; keine Verklemmung, kein Wert in alter Form.
- [ ] **Step 3:** FAIL bestätigen, umsetzen, App- und Perf-Suite grün. Dauer für 100 000 Tickets einmal auf testbox messen und im Bericht nennen. Commit `feat(workitem): Datentyp eines Felds wechseln`.

### Task 6: Oberfläche

**Files:** Create `web/src/pages/fields/` (`FieldManager.tsx`, `FieldForm.tsx`, `OptionEditor.tsx`, `BindingEditor.tsx`, `MigrationDialog.tsx`), `web/src/pages/admin/FieldsPage.tsx`, jeweils mit Tests; Modify `routes.tsx`, Verwaltungsnavigation, `ProjectSettingsPage.tsx`, `web/src/locales/de/workitem.json`, Fehlerkatalog, `web/src/pages/workItemTypes/TypeForm.tsx`, `web/e2e/`

**Interfaces:** Consumes API aus Task 4 und 5. Route `/verwaltung/felder`, Abschnitt „Felder“ in den Projekteinstellungen, `scope` wie bei `TypeManager`.

- [ ] **Step 1: Failing tests:** Prüfungsfelder je Datentyp; Auswahl ordnen per Tastatur; benutzte Auswahl nur archivierbar; Bindung mit Pflicht, Standardwert und Position; Datentyp ändern zeigt zuerst den Probelauf und verlangt bei nicht umwandelbaren Werten die Wahl; veralteter Bericht führt zu neuem Probelauf. Fokus und Fehler je Dialog wie in `TypeManager`. Playwright: Auswahlfeld anlegen, binden, Datentyp mit Probelauf wechseln.
- [ ] **Step 2: Reste aus S1-2a:** sichtbarer Zustand für `[aria-disabled="true"]`; im Playwright-Fall der Typen vor der Antwort prüfen, dass „Speichern“ den Fokus hält; `busy` bleibt gesetzt, bis alle laufenden Aktionen beendet sind.
- [ ] **Step 3:** FAIL bestätigen, umsetzen, `pnpm --dir web run ci` grün. Commit `feat(web): Verwaltung freier Felder`.

### Task 7: Gesamtlauf, Rauchtest, Nachweise, Merge

- [ ] **Step 1:** Backend- und Web-Prüfungen von `./ci.sh` parallel über tb-run, Exit 0.
- [ ] **Step 2:** Rauchtest gegen laufenden Server: Feld anlegen, binden, Werte schreiben, Datentyp mit Probelauf wechseln, Betrachter mit eingeschränkter Sicht, Verwaltung im Browser.
- [ ] **Step 3:** Ist-Aufwand, `sicherheitspruefungen.md`, Roadmap-Stand, `README.md`, arc42.
- [ ] **Step 4:** Prüfung des ganzen Zweigs durch einen Claude-Agenten, Befunde beheben, Pull Request, `tb-ci` grün, Merge.
