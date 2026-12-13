package org.protrack.architecture

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.SoftAssertions
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readLines
import kotlin.io.path.readText

class ViewContractTest : PostgresTestBase() {
    private val root: Path = Path.of(System.getProperty("protrack.rootDir"))
    private val contractDir: Path = root.resolve("app/src/test/resources/view-contracts")
    private val migrationRoot: Path = root.resolve("app/src/main/resources/db/migration")

    private fun contracts(): Map<String, List<String>> =
        Files.list(contractDir).use { files ->
            files
                .filter { it.isRegularFile() && it.extension == "txt" }
                .toList()
                .associate { file -> file.nameWithoutExtension to file.readLines().filter { it.isNotBlank() } }
        }

    private fun viewsInDatabase(): List<String> =
        jdbc
            .sql("SELECT table_name FROM information_schema.views WHERE table_schema = 'public'")
            .query(String::class.java)
            .list()
            .filterNotNull()

    @Test
    fun `the thirteen views of stage 0 exist and nothing else`() {
        assertThat(viewsInDatabase()).containsExactlyInAnyOrder(
            "v_identity_user_v1",
            "v_identity_group_member_v1",
            "v_project_project_v1",
            "v_project_security_level_v1",
            "v_project_role_grant_v1",
            "v_workitem_type_v1",
            "v_workitem_item_v1",
            "v_workflow_item_v1",
            "v_planning_schedule_v1",
            "v_planning_dependency_v1",
            "v_agile_item_v1",
            "v_workflow_item_v2",
            "v_agile_item_v2",
        )
    }

    @Test
    fun `every view has a contract and every contract a view`() {
        assertThat(contracts().keys).containsExactlyInAnyOrderElementsOf(viewsInDatabase())
    }

    @Test
    fun `columns and types of every view equal its contract`() {
        SoftAssertions.assertSoftly { softly ->
            contracts().forEach { (view, expected) ->
                val actual =
                    jdbc
                        .sql(
                            """
                            SELECT column_name || ' ' || udt_name FROM information_schema.columns
                            WHERE table_schema = 'public' AND table_name = :v ORDER BY ordinal_position
                            """.trimIndent(),
                        ).param("v", view)
                        .query(String::class.java)
                        .list()
                softly.assertThat(actual).`as`(view).containsExactlyElementsOf(expected)
            }
        }
    }

    @Test
    fun `view names follow the scheme and the module prefix equals the owning folder`() {
        val scheme = Regex("^v_(identity|project|workitem|workflow|planning|agile)_[a-z_]+_v[1-9][0-9]*$")
        val owners =
            OwnershipScanner(
                kotlinRoot = root.resolve("app/src/main/kotlin/org/protrack"),
                migrationRoot = migrationRoot,
            ).owners()
        viewsInDatabase().forEach { view ->
            val match = scheme.matchEntire(view)
            assertThat(match).`as`("view name %s", view).isNotNull()
            assertThat(match!!.groupValues[1]).`as`("module prefix of %s", view).isEqualTo(owners[view])
        }
    }

    @Test
    fun `no migration replaces or drops a published view`() {
        val forbidden = listOf("OR REPLACE VIEW", "DROP VIEW", "ALTER VIEW")
        val selectStar = Regex("""(?i)CREATE\s+VIEW[\s\S]*?SELECT\s+\*""")
        val offenders =
            Files.walk(migrationRoot).use { paths ->
                paths
                    .filter { it.isRegularFile() && it.extension == "sql" }
                    .toList()
                    .filter { file ->
                        val text = file.readText()
                        forbidden.any { text.contains(it, ignoreCase = true) } || selectStar.containsMatchIn(text)
                    }.map { it.name }
            }
        assertThat(offenders).isEmpty()
    }
}
