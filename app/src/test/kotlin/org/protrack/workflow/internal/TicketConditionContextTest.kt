package org.protrack.workflow.internal

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.protrack.workflow.expression.AllowlistExpressionChecker
import org.protrack.workflow.expression.CheckResult
import org.protrack.workflow.expression.DefaultExpressionEvaluator
import org.protrack.workitem.Field
import org.protrack.workitem.FieldType
import org.protrack.workitem.FieldValidation
import org.protrack.workitem.WorkItem
import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.JsonNodeFactory
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Werte des Tickets, wie sie eine Bedingung sieht (Tabelle in Spec S1-3, 6.4). */
class TicketConditionContextTest {
    private val nodes = JsonNodeFactory.instance
    private val fields = mutableMapOf<String, Field>()
    private val values = mutableMapOf<UUID, JsonNode>()
    private val reads = mutableListOf<String>()

    private val bare =
        WorkItem(
            id = UUID(0, 1),
            projectId = UUID(0, 2),
            number = 1,
            typeId = UUID(0, 3),
            title = "T",
            description = null,
            descriptionHtml = null,
            parentId = null,
            parentNumber = null,
            path = "1",
            ownerId = null,
            reporterId = null,
            priority = null,
            securityLevelId = UUID(0, 4),
            revision = 1,
        )

    private fun context(item: WorkItem = bare) =
        TicketConditionContext(
            item.copy(fields = values),
            customField = fields::get,
            typeKey = { "bug".also { reads += "type" } },
            roleKeys = { setOf("lead").also { reads += "roles" } },
            timeZone = { ZoneId.of("Europe/Berlin").also { reads += "zone" } },
            now = Instant.parse("2026-12-24T23:30:00Z"),
        )

    private fun field(
        name: String,
        type: FieldType,
        value: JsonNode?,
    ) {
        val field = Field(UUID.randomUUID(), name, name, type, null, FieldValidation.None, emptyList(), null, 1)
        fields["cf_$name"] = field
        value?.let { values[field.id] = it }
    }

    private fun holds(
        source: String,
        context: TicketConditionContext = context(),
    ) = DefaultExpressionEvaluator().evaluate((AllowlistExpressionChecker().check(source) as CheckResult.Accepted).expr, context)

    @Test
    fun `built-in fields`() {
        val owner = UUID.randomUUID()
        val full = context(bare.copy(priority = 3, ownerId = owner, reporterId = owner, description = "x"))

        assertThat(listOf("priority", "owner", "reporter", "type", "has_description").map(full::field))
            .containsExactly(3L, "$owner", "$owner", "bug", true)
        assertThat(listOf("priority", "owner", "reporter").map(context()::field)).containsOnlyNulls()
        assertThat(context().field("has_description")).isEqualTo(false)
        // Leer wie bei jedem anderen Text: auch nur aus Leerraum und Steuerzeichen.
        for (empty in listOf("", " \n", "\u0001", " \u007f")) {
            assertThat(context(bare.copy(description = empty)).field("has_description")).`as`(empty).isEqualTo(false)
        }
    }

    @Test
    fun `custom fields by data type`() {
        val option = UUID.randomUUID()
        field("text", FieldType.TEXT, nodes.stringNode("5"))
        field("whole", FieldType.NUMBER, nodes.numberNode(5))
        field("decimal", FieldType.NUMBER, nodes.numberNode(BigDecimal("2.5")))
        field("date", FieldType.DATE, nodes.stringNode("2026-12-25"))
        field("boolean", FieldType.BOOLEAN, nodes.booleanNode(false))
        field("select", FieldType.SELECT, nodes.stringNode("$option"))
        field("user", FieldType.USER, nodes.stringNode("$option"))
        field("empty", FieldType.NUMBER, null)

        val seen = listOf("text", "whole", "decimal", "date", "boolean", "select", "user", "empty").map { context().field("cf_$it") }

        assertThat(seen).containsExactly(
            "5",
            BigDecimal(5),
            BigDecimal("2.5"),
            LocalDate.of(2026, 12, 25),
            false,
            "$option",
            "$option",
            null,
        )
        assertThat(holds("field.cf_whole == 5")).isTrue()
        assertThat(holds("field.cf_decimal > 2")).isTrue()
        // In Berlin ist es schon der 25. Dezember.
        assertThat(holds("field.cf_date == today()")).isTrue()
    }

    /** Solche Bedingungen weist die Prüfung vor der Auswertung ab; kommt doch eine an, ist das ein Programmierfehler. */
    @Test
    fun `an unknown name and a multi select are errors, not empty`() {
        field("many", FieldType.MULTI_SELECT, nodes.arrayNode().add("a"))
        for (name in listOf("cf_none", "title", "cf_many")) {
            assertThatThrownBy { context().field(name) }.`as`(name).isInstanceOf(IllegalStateException::class.java)
        }
    }

    @Test
    fun `type, roles and time zone are read only when a condition needs them`() {
        val context = context(bare.copy(priority = 1))
        assertThat(holds("field.priority == 1", context)).isTrue()
        assertThat(reads).isEmpty()

        assertThat(holds("hasRole('lead')", context) && !holds("hasRole('guest')", context)).isTrue()
        assertThat(reads).containsExactly("roles")
        assertThat(holds("field.type == 'bug'", context) && holds("field.type != 'epic'", context)).isTrue()
        assertThat(reads).containsExactly("roles", "type")
    }
}
