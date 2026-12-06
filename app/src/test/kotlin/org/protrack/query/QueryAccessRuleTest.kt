package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class QueryAccessRuleTest {
    @Test
    fun `every file in query internal that reads work items uses AccessPredicate`() {
        val dir = Path.of(System.getProperty("protrack.rootDir"), "app/src/main/kotlin/org/protrack/query/internal")
        val readers = Files.list(dir).use { s -> s.toList() }.filter { "v_workitem_item_v1" in Files.readString(it) }
        assertThat(readers).isNotEmpty()
        readers.forEach { assertThat(Files.readString(it)).`as`(it.toString()).contains("AccessPredicate.workItem(") }
    }

    @Test
    fun `query code contains no filtering of rows in kotlin`() {
        val text =
            Files.readString(
                Path.of(System.getProperty("protrack.rootDir"), "app/src/main/kotlin/org/protrack/query/internal/JdbcWorkItemQueries.kt"),
            )
        assertThat(text).doesNotContain(".filter {", ".filter(", ".filterNot", ".distinct")
    }
}
