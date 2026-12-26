package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.protrack.common.Actor
import org.protrack.identity.AccountStatus
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.VIEW
import org.protrack.testsupport.assertSqlState
import org.springframework.boot.logging.LogLevel
import org.springframework.boot.logging.LoggingSystem
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.HexFormat
import java.util.UUID

/**
 * Kein Vergleich nennt einen Klartext: Schlüge er fehl, stünde der Token im Testbericht. Deshalb nur Wahrheitswerte und Hashes.
 */
class AccessTokensIT : AccessTokensTestBase() {
    private fun sha256(text: String) = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(text.toByteArray()))

    @Test
    fun `a new token has the wanted form and is stored as a hash only`() {
        val created =
            tokens.create(
                caller(anna),
                NewToken("  Mein Agent ", TokenScope.Only(setOf(project.id)), setOf(EDIT), validDays = 90),
            )

        assertThat(Regex("ptk_[A-Za-z0-9_-]{43}").matches(created.secret)).isTrue()
        val token = created.token
        assertThat(token.name).isEqualTo("Mein Agent")
        assertThat(token.userId).isEqualTo(anna.id)
        assertThat(token.scope).isEqualTo(TokenScope.Only(setOf(project.id)))
        assertThat(token.actions).containsExactlyInAnyOrder(VIEW, EDIT)
        assertThat(Duration.between(token.createdAt, token.expiresAt)).isEqualTo(Duration.ofDays(90))
        assertThat(token.createdAt).isBetween(Instant.now().minusSeconds(60), Instant.now().plusSeconds(60))
        assertThat(token.revokedAt).isNull()
        val stored = jdbc.sql("SELECT encode(token_hash, 'hex') FROM access_token").query(String::class.java).single()
        assertThat(stored == sha256(created.secret)).isTrue()
        assertThat(tokens.list(caller(anna), anna.id).map { it.token }).containsExactly(token)
    }

    @Test
    fun `without further wishes a token only views and lasts 30 days`() {
        val token = tokens.create(caller(anna), NewToken("Vorgabe", TokenScope.AllProjects)).token

        assertThat(token.scope).isEqualTo(TokenScope.AllProjects)
        assertThat(token.actions).containsExactly(VIEW)
        assertThat(Duration.between(token.createdAt, token.expiresAt)).isEqualTo(Duration.ofDays(30))
        assertThat(tokens.create(caller(anna), NewToken("Leer", TokenScope.AllProjects, emptySet())).token.actions).containsExactly(VIEW)
        val secrets = List(20) { tokens.create(caller(anna), everything).secret }
        assertThat(secrets.toSet().size).isEqualTo(20)
    }

    @Test
    fun `invalid wishes are refused and leave nothing`() {
        val hidden = data.projectWithLevels("QQ")
        data.agentLimit(hidden.id)

        fun refused(token: NewToken) = failure { tokens.create(caller(anna), token) }
        for (name in listOf("", " \t", "x".repeat(81), "a\u0000b", "a\uD800", "a\nb")) {
            assertThat(refused(everything.copy(name = name))).describedAs("name of ${name.length}").isEqualTo("token.nameInvalid" to 400)
        }
        for (days in listOf(-1, 0, 91, Int.MAX_VALUE)) {
            assertThat(refused(everything.copy(validDays = days))).describedAs("$days").isEqualTo("token.validityInvalid" to 400)
        }
        for (ids in listOf(emptySet(), List(101) { UUID.randomUUID() }.toSet())) {
            assertThat(refused(everything.copy(scope = TokenScope.Only(ids)))).isEqualTo("token.projectsInvalid" to 400)
        }
        for (id in listOf(hidden.id, UUID.randomUUID())) {
            assertThat(refused(everything.copy(scope = TokenScope.Only(setOf(project.id, id))))).isEqualTo("project.notFound" to 404)
        }
        for (action in PermissionAction.entries.filter { it.agentBlocked }) {
            assertThat(refused(everything.copy(actions = setOf(VIEW, action)))).isEqualTo("token.actionBlocked" to 400)
        }
        assertThat(tokenCount()).isZero()

        assertThat(failure { tokens.create(caller(anna), everything.copy(name = "\uD83D\uDE00".repeat(80), validDays = 1)) }).isNull()
    }

    /** Was der Dienst abweist, nimmt auch die Tabelle nicht. */
    @Test
    fun `the tables refuse blocked actions, long validity and short hashes`() {
        val token = tokens.create(caller(anna), everything).token
        for (action in PermissionAction.entries.filter { it.agentBlocked }.map { it.key } + "other") {
            assertSqlState("23514") {
                jdbc
                    .sql("INSERT INTO access_token_action VALUES (:id, :action)")
                    .param("id", token.id)
                    .param("action", action)
                    .update()
            }
        }
        for (change in listOf(
            "expires_at = created_at + interval '2161 hours'",
            "expires_at = created_at",
            "token_hash = '\\x00'",
            "name = ''",
            "name = repeat('x', 81)",
        )) {
            assertSqlState("23514") { jdbc.sql("UPDATE access_token SET $change").update() }
        }
    }

    @Test
    fun `an account holds 50 valid tokens, others do not count`() {
        val ids = List(50) { data.token(anna.id) }
        data.token(bert.id)
        val full = "token.limitReached" to 409
        assertThat(failure { tokens.create(caller(anna), everything) }).isEqualTo(full)

        expire(ids[0])
        assertThat(failure { tokens.create(caller(anna), everything) }).isNull()
        assertThat(failure { tokens.create(caller(anna), everything) }).isEqualTo(full)
        tokens.revoke(caller(anna), ids[1])
        assertThat(failure { tokens.create(caller(anna), everything) }).isNull()
        assertThat(failure { tokens.create(caller(anna), everything) }).isEqualTo(full)
        assertThat(failure { tokens.create(caller(bert), everything) }).isNull()
    }

    @Test
    fun `an unusable token is null, whatever the reason`() {
        val created = tokens.create(caller(anna), everything)
        val id = created.token.id
        assertThat(tokens.authenticate(created.secret)).isEqualTo(TokenPrincipal(id, anna.id))

        val body = created.secret.removePrefix("ptk_")
        val unknown = "ptk_" + "A".repeat(43)
        val wrong = listOf("", "ptk_", body, "PTK_$body", created.secret + " ", " " + created.secret, created.secret + "\n", unknown)
        wrong.forEachIndexed { i, secret -> assertThat(tokens.authenticate(secret)).describedAs("wrong form $i").isNull() }
        assertThat(tokens.authenticate("ptk_\u0000$body")).isNull()

        val revoked = tokens.create(caller(anna), everything)
        tokens.revoke(caller(anna), revoked.token.id)
        assertThat(tokens.authenticate(revoked.secret)).isNull()
        val expired = tokens.create(caller(anna), everything)
        expire(expired.token.id)
        assertThat(tokens.authenticate(expired.secret)).isNull()

        // Auch wenn der Status einmal ohne das Ereignis wechselte.
        jdbc.sql("UPDATE app_user SET status = 'locked' WHERE id = :id").param("id", anna.id).update()
        assertThat(tokens.authenticate(created.secret)).isNull()
        assertThat(failure { tokens.create(caller(anna), everything) }).isEqualTo("auth.required" to 401)
        assertThat(failure { tokens.create(caller(Actor.human(UUID.randomUUID())), everything) }).isEqualTo("auth.required" to 401)
    }

    @Test
    fun `another person's token is like a missing one, except for administrators`() {
        val own = tokens.create(caller(anna), everything).token
        val missing = "token.notFound" to 404

        assertThat(failure { tokens.revoke(caller(bert), own.id) }).isEqualTo(missing)
        assertThat(failure { tokens.revoke(caller(bert), UUID.randomUUID()) }).isEqualTo(missing)
        assertThat(failure { tokens.revoke(caller(admin, isAdmin = true), UUID.randomUUID()) }).isEqualTo(missing)
        for (id in listOf(anna.id, UUID.randomUUID())) {
            assertThat(failure { tokens.list(caller(bert), id) }).isEqualTo("user.notFound" to 404)
        }
        assertThat(failure { tokens.list(caller(admin, isAdmin = true), UUID.randomUUID()) }).isEqualTo("user.notFound" to 404)
        assertThat(own.canView()).isTrue()

        assertThat(tokens.list(caller(admin, isAdmin = true), anna.id).map { it.token }).containsExactly(own)
        tokens.revoke(caller(admin, isAdmin = true), own.id)
        assertThat(own.canView()).isFalse()
    }

    @Test
    fun `revoking is immediate and final`() {
        val (first, second) = List(2) { tokens.create(caller(anna), everything).token }
        assertThat(first.canView()).isTrue()

        tokens.revoke(caller(anna), first.id)
        val (revoked) = tokens.list(caller(anna), anna.id).single { it.token.id == first.id }
        val at = revoked.revokedAt
        assertThat(at).isNotNull()
        tokens.revoke(caller(anna), first.id)

        val revokedAt = tokens.list(caller(anna), anna.id).map { it.token.id to it.token.revokedAt }
        assertThat(revokedAt).containsExactly(second.id to null, first.id to at)
        assertThat(first.canView()).isFalse()
        assertThat(second.canView()).isTrue()
    }

    @Test
    fun `the list shows valid tokens first and ends at 100`() {
        val valid = List(3) { data.token(anna.id) }
        val old = List(110) { data.token(anna.id) }
        jdbc
            .sql("UPDATE access_token SET revoked_at = now() WHERE id = ANY (CAST(string_to_array(:ids, ',') AS uuid[]))")
            .param("ids", old.joinToString(","))
            .update()

        val listed = tokens.list(caller(anna), anna.id).map { it.token.id }
        assertThat(listed).isEqualTo(valid.reversed() + old.reversed().take(97))
    }

    @Test
    fun `agents and the system manage no tokens`() {
        val token = tokens.create(caller(anna), everything).token
        data.tokenUse(project.id, token.id)
        for (actor in listOf(token.actor(), Actor.SYSTEM)) {
            val calls =
                listOf<() -> Unit>(
                    { tokens.create(caller(actor), everything) },
                    { tokens.list(caller(actor), anna.id) },
                    { tokens.revoke(caller(actor), token.id) },
                    { tokens.block(actor, project.id, token.id) },
                    { tokens.unblock(actor, project.id, token.id) },
                )
            assertThat(calls.map(::failure)).containsOnly("auth.forbidden" to 403)
        }
        assertThat(token.canView()).isTrue()
    }

    @Test
    fun `locking the account revokes its tokens for good`() {
        val created = tokens.create(caller(anna), everything)
        val other = tokens.create(caller(bert), everything)
        accounts.update(anna.id, null, AccountStatus.LOCKED, null)
        accounts.update(anna.id, null, AccountStatus.ACTIVE, null)

        assertThat(tokens.authenticate(created.secret)).isNull()
        assertThat(created.token.canView()).isFalse()
        val (listed) = tokens.list(caller(anna), anna.id).single()
        assertThat(listed.revokedAt).isNotNull()
        assertThat(tokens.authenticate(other.secret)).isNotNull()
    }

    @Test
    fun `a redeemed password link revokes the tokens, issuing one or changing the own password does not`() {
        val created = tokens.create(caller(anna), everything)
        val other = tokens.create(caller(bert), everything)
        accounts.changePassword(anna.id, PASSWORD, "another password 456")
        accounts.update(anna.id, "Anna", null, null)
        val link = links.issue(anna.id, null)
        assertThat(tokens.authenticate(created.secret)).isNotNull()

        links.redeem(link.token, "correct horse battery")
        assertThat(tokens.authenticate(created.secret)).isNull()
        assertThat(created.token.canView()).isFalse()
        assertThat(tokens.authenticate(other.secret)).isNotNull()
    }

    /** Spec S1-7 4.1: Der Mensch entscheidet beim eigenen Passwortwechsel selbst. */
    @Test
    fun `an own password change revokes the tokens on request only`() {
        val created = tokens.create(caller(anna), everything)
        val other = tokens.create(caller(bert), everything)
        val wrong = failure { accounts.changePassword(anna.id, "not the password", "another password 456", revokeTokens = true) }
        assertThat(wrong).isEqualTo("password.wrongOld" to 400)
        assertThat(tokens.authenticate(created.secret)).isNotNull()

        accounts.changePassword(anna.id, PASSWORD, "another password 456", revokeTokens = true)

        assertThat(tokens.authenticate(created.secret)).isNull()
        assertThat(created.token.canView()).isFalse()
        assertThat(tokens.authenticate(other.secret)).isNotNull()
    }

    @Test
    fun `a project blocks single tokens that acted in it`() {
        val far = data.project("QQ", schemeOf("permission_scheme_id"), schemeOf("security_scheme_id")).id
        data.agentLimit(far)
        jdbc.sql("INSERT INTO project_member SELECT :far, role_id, group_id FROM project_member").param("far", far).update()
        val (first, second, unused) = List(3) { tokens.create(caller(anna), everything.copy(name = "T$it")).token }
        val at = Instant.parse("2026-12-26T08:00:00Z")
        data.tokenUse(project.id, first.id, at)
        data.tokenUse(project.id, second.id, at.plusSeconds(60))
        data.tokenUse(far, unused.id, at)

        fun view() = listOf(first, second).map { t -> listOf(project.id, far).map { access.can(t.actor(), it, VIEW) } }
        assertThat(view()).isEqualTo(listOf(listOf(true, true), listOf(true, true)))
        val usedFirst = UsedToken(first.id, "T0", anna.id, first.createdAt, at, isBlocked = false, isValid = true)
        val usedSecond = UsedToken(second.id, "T1", anna.id, second.createdAt, at.plusSeconds(60), isBlocked = false, isValid = true)
        assertThat(tokens.usedIn(project.id)).containsExactly(usedSecond, usedFirst)

        repeat(2) { tokens.block(bert, project.id, first.id) }
        assertThat(view()).isEqualTo(listOf(listOf(false, true), listOf(true, true)))
        assertThat(access.visibleProjects(first.actor()).map { it.key }).containsExactly("QQ")
        assertThat(tokens.usedIn(project.id)).containsExactly(usedFirst.copy(isBlocked = true), usedSecond)
        repeat(2) { tokens.unblock(bert, project.id, first.id) }
        assertThat(view()).isEqualTo(listOf(listOf(true, true), listOf(true, true)))

        for (id in listOf(unused.id, UUID.randomUUID())) {
            assertThat(failure { tokens.block(bert, project.id, id) }).isEqualTo("token.notFound" to 404)
            assertThat(failure { tokens.unblock(bert, project.id, id) }).isEqualTo("token.notFound" to 404)
        }
        assertThat(tokens.usedIn(UUID.randomUUID())).isEmpty()
    }

    /** Auch die Nutzung in einem Projekt zählt, das der Mensch nicht mehr sieht; welches es war, sagt die Liste nicht. */
    @Test
    fun `the list names the latest use over all projects`() {
        val hidden = data.project("QQ", schemeOf("permission_scheme_id"), schemeOf("security_scheme_id")).id
        val created = tokens.create(caller(anna), everything).token
        val never = tokens.create(caller(anna), everything).token
        val foreign = tokens.create(caller(bert), everything).token
        val at = Instant.parse("2026-12-26T08:00:00Z")
        data.tokenUse(project.id, created.id, at)
        data.tokenUse(hidden, created.id, at.plusSeconds(60))
        data.tokenUse(project.id, foreign.id, at.plusSeconds(120))

        for (viewer in listOf(caller(anna), caller(admin, isAdmin = true))) {
            val listed = tokens.list(viewer, anna.id).associate { it.token.id to it.lastUsedAt }
            assertThat(listed).isEqualTo(mapOf(created.id to at.plusSeconds(60), never.id to null))
        }
        val indexes =
            jdbc
                .sql("SELECT count(*) FROM pg_indexes WHERE tablename = 'project_token_use' AND indexdef LIKE '%(token_id)'")
                .query(Int::class.java)
                .single()
        assertThat(indexes).describedAs("without it the list searches every project for each token").isEqualTo(1)
    }

    @Test
    fun `every list says whether a token is still valid`() {
        val (valid, expired, revoked, both) = List(4) { tokens.create(caller(anna), everything).token.id }
        for (id in listOf(valid, expired, revoked, both)) data.tokenUse(project.id, id)
        expire(expired)
        expire(both)
        for (id in listOf(revoked, both)) tokens.revoke(caller(anna), id)
        val expected = mapOf(valid to true, expired to false, revoked to false, both to false)

        assertThat(tokens.usedIn(project.id).associate { it.tokenId to it.isValid }).isEqualTo(expected)
        for (viewer in listOf(caller(anna), caller(admin, isAdmin = true))) {
            assertThat(tokens.list(viewer, anna.id).associate { it.token.id to it.isValid }).isEqualTo(expected)
        }
        for (id in expected.keys) tokens.block(bert, project.id, id)
        assertThat(tokens.usedIn(project.id).associate { it.tokenId to it.isValid }).isEqualTo(expected)
    }

    /** Sonst verdrängten beendete Tokens einen gültigen aus der Liste, und niemand könnte ihn sperren. */
    @Test
    fun `a project lists valid tokens first, then blocked ones, then by latest use`() {
        val at = Instant.parse("2026-12-26T08:00:00Z")
        val ended = List(101) { data.token(anna.id) }
        ended.forEachIndexed { i, id -> data.tokenUse(project.id, id, at.plusSeconds(i.toLong())) }
        jdbc.sql("UPDATE access_token SET revoked_at = now()").update()
        val (blocked, older, newer) = List(3) { tokens.create(caller(anna), everything).token.id }
        listOf(blocked, older, newer).forEachIndexed { i, id -> data.tokenUse(project.id, id, at.minusSeconds(60L - i)) }
        for (id in listOf(blocked, ended.first())) tokens.block(bert, project.id, id)

        val listed = tokens.usedIn(project.id).map { it.tokenId }

        assertThat(listed).isEqualTo(listOf(blocked, newer, older, ended.first()) + ended.drop(5).reversed())
    }

    private fun schemeOf(column: String) =
        jdbc
            .sql("SELECT $column FROM project WHERE id = :id")
            .param("id", project.id)
            .query(UUID::class.java)
            .single()

    /** Sucht den Klartext in jeder Zeile jeder Tabelle, auch ohne Präfix und als rohe Bytes, dazu im ausführlichsten Protokoll. */
    @Test
    @ExtendWith(OutputCaptureExtension::class)
    fun `the plain text stands in no table, no log and no text form`(output: CapturedOutput) {
        val loud = listOf("org.springframework.jdbc", "org.springframework.transaction", "org.protrack", "org.postgresql")
        val logging = LoggingSystem.get(javaClass.classLoader)
        val created =
            try {
                loud.forEach { logging.setLogLevel(it, LogLevel.TRACE) }
                tokens.create(caller(anna), everything).also {
                    tokens.authenticate(it.secret)
                    tokens.revoke(caller(anna), it.token.id)
                    tokens.authenticate(it.secret)
                    failure { tokens.create(caller(anna), everything.copy(validDays = 0)) }
                }
            } finally {
                loud.forEach { logging.setLogLevel(it, null) }
            }
        val body = created.secret.removePrefix("ptk_")
        val bytes = HexFormat.of().formatHex(Base64.getUrlDecoder().decode(body))

        fun leaks(text: String) = body in text || bytes in text.lowercase()
        assertThat("access_token" in output.all).describedAs("the log shows the statements").isTrue()
        assertThat(leaks(output.all)).describedAs("log").isFalse()
        assertThat(leaks("$created ${created.token} ${listOf(created)}")).describedAs("text form").isFalse()
        val tables =
            jdbc
                .sql("SELECT quote_ident(tablename) FROM pg_tables WHERE schemaname = 'public'")
                .query(String::class.java)
                .list()
        assertThat(tables).contains("access_token")
        for (table in tables) {
            val rows = jdbc.sql("SELECT t::text FROM $table t").query(String::class.java).list()
            assertThat(rows.any { leaks(it.orEmpty()) }).describedAs(table).isFalse()
        }
        assertThat(leaks("x${created.secret}")).isTrue()
    }
}
