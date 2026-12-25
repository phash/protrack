package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.protrack.testsupport.FreshDatabase
import org.protrack.testsupport.TestData
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.util.SplittableRandom
import java.util.UUID

/**
 * Beleg, dass `work_item_path_gist` bei der größten erlaubten Tiefe hält: Ohne Grenze wächst das Backend beim Einfügen langer
 * Pfade auf mehrere GB, und der Server startet neu.
 *
 * Eigener Container mit Speicherlimit, und **nie mehr als 60 Ebenen**: Eine Probe ohne beides hat schon einmal den Speicher
 * des ganzen Rechners erschöpft.
 */
@Tag("integration")
class WorkItemPathIndexIT {
    private data class Node(
        val id: UUID,
        val path: String,
        val depth: Int,
    )

    @Test
    fun `the path index holds 50 levels of the longest numbers`() {
        PostgreSQLContainer(DockerImageName.parse(System.getProperty("protrack.postgres.image")))
            .withCreateContainerCmdModifier { it.hostConfig!!.withMemory(MEMORY).withMemorySwap(MEMORY) }
            .use { postgres ->
                postgres.start()
                val admin = JdbcClient.create(DriverManagerDataSource(postgres.jdbcUrl, postgres.username, postgres.password))
                FreshDatabase.use(admin, postgres) { db ->
                    db.migrate()
                    fillAndMove(db.jdbc)
                }
            }
    }

    private fun fillAndMove(jdbc: JdbcClient) {
        val data = TestData(jdbc)
        val project = data.projectWithLevels("PT")
        val type = data.type("deep")
        val random = SplittableRandom(1)
        val used = mutableSetOf<Long>()

        // 19 Stellen: die längsten Nummern, die bigint fasst.
        fun number() = generateSequence { random.nextLong(1_000_000_000_000_000_000, Long.MAX_VALUE) }.first(used::add)

        fun insert(parent: Node?): Node {
            val number = number()
            val id = UUID.randomUUID()
            val path = if (parent == null) "$number" else "${parent.path}.$number"
            jdbc
                .sql(
                    "INSERT INTO work_item (id, project_id, number, type_id, title, path, security_level_id, parent_id) " +
                        "VALUES (:id, :project, :number, :type, 'x', CAST(:path AS ltree), :level, CAST(:parent AS uuid))",
                ).param("id", id)
                .param("project", project.id)
                .param("number", number)
                .param("type", type)
                .param("path", path)
                .param("level", project.securityLevelIds[0])
                .param("parent", parent?.id)
                .update()
            return Node(id, path, (parent?.depth ?: 0) + 1)
        }

        fun chain(
            below: Node?,
            toDepth: Int,
        ): List<Node> = generateSequence(insert(below)) { if (it.depth < toDepth) insert(it) else null }.toList()

        val trunks = List(3) { chain(null, DEPTH) }
        val branches = trunks.flatMap { trunk -> listOf(1, 10, 25, 40, 47, 48, 49).flatMap { d -> List(4) { chain(trunk[d - 1], DEPTH) } } }
        // Breite an der tiefsten Stelle: viele fast gleiche, längste Pfade auf denselben Indexseiten.
        repeat(300) { insert(trunks[it % 3][DEPTH - 2]) }
        val nodes = trunks.flatten() + branches.flatten()
        assertThat(nodes.maxOf { it.path.length }).isEqualTo(DEPTH * 20 - 1)

        // Umhängen schreibt Pfade neu: jeder Ast aus Ebene 48 an den nächsten Stamm, gleich tief.
        branches.filter { it.size == 3 }.forEachIndexed { i, branch ->
            val target = trunks[(i / 4 + 1) % 3][46]
            jdbc
                .sql(
                    """
                    UPDATE work_item SET path = CAST(:target AS ltree) || subpath(path, 47)
                     WHERE path <@ CAST(:root AS ltree)
                    """.trimIndent(),
                ).param("target", target.path)
                .param("root", branch.first().path)
                .update()
        }

        jdbc.sql("DO $$ BEGIN EXECUTE format('ALTER DATABASE %I SET enable_seqscan = off', current_database()); END $$").update()
        val subtree = "SELECT count(*) FROM work_item WHERE path <@ CAST(:path AS ltree)"

        fun count(path: String) =
            jdbc
                .sql(subtree)
                .param("path", path)
                .query(Long::class.java)
                .single()

        val plan =
            jdbc
                .sql("EXPLAIN $subtree")
                .param("path", trunks[0][0].path)
                .query(String::class.java)
                .list()
        assertThat(plan.joinToString("\n")).contains("work_item_path_gist")
        val total = jdbc.sql("SELECT count(*) FROM work_item").query(Long::class.java).single()
        assertThat(trunks.sumOf { count(it[0].path) }).isEqualTo(total).isEqualTo(nodes.size + 300L)
        assertThat(count(trunks[0][DEPTH - 1].path)).isEqualTo(1)
    }

    private companion object {
        const val MEMORY = 700L * 1024 * 1024
        const val DEPTH = 50
    }
}
