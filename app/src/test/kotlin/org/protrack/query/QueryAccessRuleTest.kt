package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class QueryAccessRuleTest {
    private val root = Path.of(System.getProperty("protrack.rootDir"))
    private val sources: List<Path> =
        Files.walk(root.resolve("app/src/main/kotlin/org/protrack/query")).use { s -> s.toList() }.filter { "$it".endsWith(".kt") }

    /** Views mit einer Zeile je Ticket oder zu einem Ticket, erkannt an ihren Spalten; eine neue gehört damit von selbst dazu. */
    private val ticketViews: List<String> =
        Files
            .list(root.resolve("app/src/test/resources/view-contracts"))
            .use { s -> s.toList() }
            .filter { file ->
                Files.readAllLines(file).any { it.substringBefore(' ') in setOf("work_item_id", "security_level_id", "predecessor_id") }
            }.map { "${it.fileName}".removeSuffix(".txt") }

    /** Ohne die Rechtebedingung selbst; dort nennt nur der Kommentar die View. */
    private fun readers() =
        sources.filter { "${it.fileName}" != "AccessPredicate.kt" }.filter { file ->
            val text = Files.readString(file)
            ticketViews.any { it in text }
        }

    @Test
    fun `the views with ticket data are known`() {
        assertThat(ticketViews).containsExactlyInAnyOrder(
            "v_workitem_item_v1",
            "v_workitem_search_v1",
            "v_workitem_comment_search_v1",
            "v_workitem_activity_v1",
            "v_workflow_item_v1",
            "v_workflow_item_v2",
            "v_planning_schedule_v1",
            "v_planning_dependency_v1",
            "v_agile_item_v1",
            "v_agile_item_v2",
        )
    }

    @Test
    fun `every file in query that reads work items uses AccessPredicate`() {
        val readers = readers()
        assertThat(readers.map { "${it.fileName}" }).contains("JdbcWorkItemQueries.kt", "QuerySql.kt")
        readers.forEach { assertThat(Files.readString(it)).`as`(it.toString()).contains("AccessPredicate.workItem(") }
    }

    @Test
    fun `query code contains no filtering of rows in kotlin`() {
        val files = readers() + sources.filter { "${it.fileName}" == "JdbcWorkItemSearch.kt" }
        assertThat(files).hasSizeGreaterThanOrEqualTo(3)
        files.forEach {
            assertThat(Files.readString(it)).`as`(it.toString()).doesNotContain(".filter {", ".filter(", ".filterNot", ".distinct")
        }
    }
}
