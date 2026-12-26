package org.protrack.perf.load

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.protrack.common.Actor
import org.protrack.perf.data.CopyDataGenerator
import org.protrack.perf.data.DatasetProfile
import org.protrack.perf.testsupport.PerfPostgres
import org.protrack.query.AccessPredicate
import org.protrack.query.internal.JdbcWorkItemQueries
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DataSourceTransactionManager
import org.springframework.jdbc.datasource.SingleConnectionDataSource
import org.springframework.transaction.support.TransactionTemplate
import java.util.SplittableRandom
import java.util.UUID
import javax.sql.DataSource

@Tag("integration")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class KernelOperationsTest {
    private lateinit var ds: DataSource
    private lateinit var jdbc: JdbcClient
    private lateinit var workload: Workload
    private lateinit var ops: KernelOperations

    // setUp: ds, jdbc, workload = Workload(ds, LoadProfile("T", 4, 0.8, 10, 1, 1, LoadProfile.BASELINE_MIX), 1), ops = KernelOperations(...)
    @BeforeAll
    fun setUp() {
        ds = PerfPostgres.freshDatabase("ops")
        CopyDataGenerator().generate(DatasetProfile.CI_SMALL, ds)
        jdbc = JdbcClient.create(ds)
        workload = Workload(ds, LoadProfile("T", 4, 0.8, 10, 1, 1, LoadProfile.BASELINE_MIX), 1)
        // JdbcWorkItemQueries from task 10 needs only a JdbcClient, so the test uses the real class.
        ops = KernelOperations(JdbcTemplate(ds), JdbcWorkItemQueries(jdbc), TransactionTemplate(DataSourceTransactionManager(ds)), workload)
    }

    /** Benutzer mit hotProjectId. */
    private fun userByLogin(login: String): VirtualUser {
        val id =
            jdbc
                .sql("SELECT id FROM app_user WHERE login = ?")
                .param(login)
                .query(UUID::class.java)
                .single()
        return VirtualUser(0, id, workload.hotProjectId, SplittableRandom(1))
    }

    /** Ein Arbeitspaket des heißen Projekts mit dieser Sichtbarkeitsstufe. */
    private fun itemWithRank(rank: Int): UUID =
        jdbc
            .sql(
                """SELECT w.id FROM work_item w JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id
                   WHERE w.project_id = ? AND sl.rank = ? ORDER BY w.number LIMIT 1""",
            ).params(workload.hotProjectId, rank)
            .query(UUID::class.java)
            .single()

    private fun revision(
        table: String,
        keyColumn: String,
        id: UUID,
    ): Long =
        jdbc
            .sql("SELECT revision FROM $table WHERE $keyColumn = ?")
            .param(id)
            .query(Long::class.java)
            .single()

    // Unabhängige Zählung direkt auf den Tabellen: Arbeitspakete des heißen Projekts bis zu einem Rang der Sichtbarkeitsstufe.
    private fun hotCount(
        maxRank: Int,
        extra: String = "",
    ): Long =
        jdbc
            .sql(
                """SELECT count(*) FROM work_item w
        JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id JOIN work_item_workflow ww ON ww.work_item_id = w.id
        JOIN workflow_status s ON s.id = ww.status_id JOIN work_item_schedule p ON p.work_item_id = w.id
        WHERE w.project_id = ? AND sl.rank <= ? $extra""",
            ).params(workload.hotProjectId, maxRank)
            .query(Long::class.java)
            .single()

    private fun securityRank(id: Any?): Int =
        jdbc
            .sql("SELECT sl.rank FROM work_item w JOIN v_project_security_level_v1 sl ON sl.id = w.security_level_id WHERE w.id = ?")
            .param(id)
            .query(Int::class.java)
            .single()

    @Test
    fun `get applies the access predicate`() {
        val member = userByLogin("user00000") // clearance 1
        assertThat(ops.get(member, itemWithRank(0))).isNotNull()
        assertThat(ops.get(member, itemWithRank(2))).isNull()
        assertThat(ops.get(userByLogin("user00049"), itemWithRank(0))).isNull() // keine Gruppe
    }

    @Test
    fun `list returns a page of 50 in number order and nothing for a user without group`() {
        val page = ops.list(userByLogin("user00000"))
        assertThat(page.rows).hasSize(50)
        assertThat(page.rows.map { it.number }).isSorted()
        assertThat(page.rows).allMatch { it.projectId == workload.hotProjectId && securityRank(it.id) <= 1 }
        assertThat(ops.list(userByLogin("user00049")).rows).isEmpty()
    }

    @Test
    fun `count equals the visible open items and is zero for a user without group`() {
        assertThat(ops.count(userByLogin("user00000"))).isEqualTo(hotCount(1, "AND s.category = 'open'")).isGreaterThan(0)
        assertThat(ops.count(userByLogin("user00000"))).isLessThan(hotCount(2, "AND s.category = 'open'")) // Rang 2 bleibt verborgen
        assertThat(ops.count(userByLogin("user00049"))).isEqualTo(0)
    }

    @Test
    fun `board holds at most 500 visible rows that are not done, ordered by status and rank`() {
        val rows = ops.boardLoad(userByLogin("user00000"))
        assertThat(rows).hasSize(minOf(500L, hotCount(1, "AND s.category <> 'done'")).toInt())
        assertThat(rows.map { it["status_key"] }).doesNotContain("done")
        assertThat(rows).allMatch { securityRank(it["id"]) <= 1 }
        assertThat(rows.map { "${it["status_key"]}|${it["rank"]}" }).isSorted()
        assertThat(ops.boardLoad(userByLogin("user00049"))).isEmpty()
    }

    @Test
    fun `board load leaves no prepared statement on the connection`() {
        val user = userByLogin("user00000")
        ds.connection.use { connection ->
            val single = SingleConnectionDataSource(connection, true)
            val onOne = JdbcClient.create(single)
            val sameConnection =
                KernelOperations(
                    JdbcTemplate(single),
                    JdbcWorkItemQueries(onOne),
                    TransactionTemplate(DataSourceTransactionManager(single)),
                    workload,
                )
            repeat(10) {
                sameConnection.boardLoad(user)
                sameConnection.count(user)
            }
            val prepared =
                onOne
                    .sql("SELECT statement FROM pg_prepared_statements")
                    .query(String::class.java)
                    .list()
                    .filterNotNull()
            assertThat(prepared).describedAs("board.load").noneMatch { "LIMIT 500" in it }
            assertThat(prepared).describedAs("workitem.count").filteredOn { it.trimStart().startsWith("SELECT count(*)") }.hasSize(1)
        }
    }

    @Test
    fun `gantt returns only visible plan rows with a start and only dependencies between them`() {
        val (plan, deps) = ops.ganttLoad(userByLogin("user00000"))
        assertThat(plan).hasSize(hotCount(1, "AND p.start_at IS NOT NULL").toInt()).isNotEmpty()
        assertThat(plan).allMatch { it["start_at"] != null }
        val visible = plan.map { it["work_item_id"] }.toSet()
        assertThat(deps).isNotEmpty().allMatch { it["predecessor_id"] in visible && it["successor_id"] in visible }
        assertThat(deps.size).isLessThan(DatasetProfile.CI_SMALL.hotProjectDependencies) // Abhängigkeiten an Rang 2 fehlen
        val nobody = ops.ganttLoad(userByLogin("user00049"))
        assertThat(nobody.first).isEmpty()
        assertThat(nobody.second).isEmpty()
    }

    @Test
    fun `gantt plan rows come from the partial index of scheduled rows, not from a scan of all plan rows`() {
        val user = userByLogin("user00000")
        val acc = AccessPredicate.workItem("w", Actor.human(user.userId))
        // statement of KernelOperations.ganttLoad (plan rows); arch-1m: perf/results/2026-12-07/logs/explain-variants.txt
        val plan =
            jdbc
                .sql(
                    """
                    EXPLAIN SELECT s.*
                      FROM v_planning_schedule_v1 s
                      JOIN v_workitem_item_v1 w ON w.id = s.work_item_id
                     WHERE w.project_id = :hot AND s.start_at IS NOT NULL AND ${acc.sql}
                    """.trimIndent(),
                ).params(acc.params)
                .param("hot", workload.hotProjectId)
                .query(String::class.java)
                .list()
                .joinToString("\n")
        assertThat(plan).contains("work_item_schedule_scheduled_idx").doesNotContain("Seq Scan on work_item_schedule")
    }

    @Test
    fun `every operation of the mix runs once without error`() {
        val user = workload.users.first()
        val all = ops.all()
        all.forEach {
            it.prepare(user)
            it.run(user)
        }
        assertThat(all.map { it.name }).containsExactlyInAnyOrderElementsOf(LoadProfile.BASELINE_MIX.keys)
    }

    @Test
    fun `get returns all four parts`() {
        val row = ops.get(userByLogin("user00011"), itemWithRank(2))
        assertThat(row).isNotNull()
        assertThat(row!!.keys).contains("title", "status_key", "workflow_revision", "schedule_revision", "rank", "agile_revision")
    }

    @Test
    fun `create takes the next number and writes four rows`() {
        val user = workload.users.first()

        fun nextNumber() =
            jdbc
                .sql(
                    "SELECT next_number FROM work_item_number_seq WHERE project_id = ?",
                ).param(user.projectId)
                .query(Long::class.java)
                .single()
        val before = nextNumber()
        val id = ops.create(user)
        assertThat(
            jdbc
                .sql("SELECT number FROM work_item WHERE id = ?")
                .param(id)
                .query(Long::class.java)
                .single(),
        ).isEqualTo(before)
        assertThat(nextNumber()).isEqualTo(before + 1)
        assertThat(revision("work_item_workflow", "work_item_id", id)).isEqualTo(1)
        assertThat(revision("work_item_schedule", "work_item_id", id)).isEqualTo(1)
        assertThat(revision("work_item_agile", "work_item_id", id)).isEqualTo(1)
    }

    @Test
    fun `create writes the project and the open status key into the agile row`() {
        val user = workload.users.first()

        fun row(
            sql: String,
            id: UUID,
        ): Map<String, Any?> =
            jdbc
                .sql(sql)
                .param(id)
                .query()
                .singleRow()
        val agile = "SELECT project_id, status_key FROM work_item_agile WHERE work_item_id = ?"
        val withWorkflow = ops.create(user)
        assertThat(row("SELECT project_id FROM work_item_workflow WHERE work_item_id = ?", withWorkflow))
            .isEqualTo(mapOf("project_id" to user.projectId))
        assertThat(row(agile, withWorkflow)).isEqualTo(mapOf("project_id" to user.projectId, "status_key" to "open"))
        val withoutWorkflow = ops.create(user, withWorkflowRow = false)
        assertThat(row(agile, withoutWorkflow)).isEqualTo(mapOf("project_id" to user.projectId, "status_key" to null))
    }

    @Test
    fun `update title with a stale revision changes nothing`() {
        val id = itemWithRank(1)
        val rev = revision("work_item", "id", id)
        assertThat(ops.updateTitle(id, "new", rev)).isTrue()
        assertThat(ops.updateTitle(id, "newer", rev)).isFalse()
        assertThat(
            jdbc
                .sql("SELECT title FROM work_item WHERE id = ?")
                .param(id)
                .query(String::class.java)
                .single(),
        ).isEqualTo("new")
        assertThat(revision("work_item", "id", id)).isEqualTo(rev + 1)
    }

    @Test
    fun `rerank touches only the agile revision`() {
        val id = itemWithRank(0)
        val agile = revision("work_item_agile", "work_item_id", id)
        val item = revision("work_item", "id", id)
        assertThat(ops.rerank(id, "zzzz", agile)).isTrue()
        assertThat(ops.rerank(id, "zzzy", agile)).isFalse()
        assertThat(revision("work_item_agile", "work_item_id", id)).isEqualTo(agile + 1)
        assertThat(revision("work_item", "id", id)).isEqualTo(item)
        assertThat(revision("work_item_schedule", "work_item_id", id)).isEqualTo(1) // keine Operation der Mischung schreibt eine Planzeile
    }

    @Test
    fun `workload leaves out the migration groups and keeps users inside their project`() {
        val user = workload.users.last()
        val picked = List(2_000) { workload.randomItem(user) }.toSet()
        val migrating =
            jdbc
                .sql(
                    """SELECT ww.work_item_id FROM work_item_workflow ww
                       JOIN workflow_definition_version v ON v.id = ww.definition_version_id
                       JOIN workflow_definition d ON d.id = v.definition_id WHERE d.key LIKE 'perf\_mig\_%'""",
                ).query(UUID::class.java)
                .set()
        assertThat(picked).isNotEmpty().doesNotContainAnyElementsOf(migrating)
        assertThat(workload.users.count { it.projectId == workload.hotProjectId }).isEqualTo(3) // 80 Prozent, abgerundet
    }

    @Test
    fun `each virtual user draws from its own stream, not from the stream of its operation picker`() {
        val fresh = Workload(ds, LoadProfile("T", 4, 0.8, 10, 1, 1, LoadProfile.BASELINE_MIX), 1)
        fresh.users.forEach { user ->
            val picker = SplittableRandom(1L + user.index) // stream of OperationPicker(mix, seed + index) in LoadDriver
            assertThat(List(20) { user.random.nextLong() })
                .describedAs("user ${user.index}")
                .isNotEqualTo(List(20) { picker.nextLong() })
        }
    }

    @Test
    fun `gauges report an idle engine`() {
        val gauges = DbGauges.read(jdbc)
        assertThat(gauges.map { it.name })
            .containsExactlyInAnyOrder("engine.tables.rows", "engine.tables.bytes", "engine.tables.dead_tuple_ratio", "db.total.bytes")
        assertThat(gauges.single { it.name == "engine.tables.rows" }.unit).isEqualTo("rows")
        assertThat(gauges.single { it.name == "engine.tables.dead_tuple_ratio" }.unit).isEqualTo("ratio")
        assertThat(gauges.single { it.name == "db.total.bytes" }.value).isGreaterThan(1_000_000.0)
    }
}
