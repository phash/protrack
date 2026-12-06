package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

private val allowed = "org/protrack/workflow/internal/JdbcStatusProjector.kt"

class StatusWriteSiteTest {
    @Test fun `scanner finds a write to work_item_workflow in a foreign file`(
        @TempDir dir: Path,
    ) {
        val f = dir.resolve("org/protrack/agile/internal/Sneaky.kt")
        Files.createDirectories(f.parent)
        Files.writeString(f, "val sql = \"\"\"update  work_item_workflow set status_id = :s\"\"\"")
        assertThat(
            StatusWriteSites.find(dir).map { dir.relativize(it).toString() },
        ).containsExactly("org/protrack/agile/internal/Sneaky.kt")
    }

    @Test fun `only JdbcStatusProjector writes work_item_workflow`() {
        val root = Path.of(System.getProperty("protrack.rootDir"), "app/src/main/kotlin")
        assertThat(StatusWriteSites.find(root).map { root.relativize(it).toString() }).containsExactly(allowed)
    }
}

/** Finds every `.kt` file below [root] that writes to `work_item_workflow`. */
object StatusWriteSites {
    private val write = Regex("""(?i)(insert\s+into|update|delete\s+from|merge\s+into)\s+work_item_workflow\b""")

    fun find(root: Path): List<Path> =
        Files.walk(root).use { paths ->
            paths
                .filter { Files.isRegularFile(it) && it.toString().endsWith(".kt") && write.containsMatchIn(Files.readString(it)) }
                .sorted()
                .toList()
        }
}
