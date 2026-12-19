# S1-1b Projekte, Rollen, Rechte- und Sichtbarkeitsschemata, Agentengrenze – Umsetzungsplan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Globale Rollen, wiederverwendbare Rechte- und Sichtbarkeitsschemata, Projekte mit Mitgliedern, Vorgabestufe und Agentengrenze, mit API und Verwaltungsoberfläche, ohne den Wortlaut der Rechteprüfung in SQL zu ändern.

**Architecture:** Neues Datenmodell im Modul `project` (Migration V0023), die Views `v_project_security_level_v1` und `v_project_role_grant_v1` werden mit gleichem Vertrag aus dem neuen Modell neu definiert. Fachlogik in `org.protrack.project` (öffentliche Schnittstellen) und `project.internal` (JDBC), Controller in `project.http`. Oberfläche: neue Verwaltungsseiten und Projektseiten in der bestehenden Web-App.

**Tech Stack:** Kotlin 2.4, Spring Boot 4.2 (Web MVC, Security 7), Jackson 3, PostgreSQL 18.7, Flyway, Testcontainers; React 19, React Router 8.5.5, i18next, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-19-s1-1b-projekte-rechte-design.md`

## Global Constraints

- Strikte Roadmap: nichts aus S1-2a (Stufe am Container), S1-7 (Tokens, `GET /api/v1/me`, OpenAPI), S1-12 (Audit-Log) vorwegnehmen (Spec §4).
- Der Wortlaut von `query.internal.AccessPredicateSql` ändert sich nicht. Die Spalten von `v_project_security_level_v1 (id, project_id, key, rank)`, `v_project_role_grant_v1 (project_id, group_id, action, clearance_rank)` und `v_project_project_v1 (id, key, name, time_zone)` ändern sich nicht. Der Trigger `work_item_security_inheritance` (V0006) ändert sich nicht.
- Ein roter Planform-Test (`OpenTicketsPlanShapeIT`, `perf/src/test/.../plan/*`) wird nicht durch Anpassen der Erwartung grün gemacht: Befund im Bericht melden (Status DONE_WITH_CONCERNS) und stehen lassen.
- Rang 0 ist die offenste Stufe; höherer Rang ist restriktiver. Jede Rolle sieht Rang 0 auch ohne Freigabe-Zeile.
- Agentengrenze: Werte `off`, `read`, `read_write`; Vorgabe überall `off`. Harte Sperre (nie in der Aktionsliste): `approve`, `publish_release`, `deploy_workflow`, `start_migration`, `approve_plugin`, `administer`. Wählbar: `view`, `create`, `edit`, `transition`, `plan`, `set_baseline`, `close_version`.
- Projektschlüssel: Regex `^[A-Z][A-Z0-9]{1,9}$`, nur im Dienst geprüft (kein CHECK in der Datenbank), nach dem Anlegen unveränderlich. Zeitzone: `java.time.ZoneId.of` muss gelingen.
- Schlüssel von Rollen und Schemata: dieselbe Regel wie Gruppenschlüssel in `identity.internal.JdbcGroups` (`KEY`), nach dem Anlegen unveränderlich.
- SQL nur in `project.internal`; Controller in `project.http`; `project` nutzt von `identity` nur die öffentliche API.
- Fehler: `ProjectException(key: String, status: Int)` analog `IdentityException`; `web.ProblemHandler` bildet sie auf `problem+json` mit `key` ab. Jeder neue Schlüssel steht in `web/src/api/errorKeys.ts` und `web/src/locales/de/errors.json`.
- Ein Projekt, das der Benutzer nicht sehen darf, antwortet wie ein nicht vorhandenes: 404 `project.notFound`.
- Testläufe nur auf testbox über `tb-run`. Vorlage (zsh):
  `R=$(git rev-parse --show-toplevel); P=$(basename "$R"); rsync -a --delete --exclude node_modules --exclude target --exclude .venv --exclude dist --exclude __pycache__ --exclude .mcp.json --exclude .pindex --exclude .claude/settings.local.json --exclude .superpowers --exclude build --exclude .gradle "$R/" testbox:work/$P/ && ssh testbox "tb-run '${P}:test (cachytop)' -- bash -lc 'cd ~/work/$P && <befehl>'"`
  Nie `./gradlew --stop` auf testbox; keine fremden Queue-Einträge anfassen.
- Gradle: `./gradlew :app:test`, `./gradlew :app:integrationTest`, `./gradlew :perf:test`, `./gradlew :perf:integrationTest`, `./gradlew ktlintCheck`. Web: `pnpm --dir web run ci`.
- Kein Text fest im Code; Texte in `web/src/locales/de/*.json`; `noHardcodedText.test.ts` bleibt grün.
- Commits auf Deutsch, Ende `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. Gruppe wird aus einer Rolle entfernt oder gelöscht: Mitglieder sehen Arbeitspakete des Projekts sofort nicht mehr (Rechteprüfung in SQL). – Test in Task 4.
2. Stufe wird zwischen zwei Stufen eingefügt, während Arbeitspakete mit Eltern und Kindern existieren: Vererbung bleibt gültig, Rollen sehen dieselben Arbeitspakete wie vorher. – Test in Task 3.
3. Zwei Stufen werden gleichzeitig in dasselbe Schema eingefügt: beide gelingen, Ränge lückenlos 0..n. – Test in Task 3.
4. Fremdes Projekt per Schlüssel abgefragt: Antwort identisch mit nicht vorhandenem Schlüssel (404 `project.notFound`). – Test in Task 5.
5. Administrator ändert den Vorgabewert der Agentengrenze eines Schemas auf `read_write`: wirksame Grenze bestehender Projekte bleibt `off`. – Test in Task 4.

---

### Task 0: Konzept-Nachtrag und Roadmap

**Files:**
- Modify: `docs/konzept-v3.md` (§9 „Modell“ und „Sichtbarkeit“, Änderungstabelle)
- Modify: `docs/roadmap.md` (Zeilen S1-1b und S1-2a in der Paket-Tabelle; Block „Stand am …“ unter der Tabelle von Stufe 1; Prüfhistorie §10)

- [ ] **Step 1:** Konzept §9 unter „Modell“ Unterpunkt „Nachtrag 2026-12-19, Entwurf `docs/superpowers/specs/2026-12-19-s1-1b-projekte-rechte-design.md`“: Rollen sind global; zwei wiederverwendbare Schemata, das Rechteschema (Rolle → Aktionen, Vorgabewert der Agentengrenze) und das Sichtbarkeitsschema (geordnete Stufen, je Rolle die strengste sichtbare Stufe, Rang 0 sieht jede Rolle); ein Projekt nutzt je eines; Mitglieder sind Gruppen in Rollen je Projekt; die Ordnung bestehender Stufen ändert sich nie. Änderungstabelle: Zeile 2026-12-19.
- [ ] **Step 2:** Roadmap: Zeile S1-1b ergänzt „Sichtbarkeitsschema“ und ersetzt „Sichtbarkeitsstufen je Projekt und Container“ durch „Sichtbarkeitsstufen je Projekt (Schema, Vorgabestufe)“; Zeile S1-2a ergänzt „Sichtbarkeitsstufe je Container setzen“. Größen, Spannen und Summen bleiben. Block „Stand am 2026-12-18“ von Stufe 1 wird „Stand am 2026-12-19“: S1-1a ist in `main` (PR #1); offen bleiben Prüfung durch den Auftraggeber und Prüfzeit; S1-1b ist entworfen und geplant. Prüfhistorie: Nachtrag 2026-12-19.
- [ ] **Step 3:** Doku-Tests über tb-run: `./gradlew :app:test --tests "*RepositoryLayoutTest*" :perf:test --tests "*DecisionRecordTest*"`. Expected: BUILD SUCCESSFUL.
- [ ] **Step 4:** Commit `docs: Nachtrag Rechte- und Sichtbarkeitsschema in Konzept §9 und Roadmap (S1-1b)`.

### Task 1: Schema, Views, Startdaten, Testdaten

**Files:**
- Create: `app/src/main/resources/db/migration/project/V0023__project_schemes.sql`
- Modify: `app/src/main/kotlin/org/protrack/project/PermissionAction.kt`
- Modify: `app/src/test/kotlin/org/protrack/testsupport/TestData.kt`
- Modify: alle Tests, die `TestData.securityLevel`, `TestData.role`, `TestData.roleMember` nutzen (u. a. `AccessPredicateEquivalenceIT`, `AccessPredicateAttackIT`, `WorkItemQueriesAccessIT`, `SecurityInheritanceIT`, `WorkItemSchemaIT`, `ProjectSchemaIT`, `PermissionActionIT`, `OpenTicketsPlanShapeIT`, `ViewContentIT`)
- Modify: `app/src/test/resources/ownership-fixtures/clean/migration/project/V9001__project.sql` nur falls `TableOwnershipTest` es verlangt
- Test: `app/src/test/kotlin/org/protrack/project/ProjectSchemeSchemaIT.kt`

**Interfaces:**
- Produces (Tabellen, alle Besitz `project`):
  - `role (id uuid PK, key text NOT NULL UNIQUE, name text NOT NULL)`
  - `permission_scheme (id uuid PK, key text NOT NULL UNIQUE, name text NOT NULL, agent_limit_default text NOT NULL DEFAULT 'off' CHECK (agent_limit_default IN ('off','read','read_write')))`
  - `permission_scheme_grant (scheme_id uuid REFERENCES permission_scheme ON DELETE CASCADE, role_id uuid REFERENCES role ON DELETE RESTRICT, action text CHECK wie bisher role_permission_action_check, PK (scheme_id, role_id, action))`
  - `security_scheme (id uuid PK, key text NOT NULL UNIQUE, name text NOT NULL)`
  - `security_scheme_level (id uuid PK, scheme_id uuid NOT NULL REFERENCES security_scheme ON DELETE CASCADE, key text NOT NULL, name text NOT NULL, rank smallint NOT NULL CHECK (rank >= 0), UNIQUE (scheme_id, key), CONSTRAINT security_scheme_level_rank_uq UNIQUE (scheme_id, rank) DEFERRABLE INITIALLY IMMEDIATE)`
  - `security_scheme_clearance (scheme_id uuid REFERENCES security_scheme ON DELETE CASCADE, role_id uuid REFERENCES role ON DELETE RESTRICT, level_id uuid NOT NULL REFERENCES security_scheme_level ON DELETE RESTRICT, PK (scheme_id, role_id))`
  - `project` neu: `permission_scheme_id uuid NOT NULL REFERENCES permission_scheme ON DELETE RESTRICT`, `security_scheme_id uuid NOT NULL REFERENCES security_scheme ON DELETE RESTRICT`, `default_level_id uuid NOT NULL REFERENCES security_scheme_level ON DELETE RESTRICT`, `created_at`, `updated_at timestamptz NOT NULL DEFAULT now()`
  - `security_level` neu: `(id uuid PK, project_id uuid NOT NULL REFERENCES project ON DELETE RESTRICT, scheme_level_id uuid NOT NULL REFERENCES security_scheme_level ON DELETE RESTRICT, UNIQUE (project_id, scheme_level_id))`; Spalten `key`, `rank` entfallen
  - `project_member (project_id uuid REFERENCES project ON DELETE CASCADE, role_id uuid REFERENCES role ON DELETE RESTRICT, group_id uuid REFERENCES user_group ON DELETE CASCADE, PK (project_id, role_id, group_id))`, Index auf `group_id`
  - `project_agent_limit (project_id uuid PK REFERENCES project ON DELETE CASCADE, mode text NOT NULL CHECK (mode IN ('off','read','read_write')), actions text[] NULL, CHECK (actions IS NULL OR mode = 'read_write'), CHECK (actions IS NULL OR actions <@ ARRAY['view','create','edit','transition','plan','set_baseline','close_version']))`
  - `project_role`, `role_permission`, `role_member` entfallen.
- Produces (Views, gleicher Vertrag, `CREATE OR REPLACE VIEW` mit Kommentar „Spalten und Bedeutung unverändert, Quelle neu (S1-1b)“):
  - `v_project_security_level_v1`: `SELECT sl.id, sl.project_id, ssl.key, ssl.rank FROM security_level sl JOIN security_scheme_level ssl ON ssl.id = sl.scheme_level_id`
  - `v_project_role_grant_v1`: `SELECT pm.project_id, pm.group_id, g.action, COALESCE(lvl.rank, 0)::smallint AS clearance_rank FROM project_member pm JOIN project p ON p.id = pm.project_id JOIN permission_scheme_grant g ON g.scheme_id = p.permission_scheme_id AND g.role_id = pm.role_id LEFT JOIN security_scheme_clearance c ON c.scheme_id = p.security_scheme_id AND c.role_id = pm.role_id LEFT JOIN security_scheme_level lvl ON lvl.id = c.level_id`
- Produces (Startdaten mit festen UUIDs als Konstanten in der Migration): Rollen `lead` „Projektleiter“, `developer` „Entwickler“, `guest` „Gast“; Rechteschema `standard` „Standard“ (lead: alle 13; developer: view, create, edit, transition, plan; guest: view; `off`); Sichtbarkeitsschema `standard` „Standard“ mit Stufe `project` „Projekt“ Rang 0, Freigaben aller drei Rollen auf diese Stufe.
- Produces (Kotlin): `PermissionAction` erhält `val agentBlocked: Boolean` (true für APPROVE, PUBLISH_RELEASE, DEPLOY_WORKFLOW, START_MIGRATION, APPROVE_PLUGIN, ADMINISTER) und `companion fun fromKey(key: String): PermissionAction?`.
- Produces (TestData, ersetzt `securityLevel`, `role`, `roleMember`):
  - `fun role(key: String): UUID` (globale Rolle)
  - `fun permissionScheme(key: String, grants: Map<UUID, Set<PermissionAction>>): UUID`
  - `fun securityScheme(key: String, levels: List<String>, clearances: Map<UUID, Int> = emptyMap()): SecuritySchemeIds` mit `data class SecuritySchemeIds(val id: UUID, val levelIds: List<UUID>)` (Index = Rang; `clearances` Rolle → Rang)
  - `fun project(key: String, permissionSchemeId: UUID, securitySchemeId: UUID, timeZone: String = "Europe/Berlin"): ProjectIds` mit `data class ProjectIds(val id: UUID, val securityLevelIds: List<UUID>)` (legt `security_level`-Zeilen je Schema-Stufe an, `default_level_id` = Rang 0)
  - `fun member(projectId: UUID, roleId: UUID, groupId: UUID)`
  - Bestehende Aufrufer werden so umgestellt, dass jede bisherige Projektrolle mit `clearance_rank` r eine globale Rolle mit Freigabe auf Rang r im Sichtbarkeitsschema des Projekts wird; die erwarteten Ergebnisse der Tests ändern sich nicht.

- [ ] **Step 1: Failing test** `ProjectSchemeSchemaIT`:
  - `standard schemes and roles are seeded`: Rollen `lead`, `developer`, `guest`; Schema `standard` gibt `lead` 13 Aktionen, `developer` genau {view, create, edit, transition, plan}, `guest` genau {view}; `agent_limit_default = 'off'`; Sichtbarkeitsschema `standard` hat genau eine Stufe `project` mit Rang 0.
  - `grant view yields clearance from security scheme`: Rolle mit Freigabe auf Rang 2 liefert in `v_project_role_grant_v1` `clearance_rank = 2`; Rolle ohne Freigabe-Zeile liefert `0`.
  - `security level view keeps its contract`: `v_project_security_level_v1` liefert `(id, project_id, key, rank)` mit Schlüssel und Rang aus dem Schema.
  - `agent limit rejects blocked action`: INSERT `project_agent_limit` mit `actions = ARRAY['approve']` scheitert (CHECK); mit `mode = 'read'` und nicht leerer Liste scheitert.
  - `rank uniqueness is deferrable`: in einer Transaktion `SET CONSTRAINTS security_scheme_level_rank_uq DEFERRED`, zwei Ränge tauschen, Commit gelingt.
- [ ] **Step 2:** Run `./gradlew :app:integrationTest --tests "*ProjectSchemeSchemaIT*"` über tb-run. Expected: FAIL (Tabellen fehlen).
- [ ] **Step 3: Migration V0023** schreiben. Erste Anweisung ist ein `DO`-Block, der mit `RAISE EXCEPTION 'V0023: project data present, recreate the database (S1-1b, spec 7.1)'` abbricht, wenn `project`, `security_level`, `project_role`, `role_permission`, `role_member` oder `work_item` Zeilen enthalten. Danach Views droppen, Tabellen umbauen, Views neu anlegen, Startdaten einfügen. `PermissionAction` erweitern.
- [ ] **Step 4: TestData und Aufrufer** umstellen wie unter Interfaces beschrieben.
- [ ] **Step 5:** Run `./gradlew ktlintCheck :app:test :app:integrationTest` über tb-run. Expected: alle grün, insbesondere `AccessPredicate*`, `SecurityInheritanceIT`, `ViewContractTest`, `TableOwnershipTest`, `OpenTicketsPlanShapeIT` (zu roten Planform-Tests siehe Global Constraints).
- [ ] **Step 6:** Commit `feat(project): Rechte- und Sichtbarkeitsschemata im Schema`.

### Task 2: Datengenerator und Messprogramme in `perf`

**Files:**
- Modify: `perf/src/main/kotlin/org/protrack/perf/data/CopyDataGenerator.kt`
- Modify: `perf/src/test/kotlin/org/protrack/perf/data/CopyDataGeneratorTest.kt` und weitere `perf`-Tests, die die alten Tabellen nennen
- Prüfen, nicht ändern: `perf/scripts/*.sql`, `perf/diagnose/**` (historische Skripte bleiben)

**Interfaces:**
- Consumes: Schema aus Task 1.
- Produces: Der Generator schreibt `ROLES` als globale Rollen (`role`), ein Rechteschema mit den Aktionen aus `ROLES[r].actions`, ein Sichtbarkeitsschema mit den Stufen `LEVELS` (Index = Rang) und Freigaben `ROLES[r].clearance`, je Projekt `security_level`-Zeilen je Schema-Stufe, `project.permission_scheme_id`, `security_scheme_id`, `default_level_id` (Rang 0) und `project_member (projectIds[p], role r, groupIds[p][r])`. Die Startdaten aus V0023 bleiben bestehen; Schlüssel der Generator-Rollen und -Schemata mit Präfix `perf_`, damit sie nicht mit `lead`/`standard` kollidieren. Datenmenge und Verteilung der Arbeitspakete bleiben gleich.

- [ ] **Step 1:** In `CopyDataGeneratorTest` Erwartungen auf das neue Modell umstellen (Zeilenzahlen von `role`, `permission_scheme_grant`, `security_scheme_level`, `security_level`, `project_member`; gleiche Zahl sichtbarer Arbeitspakete je Benutzer wie vorher). Run `./gradlew :perf:test` über tb-run. Expected: FAIL.
- [ ] **Step 2:** Generator umstellen.
- [ ] **Step 3:** Run `./gradlew ktlintCheck :perf:test :perf:integrationTest` über tb-run. Expected: grün (zu roten Planform-Tests siehe Global Constraints).
- [ ] **Step 4:** Commit `feat(perf): Datengenerator für Rechte- und Sichtbarkeitsschemata`.

### Task 3: Rollen, Rechteschemata, Sichtbarkeitsschemata (Fachlogik)

**Files:**
- Create: `app/src/main/kotlin/org/protrack/project/ProjectException.kt`, `Roles.kt`, `PermissionSchemes.kt`, `SecuritySchemes.kt`, `AgentLimit.kt`
- Create: `app/src/main/kotlin/org/protrack/project/internal/JdbcRoles.kt`, `JdbcPermissionSchemes.kt`, `JdbcSecuritySchemes.kt`
- Test: `app/src/test/kotlin/org/protrack/project/RolesIT.kt`, `PermissionSchemesIT.kt`, `SecuritySchemesIT.kt`

**Interfaces:**
- Produces (Paket `org.protrack.project`):
  - `class ProjectException(val key: String, val status: Int) : RuntimeException(key)`
  - `data class Role(val id: UUID, val key: String, val name: String)`; `interface Roles { fun list(): List<Role>; fun create(key: String, name: String): Role; fun rename(id: UUID, name: String): Role; fun delete(id: UUID) }`
  - `enum class AgentLimitMode(val key: String) { OFF("off"), READ("read"), READ_WRITE("read_write") }`; `data class AgentLimit(val mode: AgentLimitMode, val actions: Set<PermissionAction>?)`
  - `data class PermissionScheme(val id: UUID, val key: String, val name: String, val agentLimitDefault: AgentLimitMode, val grants: Map<UUID, Set<PermissionAction>>)`; `interface PermissionSchemes { fun list(): List<PermissionScheme>; fun find(id: UUID): PermissionScheme?; fun create(key: String, name: String): PermissionScheme; fun update(id: UUID, name: String, agentLimitDefault: AgentLimitMode): PermissionScheme; fun setGrants(id: UUID, roleId: UUID, actions: Set<PermissionAction>): PermissionScheme; fun delete(id: UUID) }`
  - `data class SchemeLevel(val id: UUID, val key: String, val name: String, val rank: Int)`; `data class SecurityScheme(val id: UUID, val key: String, val name: String, val levels: List<SchemeLevel>, val clearances: Map<UUID, UUID>)` (levels nach Rang aufsteigend; clearances Rolle → Stufe)
  - `interface SecuritySchemes { fun list(): List<SecurityScheme>; fun find(id: UUID): SecurityScheme?; fun create(key: String, name: String, firstLevelKey: String, firstLevelName: String): SecurityScheme; fun rename(id: UUID, name: String): SecurityScheme; fun addLevel(id: UUID, key: String, name: String, afterLevelId: UUID): SecurityScheme; fun renameLevel(id: UUID, levelId: UUID, name: String): SecurityScheme; fun deleteLevel(id: UUID, levelId: UUID): SecurityScheme; fun setClearance(id: UUID, roleId: UUID, levelId: UUID?): SecurityScheme; fun delete(id: UUID) }`
- Fehlerschlüssel: `role.keyInvalid` 400, `role.keyTaken` 409, `role.inUse` 409, `role.notFound` 404, `scheme.keyInvalid` 400, `scheme.keyTaken` 409, `scheme.inUse` 409, `scheme.notFound` 404, `level.keyTaken` 409, `level.inUse` 409, `level.notFound` 404, `level.firstFixed` 409.
- Regeln:
  - `addLevel` fügt direkt nach `afterLevelId` ein: sperrt die Schemazeile (`SELECT … FOR UPDATE`), setzt `SET CONSTRAINTS security_scheme_level_rank_uq DEFERRED`, erhöht die Ränge aller Stufen mit Rang > Rang(after) um 1, fügt die neue Stufe mit Rang(after)+1 ein und legt für jedes Projekt mit diesem Schema eine `security_level`-Zeile an. Einfügen vor Rang 0 gibt es nicht (Ruling, siehe unten).
  - `deleteLevel`: Rang 0 nie (`level.firstFixed`); sonst nur, wenn weder `security_level` mit Arbeitspaketen, noch Freigabe, noch `project.default_level_id` darauf zeigen (`level.inUse`); entfernt die zugehörigen leeren `security_level`-Zeilen und schließt die Ranglücke.
  - `setClearance(…, null)` löscht die Zeile (Rolle sieht dann Rang 0).
  - `setGrants` ersetzt die Aktionen der Rolle im Schema; leere Menge entfernt die Rolle aus dem Schema.
  - Löschen von Rolle oder Schema, auf die noch etwas zeigt: `role.inUse` bzw. `scheme.inUse`.
- Ruling (im Plan, an den Auftraggeber gemeldet): Spec 7.3 erlaubt Einfügen „an jeder Stelle“. Eine neue Stufe vor Rang 0 würde Rang 0 neu belegen; Rollen ohne Freigabe-Zeile sähen dann die bisherige offenste Stufe nicht mehr. Deshalb nur Einfügen nach einer bestehenden Stufe, und Rang 0 ist nicht löschbar.

- [ ] **Step 1: Failing tests:**
  - `RolesIT`: anlegen, Schlüssel doppelt 409 `role.keyTaken`, ungültig 400 `role.keyInvalid`, umbenennen, löschen; löschen bei Recht in einem Schema 409 `role.inUse`.
  - `PermissionSchemesIT`: anlegen mit Vorgabe `OFF`; `setGrants` ersetzt; `update` setzt `READ_WRITE`; löschen bei Projekt mit Schema 409 `scheme.inUse`.
  - `SecuritySchemesIT`:
    - `addLevel after middle renumbers and keeps order`: Stufen a(0), b(1), c(2); `addLevel(after=a)` → a(0), neu(1), b(2), c(3).
    - `insert between levels keeps visibility and inheritance` (Review Focus 2): Projekt mit Schema a(0), b(1); Rolle R mit Freigabe b; Elternpaket auf b, Kind auf a; `addLevel(after=a)`; danach sieht ein Mitglied von R über `WorkItemQueries` dieselben Pakete wie vorher, und ein Update des Kindes auf seine bisherige Stufe gelingt (Trigger).
    - `concurrent addLevel keeps ranks contiguous` (Review Focus 3): zwei Threads fügen gleichzeitig nach Rang 0 ein; beide gelingen; Ränge sind genau 0..3.
    - `addLevel creates security_level rows for every project using the scheme`.
    - `deleteLevel rank 0 is refused` 409 `level.firstFixed`; `deleteLevel used by work item` 409 `level.inUse`; `deleteLevel unused closes the gap`.
    - `setClearance null means rank 0`.
- [ ] **Step 2:** Run die drei ITs über tb-run. Expected: FAIL.
- [ ] **Step 3:** Implementieren (Spring-Beans in `project.internal`, `@Transactional` je Methode).
- [ ] **Step 4:** Run `./gradlew ktlintCheck :app:test :app:integrationTest` über tb-run. Expected: grün.
- [ ] **Step 5:** Commit `feat(project): Rollen, Rechte- und Sichtbarkeitsschemata`.

### Task 4: Projekte, Mitglieder, Vorgabestufe, Agentengrenze (Fachlogik)

**Files:**
- Create: `app/src/main/kotlin/org/protrack/project/Projects.kt`, `ProjectAccess.kt`
- Create: `app/src/main/kotlin/org/protrack/project/internal/JdbcProjects.kt`, `JdbcProjectAccess.kt`
- Test: `app/src/test/kotlin/org/protrack/project/ProjectsIT.kt`, `ProjectAccessIT.kt`

**Interfaces:**
- Consumes: Task 3 (`ProjectException`, `AgentLimit`, `AgentLimitMode`, `PermissionSchemes`, `SecuritySchemes`); `identity.Groups` nur zum Prüfen, dass eine Gruppe existiert (`group.notFound` 404 bleibt Schlüssel von `identity`; falls `Groups` keine Einzelabfrage hat, `list()` nutzen).
- Produces:
  - `data class Project(val id: UUID, val key: String, val name: String, val timeZone: String, val permissionSchemeId: UUID, val securitySchemeId: UUID, val defaultLevelId: UUID)` (`defaultLevelId` ist eine `SchemeLevel.id`)
  - `data class Membership(val roleId: UUID, val groupId: UUID)`
  - `data class NewProject(val key: String, val name: String, val timeZone: String, val permissionSchemeId: UUID, val securitySchemeId: UUID, val lead: Membership?)`
  - `interface Projects { fun list(): List<Project>; fun findByKey(key: String): Project?; fun create(p: NewProject): Project; fun update(id: UUID, name: String, timeZone: String): Project; fun assignPermissionScheme(id: UUID, schemeId: UUID): Project; fun assignSecurityScheme(id: UUID, schemeId: UUID, defaultLevelId: UUID): Project; fun setDefaultLevel(id: UUID, levelId: UUID): Project; fun members(id: UUID): List<Membership>; fun addMember(id: UUID, m: Membership); fun removeMember(id: UUID, m: Membership); fun agentLimit(id: UUID): AgentLimit; fun setAgentLimit(id: UUID, limit: AgentLimit): AgentLimit }`
  - `interface ProjectAccess { fun visibleProjects(userId: UUID): List<Project>; fun can(userId: UUID, projectId: UUID, action: PermissionAction): Boolean }` – beide lesen `v_project_role_grant_v1` mit `v_identity_group_member_v1`.
- Fehlerschlüssel: `project.keyInvalid` 400, `project.keyTaken` 409, `project.timeZoneInvalid` 400, `project.notFound` 404, `project.leadRoleNotAdmin` 400, `project.hasWorkItems` 409, `project.levelNotInScheme` 400, `agentLimit.actionBlocked` 400, `agentLimit.actionsOnlyReadWrite` 400, `member.roleNotInScheme` 400.
- Regeln:
  - `create`: Schlüssel und Zeitzone prüfen; `security_level`-Zeilen je Schema-Stufe anlegen; `default_level_id` = Stufe mit Rang 0; `project_agent_limit` mit dem Vorgabewert des Rechteschemas und `actions = NULL` anlegen; `lead` optional, die Rolle muss im Rechteschema `ADMINISTER` haben.
  - `assignSecurityScheme`: nur ohne Arbeitspakete (`project.hasWorkItems`); ersetzt die `security_level`-Zeilen; `defaultLevelId` muss im neuen Schema liegen.
  - `assignPermissionScheme`: ändert `project_agent_limit` nicht.
  - `addMember`: die Rolle muss im Rechteschema des Projekts mindestens eine Aktion haben (`member.roleNotInScheme`).
  - `setAgentLimit`: Aktionen mit `agentBlocked` → `agentLimit.actionBlocked`; Liste bei anderem Modus als `READ_WRITE` → `agentLimit.actionsOnlyReadWrite`.

- [ ] **Step 1: Failing tests:**
  - `ProjectsIT`: anlegen mit `"PT"`, `"ABCDEFGHIJ"` gelingt; `"P"`, `"1AB"`, `"pt"`, `"ABCDEFGHIJK"` → 400 `project.keyInvalid`; doppelt 409; Zeitzone `"Mars/Base"` 400; nach `create` hat das Projekt eine `security_level`-Zeile je Stufe und Vorgabestufe Rang 0; `lead` mit Rolle ohne `ADMINISTER` 400; `assignSecurityScheme` mit Arbeitspaket 409 `project.hasWorkItems`.
  - `agent limit is copied at creation and not changed by scheme default` (Review Focus 5): Schema-Vorgabe `READ`, Projekt anlegen → `READ`; danach Schema-Vorgabe auf `READ_WRITE` und Projekt auf ein anderes Rechteschema mit `READ_WRITE` umhängen → Projekt bleibt `READ`.
  - `agent limit rejects blocked actions`: `READ_WRITE` mit `{APPROVE}` 400 `agentLimit.actionBlocked`; `READ` mit `{VIEW}` 400 `agentLimit.actionsOnlyReadWrite`; `READ_WRITE` mit `{VIEW, EDIT}` gelingt.
  - `ProjectAccessIT`:
    - `visible projects need view`: Mitglied mit Rolle ohne `view` sieht das Projekt nicht.
    - `removing membership or deleting group ends visibility` (Review Focus 1): Benutzer sieht Arbeitspaket über `WorkItemQueries`; nach `removeMember` nicht mehr; zweiter Fall: nach `Groups.delete` der Gruppe nicht mehr.
    - `revoking grant and lowering clearance end visibility`: nach `setGrants(…, emptySet())` bzw. `setClearance` auf niedrigere Stufe sieht der Benutzer das Paket auf der strengen Stufe nicht mehr.
    - `can administer`: nur Mitglied einer Rolle mit `ADMINISTER`.
- [ ] **Step 2:** Run beide ITs über tb-run. Expected: FAIL.
- [ ] **Step 3:** Implementieren.
- [ ] **Step 4:** Run `./gradlew ktlintCheck :app:test :app:integrationTest` über tb-run. Expected: grün.
- [ ] **Step 5:** Commit `feat(project): Projekte, Mitglieder und Agentengrenze`.

### Task 5: HTTP-Schnittstelle

**Files:**
- Create: `app/src/main/kotlin/org/protrack/project/http/AdminRoleController.kt`, `AdminPermissionSchemeController.kt`, `AdminSecuritySchemeController.kt`, `AdminProjectController.kt`, `ProjectController.kt`
- Modify: `app/src/main/kotlin/org/protrack/web/ProblemHandler.kt` (Handler für `ProjectException`)
- Modify: `app/src/test/kotlin/org/protrack/architecture/ModuleBoundaryTest.kt` nur falls nötig (web → project erlaubt, project → web nicht)
- Test: `app/src/test/kotlin/org/protrack/project/http/AdminProjectApiIT.kt`, `ProjectApiIT.kt`

**Interfaces:**
- Consumes: Tasks 3 und 4; `identity.CurrentAccount.require(): Account` (mit `id`, `isAdmin`).
- Produces (JSON, Schlüssel von Aktionen als `PermissionAction.key`, Modi als `AgentLimitMode.key`):
  - `GET/POST /api/v1/admin/roles`, `PATCH/DELETE /api/v1/admin/roles/{id}`
  - `GET/POST /api/v1/admin/permission-schemes`, `PATCH/DELETE /api/v1/admin/permission-schemes/{id}`, `PUT /api/v1/admin/permission-schemes/{id}/grants/{roleId}` (Body `{"actions":[…]}`)
  - `GET/POST /api/v1/admin/security-schemes`, `PATCH/DELETE /api/v1/admin/security-schemes/{id}`, `POST /api/v1/admin/security-schemes/{id}/levels` (Body `{"key","name","afterLevelId"}`), `PATCH/DELETE /api/v1/admin/security-schemes/{id}/levels/{levelId}`, `PUT /api/v1/admin/security-schemes/{id}/clearances/{roleId}` (Body `{"levelId": uuid|null}`)
  - `GET/POST /api/v1/admin/projects`, `PATCH /api/v1/admin/projects/{key}` (Name, Zeitzone), `PUT /api/v1/admin/projects/{key}/permission-scheme`, `PUT /api/v1/admin/projects/{key}/security-scheme`
  - `GET /api/v1/projects` (sichtbare; Feld `canAdminister` je Projekt), `GET /api/v1/projects/{key}`, `GET/POST/DELETE /api/v1/projects/{key}/members`, `GET/PUT /api/v1/projects/{key}/agent-limit`, `PUT /api/v1/projects/{key}/default-level`
- Regeln: `/api/v1/admin/**` schützt der bestehende Filter aus S1-1a. Unter `/api/v1/projects/{key}`: nicht sichtbar und kein Administrator → 404 `project.notFound`; sichtbar, ändernd ohne `ADMINISTER` und kein Administrator → 403 `auth.forbidden`. Der Administrator darf alle Projektpfade auch ohne Mitgliedschaft.

- [ ] **Step 1: Failing tests** (MockMvc, Muster aus `AdminApiIT`/`SessionApiIT`):
  - Nicht-Administrator: 403 auf `GET /api/v1/admin/projects`.
  - `foreign project looks like missing project` (Review Focus 4): Mitglied ohne Rolle im Projekt `PT` bekommt auf `GET /api/v1/projects/PT` und `GET /api/v1/projects/XX` (nicht vorhanden) dieselbe Antwort (404, `key = project.notFound`, gleicher Body).
  - Mitglied mit `view`, ohne `administer`: `PUT …/agent-limit` 403; Projektverwalter: 200; Administrator ohne Mitgliedschaft: 200.
  - `PUT …/agent-limit` mit `{"mode":"read_write","actions":["approve"]}` → 400 `agentLimit.actionBlocked`.
  - CSRF fehlt bei `POST /api/v1/admin/roles` → 403.
  - Durchlauf: Rolle, Schemata, Projekt mit `lead` anlegen; das `lead`-Mitglied sieht das Projekt in `GET /api/v1/projects` mit `canAdminister = true`.
- [ ] **Step 2:** Run beide ITs über tb-run. Expected: FAIL.
- [ ] **Step 3:** Controller und `ProblemHandler` implementieren.
- [ ] **Step 4:** Run `./gradlew ktlintCheck :app:test :app:integrationTest` über tb-run. Expected: grün.
- [ ] **Step 5:** Commit `feat(project): REST-Schnittstelle für Projekte und Schemata`.

### Task 6: Oberfläche – Rollen und Schemata

**Files:**
- Create: `web/src/pages/admin/RolesPage.tsx`, `PermissionSchemesPage.tsx`, `SecuritySchemesPage.tsx` mit Tests `*.test.tsx`
- Create: `web/src/pages/admin/clearanceMatrix.ts` mit `clearanceMatrix.test.ts`
- Create: `web/src/locales/de/project.json`
- Modify: `web/src/routes.tsx`, Navigation der Verwaltung, `web/src/api/errorKeys.ts`, `web/src/locales/de/errors.json`, i18n-Registrierung des Namensraums `project`

**Interfaces:**
- Consumes: API aus Task 5; `apiFetch` aus `web/src/api/client.ts`; Dialog-Komponente aus S1-1a.
- Produces: Routen `/verwaltung/rollen`, `/verwaltung/rechteschemata`, `/verwaltung/sichtbarkeitsschemata` unter `RequireAdmin`; Verwaltungsnavigation in der Reihenfolge Konten | Gruppen | Rollen | Rechteschemata | Sichtbarkeitsschemata | Projekte.
- `clearanceMatrix.ts`: `export function checkedLevels(levels: {id: string; rank: number}[], clearanceLevelId: string | null): Set<string>` (Rang 0 immer, dazu alle Ränge ≤ Rang der Freigabe) und `export function clearanceForClick(levels: {id: string; rank: number}[], clickedLevelId: string, current: string | null): string | null` (Klick auf eine Stufe setzt die Freigabe auf sie; Klick auf die aktuelle strengste Stufe senkt auf die nächstoffenere, bei Rang 0 auf `null`).

- [ ] **Step 1: Failing tests:**
  - `clearanceMatrix.test.ts`: Stufen 0, 1, 2; Freigabe auf 2 → alle drei gesetzt; `null` → nur Rang 0; Klick auf 1 bei Freigabe 2 → Freigabe 1; Klick auf 2 bei Freigabe 2 → Freigabe 1; Klick auf 0 bei Freigabe auf 0 → `null`.
  - `PermissionSchemesPage.test.tsx`: Matrix zeigt 13 Aktionsspalten je Rolle; Häkchen schickt `PUT …/grants/{roleId}` mit der neuen Menge; Vorgabe-Auswahl Agentengrenze schickt `PATCH`.
  - `SecuritySchemesPage.test.tsx`: Stufe „nach X einfügen“ schickt `afterLevelId`; Rang-0-Stufe hat keinen Löschknopf; Fehler `level.inUse` erscheint als Katalogtext.
  - `RolesPage.test.tsx`: anlegen, umbenennen, löschen mit Fehler `role.inUse` als Katalogtext.
- [ ] **Step 2:** Run `pnpm --dir web test` über tb-run. Expected: FAIL.
- [ ] **Step 3:** Implementieren.
- [ ] **Step 4:** Run `pnpm --dir web run ci` über tb-run. Expected: grün.
- [ ] **Step 5:** Commit `feat(web): Verwaltung von Rollen und Schemata`.

### Task 7: Oberfläche – Projekte und Projekteinstellungen

**Files:**
- Create: `web/src/pages/admin/ProjectsAdminPage.tsx`, `web/src/pages/ProjectsPage.tsx`, `web/src/pages/ProjectSettingsPage.tsx` mit Tests
- Modify: `web/src/routes.tsx`, `web/src/locales/de/project.json`, Navigation

**Interfaces:**
- Consumes: API aus Task 5; Seiten und Katalog aus Task 6; `PermissionAction`-Schlüssel der harten Sperre als Konstante `AGENT_BLOCKED_ACTIONS` in `web/src/pages/agentLimit.ts` (gleiche Liste wie Global Constraints).
- Produces: Routen `/verwaltung/projekte` (Administrator), `/projekte` (alle Angemeldeten), `/projekte/:key/einstellungen` (Projektverwalter oder Administrator; sonst Hinweis aus dem Katalog statt Formular).

- [ ] **Step 1: Failing tests:**
  - `ProjectsAdminPage.test.tsx`: Anlegen mit Schlüssel `"pt"` zeigt Katalogtext zu `project.keyInvalid` aus der Serverantwort; Formular wählt die Rolle für die Startgruppe vor, wenn das Rechteschema genau eine Rolle mit `administer` hat.
  - `ProjectsPage.test.tsx`: Liste aus `GET /api/v1/projects`; Link „Einstellungen“ nur bei `canAdminister`.
  - `ProjectSettingsPage.test.tsx`: Agentengrenze `read_write` zeigt die sieben wählbaren Aktionen; die sechs gesperrten erscheinen nicht; Modus `read` blendet die Aktionsliste aus; Mitglied hinzufügen schickt `POST …/members`; Vorgabestufe wählbar aus den Stufen des Schemas.
- [ ] **Step 2:** Run `pnpm --dir web test` über tb-run. Expected: FAIL.
- [ ] **Step 3:** Implementieren.
- [ ] **Step 4:** Run `pnpm --dir web run ci` über tb-run. Expected: grün.
- [ ] **Step 5:** Commit `feat(web): Projekte und Projekteinstellungen`.

### Task 8: Gesamtlauf, Rauchtest und Nachweise

**Files:**
- Modify: `docs/nachweise/stufe-1-ist-aufwand.md` (Zeilen S1-1b: KI-Laufzeit aus Commit-Zeitstempeln wie bei S1-1a, Prüfzeit `offen`)
- Modify: `docs/roadmap.md` (Stand-Block Stufe 1, Prüfhistorie), `README.md` (Status), `docs/arc42/README.md` (Modul `project`: Schemata, Views, Laufzeitsicht Rechteprüfung)

- [ ] **Step 1:** Run `./ci.sh` über tb-run. Expected: Exit 0.
- [ ] **Step 2:** Rauchtest auf testbox mit `docker compose` und `bootRun` im Profil `dev` (Ablauf wie S1-1a Task 9, danach `docker compose down` ohne `-v`): als Administrator Rolle anlegen, Rechteschema und Sichtbarkeitsschema mit zweiter Stufe anlegen, Projekt `PT` mit Startgruppe anlegen; als Mitglied der Startgruppe anmelden, `/projekte` zeigt `PT`, Agentengrenze auf `read` setzen; als Benutzer ohne Mitgliedschaft `GET /api/v1/projects/PT` → 404. Expected: alle Schritte wie beschrieben, keine Fehler im Log.
- [ ] **Step 3:** Nachweise und Doku nachziehen; Doku-Tests `./gradlew :app:test --tests "*RepositoryLayoutTest*" :perf:test --tests "*DecisionRecordTest*"` über tb-run. Expected: grün.
- [ ] **Step 4:** Commit `docs: S1-1b abgeschlossen`.
