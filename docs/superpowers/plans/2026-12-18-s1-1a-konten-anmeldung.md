# S1-1a Konten, Anmeldung, Sitzung, Gruppen – Umsetzungsplan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Lokale Konten mit Einladungslink, Anmeldung mit Sitzung in PostgreSQL, Gruppen und eine Verwaltungsoberfläche für Administratoren.

**Architecture:** Fachlogik und REST-Controller im Modul `identity` (SQL nur in `identity.internal`, Controller in `identity.http`). Neues Modul `org.protrack.web` mit Spring Security, Spring Session JDBC, CSRF und `problem+json`. Web-App erhält React Router, einen API-Client mit CSRF-Kopfzeile und die Seiten Anmelden, Passwort setzen, Konto, Verwaltung.

**Tech Stack:** Kotlin 2.4, Spring Boot 4.2 (Web MVC, Security 7, Session JDBC), Jackson 3 (`tools.jackson`), PostgreSQL 18.7, Flyway, Testcontainers; React 19, React Router, i18next, Vitest.

**Spec:** `docs/superpowers/specs/2026-12-18-s1-1a-konten-anmeldung-design.md`

## Global Constraints

- Strikte Roadmap: nichts aus S1-1b, S1-7, S1-8, S1-12 vorwegnehmen (Spec §4).
- Testläufe nur auf testbox über `tb-run`. Vorlage (zsh, `${P}` mit Klammern):
  `R=$(git rev-parse --show-toplevel); P=$(basename "$R"); rsync -a --delete --exclude node_modules --exclude target --exclude .venv --exclude dist --exclude __pycache__ --exclude .mcp.json --exclude .pindex --exclude .claude/settings.local.json --exclude .superpowers --exclude build --exclude .gradle "$R/" testbox:work/$P/ && ssh testbox "tb-run '${P}:test (cachytop)' -- bash -lc 'cd ~/work/$P && <befehl>'"`
- Gradle: Unit-Tests `./gradlew :app:test`, Integrationstests (`@Tag("integration")`, Basis `PostgresTestBase`) `./gradlew :app:integrationTest`.
- Web: `pnpm --dir web run ci` (peers, lint, typecheck, test, build, e2e).
- Kein Text fest im Code; alle Texte im Katalog `web/src/locales/de/*.json`; `noHardcodedText.test.ts` bleibt grün.
- Abhängigkeiten mit exakter Version; Gradle-Starter über den Spring-Boot-BOM ohne eigene Version.
- Jackson 2 (`com.fasterxml.jackson.databind`) ist im Produktionscode verboten (`ModuleBoundaryTest`).
- Passwort: mindestens 12 Zeichen, höchstens 64 Zeichen und höchstens 72 Byte UTF-8 (bcrypt-Grenze; Abweichung von Spec 7.2 „128“, siehe Task 1). Hash über `PasswordEncoderFactories.createDelegatingPasswordEncoder()` (`{bcrypt}`).
- Link: 32 Zufallsbytes (`SecureRandom`), Base64url ohne Auffüllung; gespeichert SHA-256 hex; gültig 7 Tage; einmal nutzbar.
- Sitzung: Cookie `HttpOnly`, `SameSite=Lax`, `Secure` wenn `protrack.cookie-secure=true` (Vorgabe `true`, in `application-dev` `false`); Leerlauf 8 h (`spring.session.timeout=8h`); Sitzungs-ID wechselt bei Anmeldung.
- Commits auf Deutsch, Ende `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`.

## Review Focus

1. Anmeldename in anderer Schreibweise („Ada“ gegen „ada“): Anlegen ergibt 409 `user.loginTaken`, Anmeldung mit „ADA“ gelingt. – Test in Task 2 und Task 4.
2. Gesperrtes Konto mit offener Sitzung in einem zweiten Browser: nächste Anfrage 401, Sitzungszeile gelöscht. – Test in Task 5.
3. Derselbe Link zweimal gleichzeitig eingelöst: genau einer gelingt. – Test in Task 3.
4. Letzter aktiver Administrator entzieht sich das Admin-Kennzeichen oder wird gesperrt: 409 `user.lastAdmin`, auch bei zwei gleichzeitigen Anfragen. – Test in Task 2.
5. Passwort mit Umlauten über 72 Byte, aber unter 64 Zeichen: 400 `password.tooLong`, kein stilles Abschneiden. – Test in Task 2.

---

### Task 0: Konzept-Nachtrag und Spec-Korrektur

**Files:**
- Modify: `docs/konzept-v3.md` (§9, Punkt „Anmeldung“)
- Modify: `docs/superpowers/specs/2026-12-18-s1-1a-konten-anmeldung-design.md` (7.2 Passwortlänge)

- [ ] **Step 1:** In Konzept §9 unter „Anmeldung“ einen Unterpunkt „Nachtrag 2026-12-18, Entwurf `docs/superpowers/specs/2026-12-18-s1-1a-konten-anmeldung-design.md`“ ergänzen: Konten entstehen per Einladungslink des Administrators, einmal nutzbar, 7 Tage gültig; bis S1-1b trägt ein Konto ein globales Admin-Kennzeichen, das danach dem Recht „verwalten“ auf Systemebene entspricht; die Sitzung der Oberfläche liegt in PostgreSQL. Änderungstabelle am Ende des Konzepts um eine Zeile 2026-12-18 ergänzen.
- [ ] **Step 2:** Spec 7.2: „höchstens 128“ ersetzen durch „höchstens 64 Zeichen und 72 Byte UTF-8 (Grenze von bcrypt; Festlegung durch Claude im Plan)“.
- [ ] **Step 3:** Doku-Tests: `./gradlew :app:test --tests "*RepositoryLayoutTest*" :perf:test --tests "*DecisionRecordTest*"` über tb-run. Expected: BUILD SUCCESSFUL.
- [ ] **Step 4:** Commit `docs: Nachtrag Konten und Sitzung in Konzept §9 (S1-1a)`.

### Task 1: Schema

**Files:**
- Create: `app/src/main/resources/db/migration/identity/V0021__identity_accounts.sql`
- Create: `app/src/main/resources/db/migration/identity/V0022__identity_spring_session.sql`
- Modify: `app/src/test/kotlin/org/protrack/testsupport/TestData.kt` (`group` setzt `name`)
- Modify: `perf/src/main/kotlin/org/protrack/perf/data/CopyDataGenerator.kt:336-345` (Spalte `name` = Schlüssel)
- Modify: `app/src/test/kotlin/org/protrack/identity/IdentitySchemaIT.kt`

**Interfaces:**
- Produces: Spalten `app_user.password_hash text NULL`, `status text NOT NULL DEFAULT 'invited' CHECK (status IN ('invited','active','locked'))`, `is_admin boolean NOT NULL DEFAULT false`, `created_at/updated_at timestamptz NOT NULL DEFAULT now()`; `UNIQUE INDEX app_user_login_lower_idx ON app_user (lower(login))`; `user_group.name text NOT NULL`; Tabelle `password_link (id uuid PK, user_id uuid NOT NULL REFERENCES app_user ON DELETE CASCADE, token_hash text NOT NULL UNIQUE, purpose text NOT NULL CHECK (purpose IN ('invite','reset')), expires_at timestamptz NOT NULL, used_at timestamptz NULL, created_by uuid NULL REFERENCES app_user, created_at timestamptz NOT NULL DEFAULT now())`; Tabellen `spring_session`, `spring_session_attributes` exakt nach `schema-postgresql.sql` von Spring Session JDBC.
- `user_group.name`: in V0021 `ADD COLUMN name text`, `UPDATE … SET name = key`, dann `SET NOT NULL`.

- [ ] **Step 1: Failing tests in `IdentitySchemaIT`:** `login is unique ignoring case` (`data.user("Ada")` nach `data.user("ada")` → SQLSTATE 23505); `new user defaults to invited without admin` (Status `invited`, `is_admin` false, `password_hash` NULL); `status accepts only known values` (Update auf `'deleted'` → 23514); `group needs a name` (Insert ohne `name` → 23502); `password link token hash is unique` (23505).
- [ ] **Step 2:** `./gradlew :app:integrationTest --tests "*IdentitySchemaIT*"` → Expected: FAIL (Spalten fehlen).
- [ ] **Step 3:** Migrationen schreiben; `TestData.group` und `CopyDataGenerator` um `name` ergänzen. `ViewContractTest` bleibt unverändert (Views V0010 nicht anfassen).
- [ ] **Step 4:** `./gradlew :app:integrationTest --tests "*IdentitySchemaIT*" --tests "*ViewContent*" --tests "*FlywayStartIT*" :app:test --tests "*TableOwnershipTest*" --tests "*ViewContractTest*" :perf:test --tests "*CopyDataGeneratorTest*"` → Expected: PASS.
- [ ] **Step 5:** Commit `feat(identity): Schema für Konten, Links und Sitzungen`.

### Task 2: Konten und Gruppen (Fachlogik)

**Files:**
- Create: `app/src/main/kotlin/org/protrack/identity/Accounts.kt` (öffentliche API: Typen und Schnittstelle)
- Create: `app/src/main/kotlin/org/protrack/identity/IdentityException.kt`
- Create: `app/src/main/kotlin/org/protrack/identity/internal/JdbcAccounts.kt`, `internal/JdbcGroups.kt`, `internal/PasswordPolicy.kt`
- Test: `app/src/test/kotlin/org/protrack/identity/AccountsIT.kt`, `GroupsIT.kt`, `internal/PasswordPolicyTest.kt`

**Interfaces:**
- Produces:
  - `enum class AccountStatus { INVITED, ACTIVE, LOCKED }`
  - `data class Account(val id: UUID, val login: String, val displayName: String, val status: AccountStatus, val isAdmin: Boolean)`
  - `data class Group(val id: UUID, val key: String, val name: String, val memberIds: List<UUID>)`
  - `interface Accounts { fun create(login: String, displayName: String, isAdmin: Boolean): Account; fun find(id: UUID): Account?; fun findByLogin(login: String): Account? /* ohne Rücksicht auf Groß-/Kleinschreibung */; fun list(): List<Account> /* sortiert nach lower(login) */; fun update(id: UUID, displayName: String?, status: AccountStatus?, isAdmin: Boolean?): Account; fun passwordHash(id: UUID): String?; fun changePassword(id: UUID, oldPassword: String, newPassword: String) }`
  - `interface Groups { fun list(): List<Group>; fun create(key: String, name: String): Group; fun rename(id: UUID, name: String): Group; fun delete(id: UUID); fun addMember(id: UUID, userId: UUID); fun removeMember(id: UUID, userId: UUID) }`
  - `class IdentityException(val key: String, val status: Int) : RuntimeException(key)` mit Schlüsseln: `user.notFound` 404, `user.loginTaken` 409, `user.lastAdmin` 409, `user.invalidTransition` 409, `password.tooShort` 400, `password.tooLong` 400, `password.wrongOld` 400, `group.notFound` 404, `group.keyTaken` 409, `link.invalid` 410.
  - `fun interface SessionTerminator { fun terminateAll(userId: UUID) }` in `identity` (öffentlich); `update` mit Status `LOCKED` ruft es nach dem Commit (`TransactionSynchronization.afterCommit`); Implementierung liefert Task 5.
  - Ereignis nach Passwortwechsel: `changePassword` ruft ebenfalls `terminateAll` (andere Sitzungen enden; die eigene erneuert der Controller in Task 4).
- Regeln: `update` setzt `INVITED → ACTIVE` nie (nur Link-Einlösung, Task 3); erlaubt `ACTIVE ↔ LOCKED`, `INVITED → LOCKED`, `LOCKED → INVITED` falls `password_hash` NULL sonst `LOCKED → ACTIVE`; sonst `user.invalidTransition`. Letzter-Admin-Prüfung in derselben Transaktion nach `SELECT id FROM app_user WHERE is_admin AND status = 'active' FOR UPDATE`. Gruppenschlüssel: `^[a-z][a-z0-9-]{1,31}$`, sonst 400 `group.keyInvalid`.

- [ ] **Step 1: Failing tests.** `PasswordPolicyTest`: 11 Zeichen → `password.tooShort`; 12 → ok; 64 ASCII → ok; 65 → `password.tooLong`; `"ä".repeat(37)` (74 Byte) → `password.tooLong`. `AccountsIT`: `create rejects login differing only in case` (409 `user.loginTaken`); `findByLogin ignores case`; `last active admin cannot be locked or demoted` (beide 409 `user.lastAdmin`); `two concurrent demotions of the only two admins leave one admin` (zwei Threads, `CountDownLatch`, danach genau ein aktiver Admin, eine Anfrage mit `user.lastAdmin`); `locking calls the session terminator after commit`; `changePassword rejects wrong old password`; `invited cannot be set active by update`. `GroupsIT`: Anlegen, Umbenennen, `key` unveränderlich (kein API-Weg), doppelter Schlüssel 409, Löschen entfernt Mitgliedschaften, Konto bleibt; ungültiger Schlüssel `Dev` → `group.keyInvalid`.
- [ ] **Step 2:** `./gradlew :app:test --tests "*PasswordPolicyTest*" :app:integrationTest --tests "*AccountsIT*" --tests "*GroupsIT*"` → Expected: FAIL (Klassen fehlen).
- [ ] **Step 3:** Implementieren; `@Transactional` auf den Implementierungen; IDs per `UuidV7.generate()`; Abhängigkeit `spring-security-crypto` (nur Krypto, über BOM) für den Encoder, `PasswordEncoder` als Bean in `identity.internal`.
- [ ] **Step 4:** gleicher Befehl → Expected: PASS; zusätzlich `:app:test --tests "*ModuleBoundaryTest*" --tests "*TableOwnershipTest*"` grün.
- [ ] **Step 5:** Commit `feat(identity): Konten und Gruppen`.

### Task 3: Passwort-Links

**Files:**
- Create: `app/src/main/kotlin/org/protrack/identity/PasswordLinks.kt`, `internal/JdbcPasswordLinks.kt`
- Test: `app/src/test/kotlin/org/protrack/identity/PasswordLinksIT.kt`

**Interfaces:**
- Consumes: `Accounts`, `PasswordPolicy`, `SessionTerminator` (Task 2).
- Produces:
  - `enum class LinkPurpose { INVITE, RESET }`
  - `data class IssuedLink(val token: String, val expiresAt: Instant)` – Klartext-Token nur hier.
  - `data class LinkInfo(val login: String, val purpose: LinkPurpose)`
  - `interface PasswordLinks { fun issue(userId: UUID, createdBy: UUID?): IssuedLink; fun inspect(token: String): LinkInfo; fun redeem(token: String, newPassword: String): Account }`
- Regeln: `issue` wählt `INVITE`, wenn `password_hash` NULL, sonst `RESET`; setzt `used_at = now()` auf alle offenen Links des Kontos; verweigert bei `LOCKED` mit `user.invalidTransition`. `inspect`/`redeem` werfen für unbekannt, abgelaufen, benutzt oder gesperrtes Konto einheitlich `link.invalid` (410). `redeem` löst per `UPDATE password_link SET used_at = now() WHERE token_hash = :h AND used_at IS NULL AND expires_at > now() RETURNING user_id` ein, setzt Hash, Status `INVITED → ACTIVE`, ruft `terminateAll`. Ablaufzeit über `java.time.Clock`-Bean (testbar).

- [ ] **Step 1: Failing tests:** `issued token is stored only as sha256 hash` (Spalte ≠ Token, = `sha256Hex(token)`); `redeem activates invited account and sets password` (Anmeldung danach mit `PasswordEncoder.matches`); `redeem twice fails with link.invalid`; `concurrent redeem succeeds exactly once` (zwei Threads, Latch); `expired link is invalid` (Clock + 7 Tage + 1 s); `new link invalidates older open link`; `reset on active account keeps status and ends sessions`; `link for locked account cannot be issued`; `redeem enforces password policy` (11 Zeichen → `password.tooShort`, Link bleibt einlösbar).
- [ ] **Step 2:** `./gradlew :app:integrationTest --tests "*PasswordLinksIT*"` → Expected: FAIL.
- [ ] **Step 3:** Implementieren.
- [ ] **Step 4:** gleicher Befehl → Expected: PASS.
- [ ] **Step 5:** Commit `feat(identity): Einladungs- und Rücksetzlinks`.

### Task 4: Modul `web`, Sicherheit, Sitzungs-Endpunkte

**Files:**
- Modify: `gradle/libs.versions.toml`, `app/build.gradle.kts` (Starter `spring-boot-starter-webmvc`, `spring-boot-starter-security`, `spring-boot-starter-session-jdbc`; Test: `spring-boot-starter-webmvc-test`, `spring-boot-starter-security-test` – Artefaktnamen gegen den Boot-4.2-BOM prüfen und bei Abweichung im Ledger vermerken)
- Create: `app/src/main/kotlin/org/protrack/web/ModuleMetadata.kt` (`@ApplicationModule(displayName = "web")`), `web/SecurityConfig.kt`, `web/ProblemHandler.kt`, `web/CurrentUser.kt`
- Create: `app/src/main/kotlin/org/protrack/identity/http/SessionController.kt`, `identity/http/PasswordLinkController.kt`
- Modify: `app/src/main/resources/application.yml` (`spring.session.jdbc.initialize-schema: never`, `spring.session.timeout: 8h`, `server.servlet.session.cookie.same-site: lax`, `server.servlet.session.cookie.http-only: true`, `server.servlet.session.cookie.secure: ${protrack.cookie-secure}`, `protrack.cookie-secure: true`, `protrack.base-url: ${PROTRACK_BASE_URL:http://localhost:5173}`); Create `application-dev.yml` mit `protrack.cookie-secure: false`
- Modify: `app/src/test/kotlin/org/protrack/architecture/ModuleBoundaryTest.kt` (erwartete Module plus `web`; Testname anpassen)
- Test: `app/src/test/kotlin/org/protrack/identity/http/SessionApiIT.kt`, `PasswordLinkApiIT.kt`

**Interfaces:**
- Consumes: `Accounts`, `PasswordLinks`, `IdentityException`.
- Produces:
  - Prinzipal der Sitzung = Konto-ID als String. `UserDetailsService` lädt per `Accounts.findByLogin`; `isEnabled = status == ACTIVE`.
  - `CurrentUser` (in `web`): pro Anfrage Konto per ID aus der DB laden; fehlt es oder ist es nicht `ACTIVE`, Sitzung ungültig machen und 401. Bean-Funktion `fun currentAccount(): Account` für Controller.
  - Zugriffsregeln: offen `POST/GET /api/v1/session`, `GET/POST /api/v1/password-links/**`; `/api/v1/admin/**` nur `isAdmin` (frisch geladen); übrige `/api/v1/**` angemeldet; unangemeldet 401 ohne Weiterleitung; kein Formular-Login, kein Basic.
  - CSRF: `csrf { spa() }` (Cookie `XSRF-TOKEN`, Kopfzeile `X-XSRF-TOKEN`) für alle ändernden Anfragen einschließlich `POST /api/v1/session`.
  - Fehler: `ProblemHandler` bildet `IdentityException` auf `application/problem+json` mit `{"type":"about:blank","status":…,"key":"<schlüssel>"}` ab; Spring-Security-401/403 ebenfalls mit `key` `auth.required` bzw. `auth.forbidden`; Validierungsfehler `request.invalid` 400.
  - JSON: `POST /api/v1/session {login, password}` → 200 `{id, login, displayName, isAdmin}`; jede `AuthenticationException` → 401 `auth.invalid`; Sitzung per `HttpSessionSecurityContextRepository` gespeichert, ID gewechselt. `GET /api/v1/session` → 200 dasselbe oder 401 `auth.required`. `DELETE /api/v1/session` → 204. `PUT /api/v1/session/password {oldPassword, newPassword}` → 204, eigene Sitzungs-ID wechselt. `GET /api/v1/password-links/{token}` → 200 `{login, purpose}`; `POST /api/v1/password-links/{token} {password}` → 204.

- [ ] **Step 1: Failing tests** (`@SpringBootTest` + `@AutoConfigureMockMvc` auf `PostgresTestBase`): `login with correct password returns account and session cookie`; `login error is identical for unknown login, wrong password, invited and locked account` (Status und Body gleich); `login without csrf token is 403`; `session id changes on login` (Fixierung); `get session without login is 401 with key auth.required`; `logout ends session`; `change password requires old password`; `link inspect and redeem without login`; `invalid link is 410 link.invalid`; `admin path is 403 for non-admin`. `ModuleBoundaryTest` erwartet `web`.
- [ ] **Step 2:** `./gradlew :app:test --tests "*ModuleBoundaryTest*" :app:integrationTest --tests "*SessionApiIT*" --tests "*PasswordLinkApiIT*"` → Expected: FAIL.
- [ ] **Step 3:** Implementieren.
- [ ] **Step 4:** gleicher Befehl plus `./gradlew :app:integrationTest` (alle) → Expected: PASS; Flowable- und Abfragetests unverändert grün.
- [ ] **Step 5:** Commit `feat(web): Anmeldung mit Sitzung in PostgreSQL`.

### Task 5: Verwaltungs-API und Sitzungsende

**Files:**
- Create: `app/src/main/kotlin/org/protrack/identity/http/AdminUserController.kt`, `identity/http/AdminGroupController.kt`
- Create: `app/src/main/kotlin/org/protrack/web/JdbcSessionTerminator.kt` (implementiert `SessionTerminator` mit `FindByIndexNameSessionRepository.findByPrincipalName` und `deleteById`)
- Test: `app/src/test/kotlin/org/protrack/identity/http/AdminApiIT.kt`

**Interfaces:**
- Consumes: `Accounts`, `Groups`, `PasswordLinks`, `SessionTerminator`, `CurrentUser`.
- Produces: Endpunkte nach Spec 7.4. `POST /api/v1/admin/users {login, displayName, isAdmin}` → 201 `Account`; `PATCH …/users/{id} {displayName?, status?, isAdmin?}` → 200; `POST …/users/{id}/password-links` → 201 `{url, expiresAt}` mit `url = "${protrack.base-url}/passwort-setzen/${token}"`; Gruppen: `GET`, `POST {key, name}` 201, `PATCH {name}`, `DELETE` 204, `PUT/DELETE …/members/{userId}` 204.

- [ ] **Step 1: Failing tests:** `admin creates user and link url contains base url and token`; `non-admin gets 403 auth.forbidden on every admin endpoint` (parametrisiert über alle Pfade); `locking a user kills the session of that user` (zweite MockMvc-Sitzung des Kontos → danach 401, `spring_session` ohne Zeile mit `principal_name` = ID); `demoted admin loses admin access on next request without new login`; `create user with login differing only in case is 409 user.loginTaken`; Gruppen-CRUD und Mitgliedschaft über HTTP; `missing csrf on admin post is 403`.
- [ ] **Step 2:** `./gradlew :app:integrationTest --tests "*AdminApiIT*"` → Expected: FAIL.
- [ ] **Step 3:** Implementieren.
- [ ] **Step 4:** gleicher Befehl → Expected: PASS.
- [ ] **Step 5:** Commit `feat(identity): Verwaltungs-API für Konten und Gruppen`.

### Task 6: Erster Administrator

**Files:**
- Create: `app/src/main/kotlin/org/protrack/identity/internal/FirstAdminBootstrap.kt` (`ApplicationRunner`)
- Test: `app/src/test/kotlin/org/protrack/identity/FirstAdminBootstrapIT.kt`

**Interfaces:**
- Consumes: `Accounts`, `PasswordLinks`.
- Produces: Methode `fun ensureAdmin(): IssuedLink?` (vom Runner aufgerufen; im Test direkt). Ohne aktiven Admin: Konto `admin` (Anzeigename `Administrator`, `isAdmin = true`) anlegen, falls fehlend; neuen Link erzeugen; `log.warn("Kein aktiver Administrator. Einladungslink: {}", url)`. Mit aktivem Admin: `null`, kein Log. `admin` belegt ohne Admin-Kennzeichen: `IllegalStateException("Anmeldename admin ist belegt, aber kein Administrator; Start abgebrochen")`.

- [ ] **Step 1: Failing tests:** `empty database creates invited admin and link`; `database with users but no admin creates admin` (`data.user("user00001")` vorher); `second call without redeem issues a new link and invalidates the first`; `active admin present issues nothing`; `admin login taken by non-admin aborts`.
- [ ] **Step 2:** `./gradlew :app:integrationTest --tests "*FirstAdminBootstrapIT*"` → Expected: FAIL.
- [ ] **Step 3:** Implementieren. Andere ITs dürfen durch den Runner nicht gestört werden: `PostgresTestBase` leert Tabellen vor jedem Test, der Runner läuft nur beim Kontextstart – prüfen, dass `IdentitySchemaIT` und `AccountsIT` grün bleiben.
- [ ] **Step 4:** `./gradlew :app:integrationTest` → Expected: PASS.
- [ ] **Step 5:** Commit `feat(identity): erster Administrator beim Start`.

### Task 7: Oberfläche – Gerüst, Anmelden, Passwort setzen, Konto

**Files:**
- Modify: `web/package.json` (`react-router` in exakter aktueller Version), `web/vite.config.ts` (`server.proxy: { '/api': 'http://localhost:8080' }`), `web/src/main.tsx`, `web/src/App.tsx`
- Create: `web/src/api/client.ts`, `web/src/auth/SessionContext.tsx`, `web/src/auth/RequireSession.tsx`, `web/src/pages/LoginPage.tsx`, `web/src/pages/SetPasswordPage.tsx`, `web/src/pages/AccountPage.tsx`, `web/src/routes.tsx`
- Create: `web/src/locales/de/auth.json`, `web/src/locales/de/errors.json`; Modify `web/src/i18n/index.ts` (Namensräume `auth`, `errors`)
- Test: `web/src/api/client.test.ts`, `web/src/pages/LoginPage.test.tsx`, `SetPasswordPage.test.tsx`, `AccountPage.test.tsx`, `web/src/routes.test.tsx`

**Interfaces:**
- Produces:
  - `apiFetch<T>(method: 'GET'|'POST'|'PUT'|'PATCH'|'DELETE', path: string, body?: unknown): Promise<T>` – sendet `credentials: 'same-origin'`, bei nicht-GET Kopfzeile `X-XSRF-TOKEN` aus Cookie `XSRF-TOKEN` (fehlt das Cookie, vorher `GET /api/v1/session` auslösen); wirft `ApiError { status: number; key: string }` aus `problem+json`.
  - `useSession(): { account: Account | null; loading: boolean; login(login, password): Promise<void>; logout(): Promise<void>; refresh(): Promise<void> }`.
  - Routen: `/` = bestehende `GanttSpikePage` **ohne** `SessionProvider` und ohne API-Aufruf (Smoke- und Gantt-E2E sowie Perf-URL `/?tasks=…` bleiben unverändert); `/anmelden`; `/passwort-setzen/:token`; geschützt unter `RequireSession`: `/konto`, `/verwaltung/konten`, `/verwaltung/gruppen` (Admin-Routen zusätzlich `isAdmin`, sonst Seite „Kein Zugriff“). `RequireSession` leitet ohne Sitzung nach `/anmelden?weiter=<pfad>`.
  - Fehlerschlüssel der API werden über `t('errors:<key>')` angezeigt; jeder Schlüssel aus Task 2–5 hat einen Eintrag in `errors.json`.

- [ ] **Step 1: Failing tests** (Vitest, `fetch` gemockt): `apiFetch sends xsrf header on post`; `apiFetch maps problem json to ApiError key`; `login page shows translated auth.invalid on 401`; `login redirects to weiter parameter`; `set password page shows login from link and rejects mismatching confirmation without request`; `set password page shows link.invalid text on 410`; `account page changes password`; `protected route without session redirects to /anmelden?weiter=/konto`; `root route renders gantt spike without calling fetch`; `every error key used by the API exists in errors.json` (Liste der Schlüssel als Konstante `API_ERROR_KEYS` in `web/src/api/errorKeys.ts`, gleiche Liste wie `IdentityException` + `auth.*`, `request.invalid`).
- [ ] **Step 2:** `pnpm --dir web run test` → Expected: FAIL.
- [ ] **Step 3:** Implementieren; Texte nur im Katalog.
- [ ] **Step 4:** `pnpm --dir web run ci` → Expected: PASS einschließlich `smoke` und `gantt` E2E.
- [ ] **Step 5:** Commit `feat(web): Anmelden, Passwort setzen, Konto`.

### Task 8: Oberfläche – Verwaltung Konten und Gruppen

**Files:**
- Create: `web/src/pages/admin/UsersPage.tsx`, `web/src/pages/admin/GroupsPage.tsx`, `web/src/locales/de/admin.json`; Modify `web/src/i18n/index.ts`, `web/src/routes.tsx`
- Test: `web/src/pages/admin/UsersPage.test.tsx`, `GroupsPage.test.tsx`

**Interfaces:**
- Consumes: `apiFetch`, `useSession` (Task 7), Endpunkte aus Task 5.
- Produces: Konten-Tabelle (Anmeldename, Anzeigename, Status, Admin) mit Aktionen Anlegen, Sperren/Entsperren, Admin an/aus, Link erzeugen; Link erscheint einmal in einem Dialog mit Kopierknopf (`navigator.clipboard.writeText`) und Hinweistext `admin:link.onceHint`; Gruppenliste mit Anlegen (Schlüssel, Name), Umbenennen, Löschen mit Rückfrage im Dialog (kein `window.confirm`), Mitglieder hinzufügen (Auswahl aus aktiven und eingeladenen Konten) und entfernen.

- [ ] **Step 1: Failing tests:** `users page lists accounts`; `creating a user then issuing a link shows the url once and hides it after closing`; `lock button sends PATCH status LOCKED`; `lastAdmin error is shown translated`; `groups page creates group and adds member`; `delete group asks in dialog before DELETE`.
- [ ] **Step 2:** `pnpm --dir web run test` → Expected: FAIL.
- [ ] **Step 3:** Implementieren.
- [ ] **Step 4:** `pnpm --dir web run ci` → Expected: PASS.
- [ ] **Step 5:** Commit `feat(web): Verwaltung von Konten und Gruppen`.

### Task 9: Gesamtlauf und Nachweise

**Files:**
- Create: `docs/nachweise/stufe-1-ist-aufwand.md` im Spaltenformat von `stufe-0-ist-aufwand.md`, erste Zeile S1-1a mit KI-Laufzeit und Prüfzeit des Auftraggebers (beim Auftraggeber erfragen, nicht schätzen)
- Modify: `docs/roadmap.md` (Block „Stand am …“ Abschnitt 3: S1-1a erledigt; Prüfhistorie Abschnitt 10), `README.md` (Status), `docs/arc42/README.md` (Bausteinsicht: Modul `web`, Laufzeitsicht Anmeldung)

- [ ] **Step 1:** `./ci.sh` über tb-run → Expected: Exit 0.
- [ ] **Step 2:** Manueller Rauchtest auf testbox: App mit Profil `dev` gegen Compose-PostgreSQL starten, Link aus dem Log öffnen (Vite-Dev mit Proxy), Passwort setzen, anmelden, Konto und Gruppe anlegen, Konto sperren. Expected: alles wie beschrieben; danach Prozesse und Container stoppen (`docker compose down` ohne `-v`).
- [ ] **Step 3:** Dokumente nachziehen; Doku-Tests wie in Task 0.
- [ ] **Step 4:** Commit `docs: S1-1a abgeschlossen` und Push nach Rückfrage beim Auftraggeber.
