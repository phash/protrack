package org.protrack.architecture

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.protrack.architecture.OwnershipViolation.Rule
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createDirectories
import kotlin.io.path.extension
import kotlin.io.path.isRegularFile
import kotlin.io.path.name
import kotlin.io.path.relativeTo
import kotlin.io.path.writeText

class TableOwnershipTest {
    private val root: Path = Path.of(System.getProperty("protrack.rootDir"))
    private val productionMigrations: Path = root.resolve("app/src/main/resources/db/migration")

    private val production =
        OwnershipScanner(
            kotlinRoot = root.resolve("app/src/main/kotlin/org/protrack"),
            migrationRoot = productionMigrations,
        )

    private fun fixture(name: String): OwnershipScanner {
        val base = root.resolve("app/src/test/resources/ownership-fixtures").resolve(name)
        return OwnershipScanner(kotlinRoot = base.resolve("kotlin/org/protrack"), migrationRoot = base.resolve("migration"))
    }

    @Test
    fun `ownership follows the migration folder`() {
        val clean = fixture("clean")

        assertThat(clean.owners()).containsExactlyInAnyOrderEntriesOf(
            mapOf(
                "security_level" to "project",
                "v_project_security_level_v1" to "project",
                "work_item" to "workitem",
                "v_workitem_item_v1" to "workitem",
                "work_item_agile" to "agile",
            ),
        )
        assertThat(clean.views()).containsExactlyInAnyOrder("v_project_security_level_v1", "v_workitem_item_v1")
    }

    @Test
    fun `clean fixture has no violations`() {
        assertThat(fixture("clean").violations()).isEmpty()
    }

    @Test
    fun `each deliberate violation is reported with its rule`() {
        assertThat(fixture("violations").violations()).containsExactlyInAnyOrder(
            OwnershipViolation("agile/V9002__agile.sql", Rule.FOREIGN_KEY_WITHOUT_RESTRICT, "agile", "work_item"),
            OwnershipViolation("planning/internal/PlanWriter.kt", Rule.WRITE_FOREIGN_TABLE, "planning", "work_item"),
            OwnershipViolation("agile/internal/BoardReader.kt", Rule.READ_FOREIGN_TABLE, "agile", "work_item"),
            OwnershipViolation("planning/internal/GanttReader.kt", Rule.READ_FOREIGN_VIEW, "planning", "v_workitem_item_v1"),
            OwnershipViolation("agile/AgileApi.kt", Rule.SQL_OUTSIDE_INTERNAL, "agile", ""),
            OwnershipViolation("workflow/internal/EnginePeek.kt", Rule.ENGINE_TABLE, "workflow", "act_ru_task"),
            OwnershipViolation("query/internal/Shortcut.kt", Rule.READ_FOREIGN_TABLE, "query", "work_item"),
        )
    }

    @Test
    fun `the same name created by two modules is an error`(
        @TempDir dir: Path,
    ) {
        val migrations = dir.resolve("migration")
        migrations
            .resolve("agile")
            .createDirectories()
            .resolve("V1__a.sql")
            .writeText("CREATE TABLE t (id uuid);")
        migrations
            .resolve("planning")
            .createDirectories()
            .resolve("V2__b.sql")
            .writeText("CREATE TABLE t (id uuid);")
        val scanner = OwnershipScanner(kotlinRoot = dir.resolve("kotlin").createDirectories(), migrationRoot = migrations)

        assertThatThrownBy { scanner.owners() }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessageContaining("'t'")
    }

    @Test
    fun `production code and migrations respect table ownership`() {
        assertThat(production.violations()).isEmpty()
    }

    @Test
    fun `every migration folder is a module with tables and versions are unique and four digits`() {
        val modules = setOf("platform", "identity", "project", "workitem", "workflow", "planning", "agile", "query")
        val pattern = Regex("""^V(\d{4})__([a-z]+)_[a-z0-9_]+\.sql$""")
        val files =
            Files.walk(productionMigrations).use { paths ->
                paths.filter { it.isRegularFile() && it.extension == "sql" }.toList()
            }

        assertThat(files).isNotEmpty()
        val versions = mutableListOf<String>()
        for (file in files) {
            val folder = file.relativeTo(productionMigrations).first().toString()
            assertThat(modules).describedAs("migration folder of %s", file).contains(folder)
            val match = pattern.matchEntire(file.name)
            assertThat(match).describedAs("file name %s", file.name).isNotNull()
            versions += match!!.groupValues[1]
            assertThat(match.groupValues[2]).describedAs("module in file name %s", file.name).isEqualTo(folder)
        }
        assertThat(versions).describedAs("migration versions").doesNotHaveDuplicates()
    }
}
