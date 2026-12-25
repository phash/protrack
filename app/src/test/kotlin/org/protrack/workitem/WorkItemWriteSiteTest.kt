package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path

private const val INTERNAL = "org/protrack/workitem/internal"

/** Spec S1-2a 7.7: Tickets, Kommentare und Historie schreiben nur die Dienste in `workitem.internal`. */
class WorkItemWriteSiteTest {
    private fun write(
        dir: Path,
        file: String,
        sql: String,
    ) {
        val f = dir.resolve(file)
        Files.createDirectories(f.parent)
        Files.writeString(f, "val sql = \"\"\"$sql\"\"\"")
    }

    @Test
    fun `scanner finds writes to each table and nothing else`(
        @TempDir dir: Path,
    ) {
        write(dir, "a/Item.kt", "update  work_item set title = :t")
        write(dir, "b/Comment.kt", "INSERT INTO\n  work_item_comment (id) VALUES (:id)")
        write(dir, "c/Activity.kt", "DELETE FROM public.activity")
        write(dir, "d/Truncate.kt", "TRUNCATE TABLE activity")
        write(dir, "e/Other.kt", "UPDATE work_item_type SET name = :n; INSERT INTO work_item_workflow (id) VALUES (:id)")
        write(dir, "f/Reader.kt", "SELECT id FROM work_item FOR UPDATE")

        assertThat(WorkItemWriteSites.find(dir)).containsExactly("a/Item.kt", "b/Comment.kt", "c/Activity.kt", "d/Truncate.kt")
    }

    @Test
    fun `only workitem internal writes tickets, comments and history`() {
        val sites = WorkItemWriteSites.find(Path.of(System.getProperty("protrack.rootDir"), "app/src/main/kotlin"))

        assertThat(sites).contains(
            "$INTERNAL/JdbcWorkItems.kt",
            "$INTERNAL/SubtreeWriter.kt",
            "$INTERNAL/JdbcComments.kt",
            "$INTERNAL/ActivityLog.kt",
        )
        assertThat(sites).allMatch { it.startsWith("$INTERNAL/") }
    }
}

/** Jede `.kt`-Datei unter `root`, die `work_item`, `work_item_comment` oder `activity` schreibt, relativ zu `root`. */
object WorkItemWriteSites {
    private val write =
        Regex(
            """(?i)\b(insert\s+into|update|delete\s+from|merge\s+into|truncate(\s+table)?)\s+(only\s+)?(public\.)?""" +
                """(work_item|work_item_comment|activity)\b""",
        )

    fun find(root: Path): List<String> =
        Files.walk(root).use { paths ->
            paths
                .filter { Files.isRegularFile(it) && it.toString().endsWith(".kt") && write.containsMatchIn(Files.readString(it)) }
                .map { root.relativize(it).toString() }
                .sorted()
                .toList()
        }
}
