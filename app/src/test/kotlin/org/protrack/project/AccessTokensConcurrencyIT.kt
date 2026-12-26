package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.protrack.common.Actor
import org.protrack.identity.AccountSecured
import org.protrack.identity.AccountStatus
import org.protrack.project.internal.JdbcAccessTokens
import org.protrack.testsupport.whileOpen
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension
import org.springframework.context.ApplicationEvent
import org.springframework.context.ApplicationListener
import org.springframework.context.PayloadApplicationEvent
import org.springframework.context.event.ApplicationEventMulticaster
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.TransactionStatus
import org.springframework.transaction.support.TransactionTemplate
import java.sql.SQLException
import java.util.UUID
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** [whileOpen] schreibt die erste Transaktion erst fest, wenn die zweite nachweislich auf sie wartet. */
@ExtendWith(OutputCaptureExtension::class)
class AccessTokensConcurrencyIT : AccessTokensTestBase() {
    @Autowired lateinit var transactions: PlatformTransactionManager

    @Autowired lateinit var multicaster: ApplicationEventMulticaster

    private val ended = "auth.required" to 401

    private fun <T> whileOpen(
        first: () -> Unit,
        second: () -> T,
    ): T = whileOpen(transactions, jdbc, first, second)

    private fun validTokens() =
        jdbc.sql("SELECT count(*) FROM access_token WHERE revoked_at IS NULL AND expires_at > now()").query(Int::class.java).single()

    private fun <T> elsewhere(block: () -> T): T =
        Executors.newSingleThreadExecutor().use { it.submit(Callable { block() }).get(20, TimeUnit.SECONDS) }

    /** Läuft ab, nachdem die offene Transaktion des Tests begonnen hat. */
    private fun expireNow(tokenId: UUID) =
        jdbc.sql("UPDATE access_token SET expires_at = clock_timestamp() WHERE id = :id").param("id", tokenId).update()

    private fun lock() = accounts.update(anna.id, null, AccountStatus.LOCKED, null)

    @Test
    fun `the last free place goes to one of two`() {
        repeat(49) { data.token(anna.id) }

        val second = whileOpen({ tokens.create(caller(anna), everything) }) { failure { tokens.create(caller(anna), everything) } }

        assertThat(second).isEqualTo("token.limitReached" to 409)
        assertThat(validTokens()).isEqualTo(50)
    }

    @Test
    fun `many at once never exceed the limit`() {
        repeat(45) { data.token(anna.id) }
        val start = CountDownLatch(1)

        val results =
            Executors.newFixedThreadPool(8).use { pool ->
                val calls =
                    List(12) {
                        pool.submit(
                            Callable {
                                start.await()
                                failure { tokens.create(caller(anna), everything) }
                            },
                        )
                    }
                start.countDown()
                calls.map { it.get(60, TimeUnit.SECONDS) }
            }

        assertThat(results.count { it == null }).isEqualTo(5)
        assertThat(results.filterNotNull()).hasSize(7).containsOnly("token.limitReached" to 409)
        assertThat(validTokens()).isEqualTo(50)
    }

    @Test
    fun `a token does not survive a lock of the account at the same moment`() {
        whileOpen({ tokens.create(caller(anna), everything) }) { lock() }
        assertThat(tokenCount()).isEqualTo(1)
        assertThat(validTokens()).isZero()

        accounts.update(anna.id, null, AccountStatus.ACTIVE, null)
        val refused = whileOpen({ lock() }) { failure { tokens.create(caller(anna), everything) } }
        assertThat(refused).isEqualTo(ended)
        assertThat(validTokens()).isZero()
    }

    /** Nach dem Link ist das Konto weiter `ACTIVE`; der wartende Aufruf stammt aber noch aus einer Sitzung von vorher. */
    @Test
    fun `a token does not survive a redeemed link at the same moment`() {
        val link = links.issue(anna.id, null)
        whileOpen({ tokens.create(caller(anna), everything) }) { links.redeem(link.token, "correct horse battery") }
        assertThat(tokenCount()).isEqualTo(1)
        assertThat(validTokens()).isZero()

        val next = links.issue(anna.id, null)
        val refused =
            whileOpen({ links.redeem(next.token, "correct horse battery 2") }) { failure { tokens.create(caller(anna), everything) } }
        assertThat(refused).isEqualTo(ended)
        assertThat(validTokens()).isZero()
        assertThat(failure { tokens.create(caller(anna), everything) }).isNull()
    }

    /** Ein Trigger zählt die Schreibungen; am Ergebnis sähe man eine zweite nicht. Wer zu lange auf die Zeile wartet, darf aufgeben. */
    @Test
    fun `many uses at once are one write a minute`() {
        val agent = Actor.agent(anna.id, data.token(anna.id))

        fun writes() = jdbc.sql("SELECT count(*) FROM test_use_write").query(Int::class.java).single()

        fun useAtOnce() {
            val start = CountDownLatch(1)
            Executors.newFixedThreadPool(8).use { pool ->
                val calls = List(16) { pool.submit { start.await().also { runCatching { tokens.recordUse(agent, setOf(project.id)) } } } }
                start.countDown()
                calls.forEach { it.get(60, TimeUnit.SECONDS) }
            }
        }
        jdbc.sql("CREATE TABLE test_use_write (at timestamptz)").update()
        jdbc
            .sql(
                """
                CREATE FUNCTION test_use_write() RETURNS trigger LANGUAGE plpgsql AS
                'BEGIN INSERT INTO test_use_write VALUES (now()); PERFORM pg_sleep(0.05); RETURN NULL; END'
                """.trimIndent(),
            ).update()
        try {
            jdbc
                .sql(
                    """
                    CREATE TRIGGER test_use_write AFTER INSERT OR UPDATE ON project_token_use
                    FOR EACH ROW EXECUTE FUNCTION test_use_write()
                    """.trimIndent(),
                ).update()
            useAtOnce()
            assertThat(writes()).isEqualTo(1)

            jdbc.sql("ALTER TABLE project_token_use DISABLE TRIGGER test_use_write").update()
            jdbc.sql("UPDATE project_token_use SET last_used_at = now() - interval '61 seconds'").update()
            jdbc.sql("ALTER TABLE project_token_use ENABLE TRIGGER test_use_write").update()
            useAtOnce()
            assertThat(writes()).isEqualTo(2)
        } finally {
            jdbc.sql("DROP FUNCTION test_use_write() CASCADE").update()
            jdbc.sql("DROP TABLE test_use_write").update()
        }
    }

    /** Beide schreiben dieselben Projekte, nur anders herum genannt; in verschiedener Reihenfolge sperrten sie sich gegenseitig. */
    @Test
    fun `uses of the same projects at once do not block each other`() {
        val agent = Actor.agent(anna.id, data.token(anna.id))
        val all = manyProjects(60)
        Executors.newFixedThreadPool(2).use { pool ->
            repeat(20) {
                jdbc.sql("DELETE FROM project_token_use").update()
                val start = CountDownLatch(1)
                val calls =
                    listOf(all, all.reversed()).map { ids ->
                        pool.submit(Callable { start.await().also { tokens.recordUse(agent, ids.toCollection(linkedSetOf())) } })
                    }
                start.countDown()
                calls.forEach { it.get(20, TimeUnit.SECONDS) }
                assertThat(jdbc.sql("SELECT count(*) FROM project_token_use").query(Int::class.java).single()).isEqualTo(all.size)
            }
        }
    }

    /** Die Reihenfolge steht in der Anweisung und hängt nicht daran, wie die Tabelle der Projekte gerade gelesen wird. */
    @Test
    fun `uses are written in the order of the projects`() {
        val all = manyProjects(5)
        // Die neue Fassung einer Zeile steht hinter allen anderen.
        jdbc.sql("UPDATE project SET name = name WHERE id = (SELECT min(id::text)::uuid FROM project)").update()
        tokens.recordUse(Actor.agent(anna.id, data.token(anna.id)), all.toSet())
        assertThat(jdbc.sql("SELECT project_id FROM project_token_use ORDER BY ctid").query(UUID::class.java).list())
            .containsExactlyElementsOf(all.sortedBy { "$it" })
    }

    private fun manyProjects(count: Int): List<UUID> {
        val scheme = jdbc.sql("SELECT permission_scheme_id FROM project").query(UUID::class.java).single()
        val security = jdbc.sql("SELECT security_scheme_id FROM project").query(UUID::class.java).single()
        return List(count) { data.project("U$it", scheme, security).id } + project.id
    }

    private fun usedProjects() = jdbc.sql("SELECT project_id FROM project_token_use").query(UUID::class.java).list()

    /** Ein Schemawechsel hält Projektzeilen `FOR UPDATE`. Auch viele davon kosten zusammen nur einmal die Wartezeit. */
    @Test
    fun `locked projects do not take the uses in the others with them`() {
        val agent = Actor.agent(anna.id, data.token(anna.id))
        val all = manyProjects(60)
        val locked = all.filterIndexed { i, _ -> i % 2 == 0 }.toSet()
        TransactionTemplate(transactions).execute {
            jdbc
                .sql("SELECT id FROM project WHERE id IN (:ids) FOR UPDATE")
                .param("ids", locked)
                .query(UUID::class.java)
                .list()
            val start = System.nanoTime()
            assertThat(elsewhere { tokens.recordUse(agent, all.toSet()) }).isEqualTo(locked)
            assertThat(System.nanoTime() - start).isLessThan(TimeUnit.SECONDS.toNanos(2))
            assertThat(usedProjects()).containsExactlyInAnyOrderElementsOf(all - locked)
        }
        assertThat(tokens.recordUse(agent, all.toSet())).isEmpty()
        assertThat(usedProjects()).containsExactlyInAnyOrderElementsOf(all)
    }

    /** Ein gewöhnlicher Schemawechsel dauert Millisekunden; dafür soll keine Nutzung ausfallen. */
    @Test
    fun `a short lock delays the use only`() {
        val agent = Actor.agent(anna.id, data.token(anna.id))
        Executors.newSingleThreadExecutor().use { pool ->
            val call =
                TransactionTemplate(transactions).execute {
                    jdbc.sql("SELECT id FROM project FOR UPDATE").query(UUID::class.java).list()
                    pool.submit(Callable { tokens.recordUse(agent, setOf(project.id)) }).also { Thread.sleep(50) }
                }!!
            assertThat(call.get(20, TimeUnit.SECONDS)).isEmpty()
        }
        assertThat(usedProjects()).containsExactly(project.id)
    }

    /** Die Frist gilt je Aufruf. Risse er sie, fehlte die Nutzung überall. */
    @Test
    fun `a thousand projects are recorded in one call`() {
        val agent = Actor.agent(anna.id, data.token(anna.id))
        val all = manyProjects(999).toSet()
        assertThat(tokens.recordUse(agent, all)).isEmpty()
        assertThat(usedProjects()).hasSize(1_000)
    }

    /** 55P03 heißt: Es gab beim Warten auf die Sperre auf, nicht erst an der Frist der Transaktion (57014). */
    @Test
    fun `recording a use gives up soon while the table is locked`() {
        val agent = Actor.agent(anna.id, data.token(anna.id))
        val state =
            TransactionTemplate(transactions).execute {
                jdbc.sql("LOCK TABLE project_token_use IN ACCESS EXCLUSIVE MODE").update()
                val error = elsewhere { runCatching { tokens.recordUse(agent, setOf(project.id)) } }.exceptionOrNull()
                generateSequence(error) { it.cause }.filterIsInstance<SQLException>().firstOrNull()?.sqlState
            }
        assertThat(state).isEqualTo("55P03")
    }

    /** Was der erste Versuch ausließ, meldet der Aufrufer ohne Grund; den Fehler eines späteren nennt nur das Protokoll. */
    @Test
    fun `a failing further attempt is logged with the token`(output: CapturedOutput) {
        val agent = Actor.agent(anna.id, data.token(anna.id))
        val begun = AtomicInteger()
        val failing =
            object : PlatformTransactionManager by transactions {
                override fun getTransaction(definition: TransactionDefinition?): TransactionStatus =
                    if (begun.incrementAndGet() == 2) error("second attempt broken") else transactions.getTransaction(definition)
            }
        TransactionTemplate(transactions).execute {
            jdbc.sql("SELECT id FROM project FOR UPDATE").query(UUID::class.java).list()
            val left = elsewhere { JdbcAccessTokens(jdbc, accounts, access, failing).recordUse(agent, setOf(project.id)) }
            assertThat(left).containsExactly(project.id)
        }
        assertThat(output.all.lines().filter { "WARN" in it && "${agent.tokenId}" in it }).hasSize(1)
        assertThat(output.all).contains("second attempt broken")
    }

    @Test
    fun `if the lock fails, the tokens stay`() {
        val token = tokens.create(caller(anna), everything).token
        TransactionTemplate(transactions).execute {
            lock()
            assertThat(token.canView()).isFalse()
            it.setRollbackOnly()
        }
        assertThat(token.canView()).isTrue()
    }

    /** Review Focus 2: Die nächste Rechteprüfung desselben Aufrufs sieht Widerruf, Projektsperre, Ablauf, Grenze und verlorenes Recht. */
    @Test
    fun `a running call loses its rights at the next check`() {
        val endings =
            mapOf<String, (AccessToken) -> Unit>(
                "revoked" to { tokens.revoke(caller(anna), it.id) },
                "blocked" to { tokens.block(bert, project.id, it.id) },
                "expired" to { expireNow(it.id) },
                "limit" to { data.agentLimit(project.id, AgentLimitMode.OFF) },
                "membership" to { jdbc.sql("DELETE FROM group_member").update() },
            )
        for ((name, end) in endings) {
            val token = tokens.create(caller(anna), everything).token
            data.tokenUse(project.id, token.id)
            val seen =
                TransactionTemplate(transactions).execute {
                    val before = token.canView()
                    elsewhere { end(token) }
                    before to token.canView()
                }
            assertThat(seen).describedAs(name).isEqualTo(true to false)
            data.agentLimit(project.id)
        }
    }

    /** Auch außerhalb der View zählt die Uhr und nicht der Beginn der Transaktion. */
    @Test
    fun `an expired token ends inside a running transaction everywhere`() {
        val created = tokens.create(caller(anna), everything)
        repeat(49) { data.token(anna.id) }
        TransactionTemplate(transactions).execute {
            assertThat(tokens.authenticate(created.secret) != null).isTrue()
            elsewhere { expireNow(created.token.id) }
            assertThat(tokens.authenticate(created.secret) != null).isFalse()
            val last = tokens.list(caller(anna), anna.id).last()
            assertThat(last.token.id).isEqualTo(created.token.id)
            assertThat(failure { tokens.create(caller(anna), everything) }).isNull()
        }
    }

    /** Spec S1-7 4.1: Eine Sitzung von vor der Änderung legt keinen Token mehr an, auch wenn sie noch nicht gelöscht ist. */
    @Test
    fun `an older session creates no token after the credentials changed`() {
        val changes =
            mapOf(
                "redeemed link" to { links.redeem(links.issue(anna.id, null).token, PASSWORD) },
                "own password change" to { accounts.changePassword(anna.id, PASSWORD, PASSWORD) },
                "lock and unlock" to {
                    lock()
                    accounts.update(anna.id, null, AccountStatus.ACTIVE, null)
                },
            )
        for ((name, change) in changes) {
            val session = caller(anna)
            change()
            assertThat(failure { tokens.create(session, everything) }).describedAs(name).isEqualTo(ended)
            assertThat(tokenCount()).describedAs(name).isZero()
        }
        accounts.update(anna.id, "Anna", null, null)
        val before = caller(anna)
        accounts.update(anna.id, "Anna B.", null, true)
        assertThat(failure { tokens.create(before, everything) }).isNull()
    }

    @Test
    fun `the version of an own password change is the one of that change`() {
        val version = accounts.changePassword(anna.id, PASSWORD, PASSWORD)
        assertThat(failure { tokens.create(CurrentActor.Caller(anna, false, version), everything) }).isNull()
        lock()
        accounts.update(anna.id, null, AccountStatus.ACTIVE, null)
        assertThat(failure { tokens.create(CurrentActor.Caller(anna, false, version), everything) }).isEqualTo(ended)
    }

    @Test
    fun `a session without a version creates no token but still lists and revokes`() {
        val token = tokens.create(caller(anna), everything).token
        val old = CurrentActor.Caller(anna, isAdmin = false)
        assertThat(failure { tokens.create(old, everything) }).isEqualTo("token.loginOutdated" to 409)
        assertThat(tokens.list(old, anna.id).map { it.token }).containsExactly(token)
        tokens.revoke(old, token.id)
        assertThat(token.canView()).isFalse()

        // Wer sich nicht anmelden kann, bekommt den Rat nicht.
        lock()
        assertThat(failure { tokens.create(old, everything) }).isEqualTo(ended)
    }

    /** Sperre und Einlösen treffen sich in echter Zeit, zu verschiedenen Zeitpunkten der bcrypt-Rechnung. */
    @Test
    fun `a lock beside a redeemed link always wins`() {
        for (delay in listOf(0L, 5, 15, 30, 60, 90)) {
            tokens.create(caller(anna), everything)
            val link = links.issue(anna.id, null)
            val redeemed =
                Executors.newSingleThreadExecutor().use { pool ->
                    val redeeming = pool.submit(Callable { failure { links.redeem(link.token, "correct horse battery") } })
                    Thread.sleep(delay)
                    lock()
                    redeeming.get(20, TimeUnit.SECONDS)
                }
            assertThat(redeemed).describedAs("$delay ms").isIn(null, "link.invalid" to 410)
            assertThat(accounts.find(anna.id)!!.status).describedAs("$delay ms").isEqualTo(AccountStatus.LOCKED)
            assertThat(validTokens()).describedAs("$delay ms").isZero()
            accounts.update(anna.id, null, AccountStatus.ACTIVE, null)
        }
    }

    @Test
    fun `lock and link wait for each other, whoever comes first`() {
        val link = links.issue(anna.id, null)
        whileOpen({ links.redeem(link.token, "correct horse battery") }) { lock() }
        assertThat(accounts.find(anna.id)!!.status).isEqualTo(AccountStatus.LOCKED)

        accounts.update(anna.id, null, AccountStatus.ACTIVE, null)
        val next = links.issue(anna.id, null)
        val refused = whileOpen({ lock() }) { failure { links.redeem(next.token, "correct horse battery 2") } }
        assertThat(refused).isEqualTo("link.invalid" to 410)
        assertThat(accounts.find(anna.id)!!.status).isEqualTo(AccountStatus.LOCKED)
    }

    /** Scheitert ein Zuhörer von `AccountSecured`, bleibt alles, wie es war: Konto, Passwort, Link und Tokens. */
    @Test
    fun `a failing listener rolls back the lock and the redeemed link`() {
        val token = tokens.create(caller(anna), everything).token
        val link = links.issue(anna.id, null)
        val before = accounts.credentials(anna.id)!!
        val failing =
            ApplicationListener<ApplicationEvent> { event ->
                if ((event as? PayloadApplicationEvent<*>)?.payload is AccountSecured) error("listener failed")
            }
        multicaster.addApplicationListener(failing)
        try {
            assertThatThrownBy { lock() }.hasMessage("listener failed")
            assertThatThrownBy { links.redeem(link.token, "correct horse battery") }.hasMessage("listener failed")
        } finally {
            multicaster.removeApplicationListener(failing)
        }
        val after = accounts.credentials(anna.id)!!
        assertThat(after.status).isEqualTo(AccountStatus.ACTIVE)
        assertThat(after.passwordHash).isEqualTo(before.passwordHash)
        assertThat(after.version).isEqualTo(before.version)
        assertThat(token.canView()).isTrue()
        assertThat(links.inspect(link.token).login).isEqualTo("anna")
    }
}
