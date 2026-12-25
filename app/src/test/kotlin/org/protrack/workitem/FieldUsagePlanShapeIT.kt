package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workitem.internal.FieldUsage
import org.protrack.workitem.internal.USED_FIELDS_SQL
import org.protrack.workitem.internal.USED_OPTIONS_SQL
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/**
 * Die Frage „wird benutzt“ liest den Index `work_item_custom_gin` und nie alle Tickets, auch bei einem Feld, das kein Ticket
 * nutzt: Dann hülfe kein früher Treffer. Der Test sichert die Form des Plans, nicht die Dauer.
 */
class FieldUsagePlanShapeIT : PostgresTestBase() {
    @Autowired lateinit var usage: FieldUsage

    @Test
    fun `the usage of fields and options is read from the index`() {
        val project = data.projectWithLevels("PT")
        val type = data.type("task")
        val (used, unused) = listOf("used", "unused").map { data.field(it, "select") }
        val multi = data.field("multi", "multi_select")
        val options = listOf(used, unused, multi).map { field -> List(2) { data.option(field, "Wert $it", it) } }
        val custom = """{"$used":"${options[0][0]}","$multi":["${options[2][1]}"]}"""
        jdbc
            .sql(
                """
                INSERT INTO work_item (id, project_id, number, type_id, title, description, path, security_level_id, custom)
                SELECT gen_random_uuid(), :project, g, :type, 'T', repeat('Text ', 80), CAST(g::text AS ltree), :level, CAST(:custom AS jsonb)
                  FROM generate_series(1, 20000) g
                """.trimIndent(),
            ).param("project", project.id)
            .param("type", type)
            .param("level", project.securityLevelIds[0])
            .param("custom", custom)
            .update()
        // VACUUM leert auch die Warteliste des GIN-Index, die ihn sonst teurer erscheinen lässt als im Betrieb.
        jdbc.sql("VACUUM (ANALYZE) work_item, field_definition, field_option, field_binding").update()

        for ((sql, ids) in listOf(USED_FIELDS_SQL to listOf(used, unused, multi), USED_OPTIONS_SQL to options.flatten())) {
            val plan = plan(sql, ids)
            assertThat(plan).contains("Bitmap Index Scan on work_item_custom_gin").doesNotContain("Seq Scan on work_item ")
        }
        assertThat(usage.usedFields(listOf(used, unused, multi))).containsExactlyInAnyOrder(used, multi)
        assertThat(usage.usedOptions(options.flatten())).containsExactlyInAnyOrder(options[0][0], options[2][1])
    }

    private fun plan(
        sql: String,
        ids: List<UUID>,
    ): String =
        jdbc
            .sql("EXPLAIN $sql")
            .param("ids", ids)
            .query(String::class.java)
            .list()
            .joinToString("\n")
}
