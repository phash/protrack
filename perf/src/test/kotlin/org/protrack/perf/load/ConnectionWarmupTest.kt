package org.protrack.perf.load

import com.zaxxer.hikari.HikariDataSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.protrack.perf.data.CopyDataGenerator
import org.protrack.perf.data.DatasetProfile
import org.protrack.perf.testsupport.PerfPostgres
import java.sql.Connection

/**
 * Decision E-G3-9 (2026-12-11): before the measuring window every connection of the pool runs every reading query of the mix ten
 * times, so that the measurement sees the settled plan choice of PostgreSQL and not the first custom plans of a fresh connection.
 */
@Tag("integration")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ConnectionWarmupTest {
    private lateinit var pool: HikariDataSource
    private lateinit var workload: Workload

    @BeforeAll
    fun setUp() {
        val access = PerfPostgres.access("warmup")
        CopyDataGenerator().generate(DatasetProfile.CI_SMALL, access.dataSource)
        pool =
            HikariDataSource().apply {
                jdbcUrl = access.url
                username = access.user
                password = access.password
                maximumPoolSize = POOL
                minimumIdle = POOL
            }
        workload = Workload(pool, LoadProfile("T", 4, 0.8, 10, 1, 1, LoadProfile.BASELINE_MIX), 1)
    }

    @AfterAll
    fun tearDown() {
        if (::pool.isInitialized) pool.close()
    }

    /** Server-side prepared statements of one session with their plan counters (PostgreSQL 14 and later). */
    private fun prepared(c: Connection): List<Triple<String, Long, Long>> =
        c.createStatement().use { s ->
            s.executeQuery("SELECT statement, generic_plans, custom_plans FROM pg_prepared_statements").use { r ->
                buildList { while (r.next()) add(Triple(r.getString(1), r.getLong(2), r.getLong(3))) }
            }
        }

    /** Holds every connection of the pool at once, so that each one is inspected exactly once. */
    private fun <T> eachConnection(block: (Connection) -> T): List<T> {
        val held = List(POOL) { pool.connection }
        try {
            return held.map(block)
        } finally {
            held.forEach { it.close() }
        }
    }

    @Test
    fun `every connection is past the trial plans for every reading query after the warm-up`() {
        ConnectionWarmup(pool, POOL, workload).run()

        eachConnection { c ->
            val statements = prepared(c)
            READING_QUERIES.forEach { (name, matches) ->
                val matching = statements.filter { matches(it.first) }
                assertThat(matching).describedAs("connection ${c.hashCode()}, $name: prepared statement").hasSize(1)
                // Past the five custom plans of the trial phase PostgreSQL has chosen its plan for good: generic, or custom when the
                // generic one is estimated more expensive (the first list page stays custom on this dataset).
                val (_, generic, custom) = matching.single()
                assertThat(generic + custom).describedAs("connection ${c.hashCode()}, $name: server-side executions").isGreaterThan(5)
            }
        }
    }

    /** Row counts, sums of revisions, ranks and statuses of the tables that writing operations change. */
    private fun snapshot(): String =
        pool.connection.use { c ->
            c.createStatement().use { s ->
                s.executeQuery(COUNTS).use { r ->
                    r.next()
                    r.getString(1)
                }
            }
        }

    @Test
    fun `the warm-up writes nothing`() {
        val before = snapshot()
        ConnectionWarmup(pool, POOL, workload).run()
        assertThat(snapshot()).isEqualTo(before)
    }

    private companion object {
        const val POOL = 3

        /**
         * Recognises each reading statement of the mix (KernelOperations and JdbcWorkItemQueries) in pg_prepared_statements. board.load
         * is left out: it runs without a server-side prepared statement (plan E-1a, task 57).
         */
        val READING_QUERIES: List<Pair<String, (String) -> Boolean>> =
            listOf(
                "workitem.get" to { sql -> "WHERE w.id = " in sql },
                "workitem.list first page" to { sql -> "ORDER BY w.number, w.id" in sql && "(w.number, w.id) >" !in sql },
                "workitem.list keyset" to { sql -> "(w.number, w.id) >" in sql },
                "workitem.count" to { sql -> sql.trimStart().startsWith("SELECT count(*)") && "v_workitem_item_v1 w" in sql },
                "gantt.load plan" to { sql -> "s.start_at IS NOT NULL" in sql },
                "gantt.load dependencies" to { sql -> "v_planning_dependency_v1" in sql },
            )

        const val COUNTS =
            "SELECT concat_ws('/', " +
                "(SELECT count(*) || ':' || sum(revision) FROM work_item), " +
                "(SELECT count(*) || ':' || sum(revision) || ':' || md5(string_agg(rank, ',' ORDER BY work_item_id)) " +
                "FROM work_item_agile), " +
                "(SELECT count(*) || ':' || sum(revision) || ':' || md5(string_agg(status_id::text, ',' ORDER BY work_item_id)) " +
                "FROM work_item_workflow))"
    }
}
