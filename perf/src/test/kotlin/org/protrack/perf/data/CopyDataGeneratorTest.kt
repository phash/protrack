package org.protrack.perf.data

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.protrack.common.Actor
import org.protrack.perf.PerfContext
import org.protrack.perf.testsupport.PerfPostgres
import org.protrack.project.PermissionAction
import org.protrack.query.AccessPredicate
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.UUID
import javax.sql.DataSource

@Tag("integration")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class CopyDataGeneratorTest {
    private lateinit var db: DataSource
    private lateinit var jdbc: JdbcClient

    @BeforeAll
    fun generateOnce() {
        db = PerfPostgres.freshDatabase("gen_a")
        CopyDataGenerator().generate(DatasetProfile.CI_SMALL, db)
        jdbc = JdbcClient.create(db)
    }

    private fun count(sql: String): Long = jdbc.sql(sql).query(Long::class.java).single()

    @Test
    fun `row counts match the profile`() {
        val expected =
            mapOf(
                "app_user" to 50L,
                "project" to 5L,
                "security_level" to 15L,
                "project_member" to 15L,
                "work_item" to 11_000L,
                "work_item_workflow" to 11_000L,
                "work_item_schedule" to 11_000L,
                "work_item_agile" to 11_000L,
                "dependency" to 750L,
            )
        assertThat(expected.mapValues { (table, _) -> count("SELECT count(*) FROM $table") }).isEqualTo(expected)
        assertThat(count("SELECT count(*) FROM v_workflow_item_v1 WHERE status_category <> 'done'")).isEqualTo(10_000)
    }

    @Test
    fun `generator rows of roles and schemes are counted by the perf_ prefix, not by the seed data of V0023`() {
        val expected =
            mapOf(
                "role" to 3L,
                "permission_scheme" to 1L,
                "permission_scheme_grant" to 19L,
                "security_scheme" to 1L,
                "security_scheme_level" to 3L,
            )
        val actual =
            expected.mapValues { (table, _) ->
                val perf = "key LIKE 'perf\\_%'"
                val scheme = mapOf("permission_scheme_grant" to "permission_scheme", "security_scheme_level" to "security_scheme")[table]
                val sql =
                    if (scheme == null) {
                        "SELECT count(*) FROM $table WHERE $perf"
                    } else {
                        "SELECT count(*) FROM $table WHERE scheme_id IN (SELECT id FROM $scheme WHERE $perf)"
                    }
                count(sql)
            }
        assertThat(actual).isEqualTo(expected)
        assertThat(count("SELECT count(*) FROM security_scheme_clearance WHERE role_id IN (SELECT id FROM role WHERE key LIKE 'perf\\_%')"))
            .isEqualTo(3L)
    }

    @Test
    fun `items use the seeded types in a fixed distribution`() {
        val perType =
            jdbc
                .sql("SELECT t.key, count(*) AS n FROM work_item w JOIN work_item_type t ON t.id = w.type_id GROUP BY t.key")
                .query { rs, _ -> rs.getString("key") to rs.getLong("n") }
                .list()
                .toMap()
        // feste Werte für den festen Seed (CI_SMALL)
        assertThat(perType).isEqualTo(mapOf("epic" to 552L, "story" to 5_030L, "task" to 5_073L, "milestone" to 345L))
        assertThat(count("SELECT count(*) FROM work_item_type")).isEqualTo(8)
        assertThat(count("SELECT count(*) FROM work_item_type WHERE NOT is_fixed")).isEqualTo(0)
    }

    @Test
    fun `effective rights per group equal the role definition`() {
        val p = jdbc.sql("SELECT id FROM project WHERE key = 'P000'").query(UUID::class.java).single()
        val expected =
            mapOf(
                "p000-viewer" to (setOf("view") to 0),
                "p000-member" to (setOf("view", "create", "edit", "transition", "plan") to 1),
                "p000-lead" to (PermissionAction.entries.map { it.key }.toSet() to 2),
            )
        val rows =
            jdbc
                .sql(
                    """SELECT g.key AS gkey, rg.action, rg.clearance_rank FROM v_project_role_grant_v1 rg
                       JOIN user_group g ON g.id = rg.group_id WHERE rg.project_id = ?""",
                ).param(p)
                .query { rs, _ -> Triple(rs.getString("gkey"), rs.getString("action"), rs.getInt("clearance_rank")) }
                .list()
        val actual =
            rows.groupBy { it.first }.mapValues { (_, r) -> r.map { it.second }.toSet() to r.map { it.third }.toSet().single() }
        assertThat(actual).isEqualTo(expected)
        assertThat(rows).hasSize(expected.values.sumOf { it.first.size })
    }

    @Test
    fun `hot project holds 2000 open items and a network of 500 tasks`() {
        assertThat(count("SELECT count(*) FROM work_item w JOIN project p ON p.id = w.project_id WHERE p.key = 'P000'")).isEqualTo(2_000)
        assertThat(
            count(
                """SELECT count(*) FROM work_item_schedule s JOIN work_item w ON w.id = s.work_item_id
                   JOIN project p ON p.id = w.project_id WHERE p.key = 'P000' AND s.start_at IS NOT NULL""",
            ),
        ).isEqualTo(500)
        assertThat(count("SELECT count(*) FROM dependency d JOIN project p ON p.id = d.project_id WHERE p.key <> 'P000'")).isEqualTo(0)
    }

    @Test
    fun `dependencies point from the smaller to the larger number, so the network has no cycle`() {
        assertThat(
            count(
                """SELECT count(*) FROM dependency d JOIN work_item a ON a.id = d.predecessor_id
                   JOIN work_item b ON b.id = d.successor_id WHERE a.number >= b.number""",
            ),
        ).isEqualTo(0)
    }

    @Test
    fun `number counter continues after the highest number`() {
        assertThat(
            count(
                """SELECT count(*) FROM work_item_number_seq q
                   WHERE q.next_number <> (SELECT max(w.number) + 1 FROM work_item w WHERE w.project_id = q.project_id)""",
            ),
        ).isEqualTo(0)
    }

    @Test
    fun `no child is more restrictive than its parent`() {
        assertThat(
            count(
                """SELECT count(*) FROM work_item c JOIN v_project_security_level_v1 cl ON cl.id = c.security_level_id
                   JOIN work_item p ON p.id = c.parent_id JOIN v_project_security_level_v1 pl ON pl.id = p.security_level_id
                   WHERE cl.rank > pl.rank""",
            ),
        ).isEqualTo(0)
        assertThat(count("SELECT count(*) FROM work_item WHERE parent_id IS NOT NULL")).isGreaterThan(5_000)
    }

    @Test
    fun `migration groups hold exactly 500 open items on version 1`() {
        val perGroup =
            jdbc
                .sql(
                    """SELECT count(*) FROM work_item_workflow ww
                       JOIN workflow_definition_version v ON v.id = ww.definition_version_id
                       JOIN workflow_definition d ON d.id = v.definition_id
                       WHERE d.key LIKE 'perf\_mig\_%' AND v.version = 1
                       GROUP BY d.key ORDER BY d.key""",
                ).query(Long::class.java)
                .list()
        assertThat(perGroup).containsExactly(500L, 500L, 500L, 500L)
    }

    @Test
    fun `same seed produces the same rows`() {
        val other = PerfPostgres.freshDatabase("gen_b")
        CopyDataGenerator().generate(DatasetProfile.CI_SMALL, other)
        val digest = "SELECT md5(string_agg(w::text, ',' ORDER BY w.id)) FROM work_item w"
        assertThat(
            JdbcClient
                .create(other)
                .sql(digest)
                .query(String::class.java)
                .single(),
        ).isEqualTo(jdbc.sql(digest).query(String::class.java).single())
    }

    @Test
    fun `generator refuses a filled database`() {
        assertThatThrownBy { CopyDataGenerator().generate(DatasetProfile.CI_SMALL, db) }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("database is not empty")
    }

    @Test
    fun `access predicate hides rows by clearance`() {
        val hot = jdbc.sql("SELECT id FROM project WHERE key = 'P000'").query(UUID::class.java).single()

        fun visible(login: String): Long {
            val user =
                jdbc
                    .sql("SELECT id FROM app_user WHERE login = ?")
                    .param(login)
                    .query(UUID::class.java)
                    .single()
            val f = AccessPredicate.workItem("w", Actor.human(user))
            return jdbc
                .sql("SELECT count(*) FROM v_workitem_item_v1 w WHERE w.project_id = :p AND ${f.sql}")
                .params(f.params)
                .param("p", hot)
                .query(Long::class.java)
                .single()
        }
        val viewer = visible("user00010")
        val member = visible("user00000")
        val lead = visible("user00011")
        assertThat(lead).isEqualTo(2_000)
        assertThat(viewer).isBetween(1_450L, 1_800L) // rund 82 Prozent: Kinder erben höchstens den Rang des Elternteils
        assertThat(member).isGreaterThan(viewer).isLessThan(lead)
        // feste Werte für den festen Seed (CI_SMALL),
        assertThat(listOf(viewer, member, lead)).isEqualTo(listOf(1_665L, 1_954L, 2_000L))
        assertThat(visible("user00049")).isEqualTo(0)
    }

    @Test
    fun `the open workflow writer sees committed definitions, statuses and work items`() {
        val db = PerfPostgres.freshDatabase("gen_c")
        val seen = mutableMapOf<String, Long>()
        val writer =
            OpenWorkflowWriter { items, dataSource ->
                dataSource.connection.use { c ->
                    // neue Verbindung: sieht nur, was der Generator committet hat
                    for (t in listOf(
                        "workflow_definition",
                        "workflow_definition_version",
                        "workflow_status",
                        "work_item",
                        "work_item_workflow",
                    )) {
                        c.createStatement().use { s ->
                            s.executeQuery("SELECT count(*) FROM $t").use {
                                it.next()
                                seen[t] = it.getLong(1)
                            }
                        }
                    }
                }
                seen["items"] = items.count().toLong()
            }
        CopyDataGenerator(writer).generate(DatasetProfile.CI_SMALL, db)
        assertThat(seen).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "workflow_definition" to 6L, // perf_simple, vier Migrationsgruppen und die Vorgabe aus V0026
                "workflow_definition_version" to 10L,
                "workflow_status" to 27L,
                "work_item" to 11_000L,
                "work_item_workflow" to 1_000L, // nur die geschlossenen
                "items" to 10_000L,
            ),
        )
    }

    @ParameterizedTest
    @ValueSource(strings = ["copy", "runtime"])
    fun `agile status key equals the workflow status key for every item`(writer: String) {
        val deviations =
            """
            SELECT count(*) FROM work_item_agile a
              LEFT JOIN v_workflow_item_v1 wf ON wf.work_item_id = a.work_item_id
             WHERE a.status_key IS DISTINCT FROM wf.status_key
            """.trimIndent()
        if (writer == "copy") {
            assertThat(count(deviations)).isEqualTo(0)
            assertThat(count("SELECT count(*) FROM work_item_agile WHERE status_key IS NOT NULL")).isEqualTo(11_000)
            return
        }
        // Runtime writer: every open ticket starts in the initial status of its model, the agile row follows it.
        PerfContext.start(PerfPostgres.emptyDatabase("gen_runtime"), "protrack.workflow.runtime=b").use { ctx ->
            val runtimeJdbc = JdbcClient.create(ctx.dataSource)
            val models = RegisteredPerfModels(runtimeJdbc, ctx.registry)
            CopyDataGenerator(RuntimeOpenWorkflowWriter(ctx.runtime, models, ctx.tx)).generate(DatasetProfile.CI_SMALL, ctx.dataSource)
            assertThat(runtimeJdbc.sql(deviations).query(Long::class.java).single()).isEqualTo(0)
            assertThat(
                runtimeJdbc.sql("SELECT count(*) FROM work_item_agile WHERE status_key = 'open'").query(Long::class.java).single(),
            ).isEqualTo(10_000)
        }
    }

    @Test
    fun `side rows carry the project of their work item`() {
        for (table in listOf("work_item_workflow", "work_item_agile")) {
            assertThat(
                count("SELECT count(*) FROM $table x JOIN work_item w ON w.id = x.work_item_id WHERE x.project_id = w.project_id"),
            ).describedAs(table).isEqualTo(11_000)
        }
    }
}
