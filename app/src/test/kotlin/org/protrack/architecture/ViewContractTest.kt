package org.protrack.architecture

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.SoftAssertions
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.protrack.testsupport.PostgresTestBase
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.nameWithoutExtension
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.io.path.writeText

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
    fun `exactly the listed views exist`() {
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
            "v_workitem_search_v1",
            "v_workitem_comment_search_v1",
            "v_workitem_activity_v1",
            "v_workitem_type_v2",
            "v_workitem_field_binding_v1",
            "v_workflow_status_v1",
            "v_project_token_grant_v1",
            "v_project_token_v1",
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

    /** Migrationsdateien unter [root], die eine veröffentlichte View ersetzen, droppen oder ändern oder `SELECT *` nutzen. */
    private fun viewReplacingMigrations(root: Path): List<String> {
        val forbidden = listOf("OR REPLACE VIEW", "DROP VIEW", "ALTER VIEW")
        val selectStar = Regex("""(?i)CREATE\s+VIEW[\s\S]*?SELECT\s+\*""")
        return Files.walk(root).use { paths ->
            paths
                .filter { it.isRegularFile() && it.extension == "sql" }
                .toList()
                .filter { file ->
                    val text = withoutAllowedRedefinitions(file.name, file.readText())
                    forbidden.any { text.contains(it, ignoreCase = true) } || selectStar.containsMatchIn(text)
                }.map { it.name }
        }
    }

    /**
     * Entfernt aus [text] nur die erlaubten Anweisungen aus [redefinedSameContract] für diese Datei: genau
     * `CREATE OR REPLACE VIEW <name> AS` und `DROP VIEW <name>;` mit genau einem erlaubten Namen. Listen, CASCADE,
     * IF EXISTS, ALTER VIEW und andere Namen bleiben im Text und damit verboten.
     */
    private fun withoutAllowedRedefinitions(
        fileName: String,
        text: String,
    ): String {
        val allowed = redefinedSameContract[fileName] ?: return text
        return ALLOWED_STATEMENTS.fold(text) { acc, statement ->
            statement.replace(acc) { if (it.groupValues[1].lowercase() in allowed) "" else it.value }
        }
    }

    @Test
    fun `no migration replaces or drops a published view`() {
        assertThat(viewReplacingMigrations(migrationRoot)).isEmpty()
    }

    @Test
    fun `the exception covers only the named views in the named migration`(
        @TempDir dir: Path,
    ) {
        fun migrations(
            name: String,
            fileName: String,
            sql: String,
        ): Path = dir.resolve(name).createDirectories().also { it.resolve(fileName).writeText(sql) }

        val allowed =
            migrations(
                "allowed",
                "V0023__project_schemes.sql",
                "DROP VIEW v_project_role_grant_v1;\nCREATE OR REPLACE VIEW v_project_security_level_v1 AS SELECT 1 AS id;",
            )
        val otherFile = migrations("otherFile", "V0024__project_other.sql", "DROP VIEW v_project_role_grant_v1;")
        val otherView =
            migrations("otherView", "V0023__project_schemes.sql", "CREATE OR REPLACE VIEW v_workitem_item_v1 AS SELECT 1 AS id;")
        val list =
            migrations("list", "V0023__project_schemes.sql", "DROP VIEW v_project_role_grant_v1, v_project_security_level_v1;")
        val cascade = migrations("cascade", "V0023__project_schemes.sql", "DROP VIEW v_project_role_grant_v1 CASCADE;")
        val ifExists = migrations("ifExists", "V0023__project_schemes.sql", "DROP VIEW IF EXISTS v_project_role_grant_v1;")
        val alter = migrations("alter", "V0023__project_schemes.sql", "ALTER VIEW v_project_role_grant_v1 RENAME TO x;")

        assertThat(viewReplacingMigrations(allowed)).isEmpty()
        assertThat(viewReplacingMigrations(otherFile)).containsExactly("V0024__project_other.sql")
        listOf(otherView, list, cascade, ifExists, alter).forEach { root ->
            assertThat(viewReplacingMigrations(root)).describedAs(root.fileName.toString()).containsExactly("V0023__project_schemes.sql")
        }
    }

    private companion object {
        /**
         * Benannte Ausnahme: V0023 definiert diese beiden Views neu. Spalten und Bedeutung bleiben unverändert, nur die Quelle
         * ändert sich (Spec docs/superpowers/specs/2026-12-19-s1-1b-projekte-rechte-design.md, Abschnitt 7.1). Neue Versionen
         * scheiden aus, weil AccessPredicateSql und der Trigger aus V0006 die v1-Views lesen. Für alles andere gilt die Regel.
         */
        val redefinedSameContract =
            mapOf("V0023__project_schemes.sql" to setOf("v_project_security_level_v1", "v_project_role_grant_v1"))

        val ALLOWED_STATEMENTS =
            listOf(
                Regex("""(?i)\bCREATE\s+OR\s+REPLACE\s+VIEW\s+([A-Za-z_][A-Za-z0-9_]*)\s+AS\b"""),
                Regex("""(?i)\bDROP\s+VIEW\s+([A-Za-z_][A-Za-z0-9_]*)\s*;"""),
            )
    }
}
