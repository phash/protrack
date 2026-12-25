package org.protrack.workflow.internal

import org.assertj.core.api.Assertions.assertThat
import org.flowable.bpmn.converter.BpmnXMLConverter
import org.flowable.common.engine.impl.util.io.StringStreamSource
import org.flowable.validation.ProcessValidatorFactory
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.protrack.workflow.StatusKey
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowRules
import org.protrack.workflow.WorkflowTemplates
import org.protrack.workflow.WorkflowTestModels
import org.protrack.workflow.expression.AllowlistExpressionChecker
import org.protrack.workflow.expression.CheckResult
import java.util.UUID
import kotlin.random.Random

/** Das BPMN ist die einzige Quelle einer Version (Spec S1-3, 7.1): Lesen ist die genaue Umkehrung des Schreibens. */
class BpmnRoundTripTest {
    @Test fun `templates come back unchanged`() {
        assertThat(WorkflowTemplates.all).hasSize(4)
        WorkflowTemplates.all.forEach { t -> assertRoundTrip(t.toModel(UUID.randomUUID(), UUID.randomUUID()) { UUID.randomUUID() }) }
    }

    @Test fun `conditions, timers and default names come back unchanged`() {
        assertRoundTrip(WorkflowTestModels.simple())
        assertRoundTrip(WorkflowTestModels.withTimer(WorkflowTestModels.simple()))
    }

    @Test fun `the order of transitions of different statuses survives`() {
        val m = WorkflowTestModels.simple()
        val mixed = m.copy(statuses = m.statuses.reversed(), transitions = m.transitions.sortedBy { it.key.value })
        assertThat(
            mixed.transitions
                .map { it.from.value }
                .zipWithNext()
                .count { (a, b) -> a != b },
        ).isGreaterThan(3)
        assertRoundTrip(mixed)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "<b>&amp;</b>", "a & b", "\"doppelt\" und 'einfach'", "Größe ändern ß €", "Zeile 1\nZeile 2", "a\r\nb\rc\td", " Rand ",
            "]]>", "<![CDATA[x]]>", "<!-- x -->", "&#10;", "😀", "\u007f\u0085\u2028\ufffd", "\${runtimeService}", "#{x}", "",
        ],
    )
    fun `special characters in names and conditions survive`(text: String) {
        assertRoundTrip(RandomWorkflows.withTexts(text, text))
    }

    @Test fun `the largest allowed model fits the limits of the reader and of Flowable`() {
        for ((nameUnit, literalUnit) in listOf("\"" to '<', "&" to '&', "😀" to '"', "<" to '>')) {
            val m = RandomWorkflows.largest(nameUnit, literalUnit)
            assertThat(WorkflowRules.check(m)).isEmpty()
            assertThat(AllowlistExpressionChecker().check(m.transitions.first().condition!!)).isInstanceOf(CheckResult.Accepted::class.java)
            assertRoundTrip(m)
        }
    }

    @Test fun `500 random models satisfy the rules, come back unchanged and are valid for Flowable`() {
        val random = Random(20261225)
        repeat(500) {
            val m = RandomWorkflows.valid(random)
            assertThat(WorkflowRules.check(m)).describedAs("%s", m).isEmpty()
            assertRoundTrip(m)
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["a\u0000", "\u0001", "a\u000bb", "\u001f", "\ud800", "\udc00x", "\ufffe", "\uffff"])
    fun `the generator refuses texts XML cannot carry`(text: String) {
        val m = WorkflowTestModels.simple()
        val first = m.transitions.first()
        assertThrows<IllegalArgumentException> { BpmnGenerator.toBpmnXml(m.copy(statuses = m.statuses.map { it.copy(name = text) })) }
        assertThrows<IllegalArgumentException> { BpmnGenerator.toBpmnXml(m.copy(transitions = listOf(first.copy(name = text)))) }
        assertThrows<IllegalArgumentException> { BpmnGenerator.toBpmnXml(m.copy(transitions = listOf(first.copy(condition = text)))) }
    }

    @Test fun `the generator refuses to write more than the reader accepts`() {
        val m = WorkflowTestModels.simple()
        val huge = m.copy(statuses = m.statuses.map { if (it.isEnd) it.copy(name = "ä".repeat(BpmnGenerator.MAX_BYTES / 2)) else it })
        assertThrows<IllegalArgumentException> { BpmnGenerator.toBpmnXml(huge) }
    }

    private fun assertRoundTrip(model: WorkflowModel) {
        val xml = BpmnGenerator.toBpmnXml(model)
        val ids = model.statuses.associate { it.key to it.id } + (StatusKey("from_older_version") to UUID.randomUUID())
        assertThat(BpmnReader.read(xml, model.definitionId, model.definitionVersionId, model.version, ids)).isEqualTo(model)

        val parsed = BpmnXMLConverter().convertToBpmnModel(StringStreamSource(xml), false, true)
        val problems = ProcessValidatorFactory().createDefaultProcessValidator().validate(parsed)
        assertThat(problems.filterNot { it.isWarning }).isEmpty()
    }
}
