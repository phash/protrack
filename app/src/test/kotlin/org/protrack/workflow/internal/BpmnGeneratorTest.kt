package org.protrack.workflow.internal

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.workflow.WorkflowTestModels
import org.w3c.dom.Document
import org.w3c.dom.Element
import java.io.ByteArrayInputStream
import java.util.UUID
import javax.xml.parsers.DocumentBuilderFactory

class BpmnGeneratorTest {
    private val m = WorkflowTestModels.simple(UUID.fromString("0193a5e0-0000-7000-8000-000000000001"))
    private val xml = BpmnGenerator.toBpmnXml(m)
    private val doc: Document = parse(xml)

    private fun parse(xml: String): Document =
        DocumentBuilderFactory
            .newInstance()
            .apply { isNamespaceAware = true }
            .newDocumentBuilder()
            .parse(ByteArrayInputStream(xml.toByteArray()))

    private fun byTag(tag: String): List<Element> {
        val nodes = doc.getElementsByTagNameNS(BPMN, tag)
        return (0 until nodes.length).map { nodes.item(it) as Element }
    }

    private fun byId(id: String): Element = doc.byId(id)

    private fun Document.byId(id: String): Element = documentElement.allElements().single { it.getAttribute("id") == id }

    private fun Element.allElements(): List<Element> {
        val children = (0 until childNodes.length).mapNotNull { childNodes.item(it) as? Element }
        return children + children.flatMap { it.allElements() }
    }

    @Test fun `process key is derived from the definition id`() {
        assertThat(BpmnGenerator.processKey(m)).isEqualTo("wf_0193a5e0000070008000000000000001")
        val process = byTag("process").single()
        assertThat(process.getAttribute("id")).isEqualTo("wf_0193a5e0000070008000000000000001")
        assertThat(process.getAttribute("isExecutable")).isEqualTo("true")
    }

    @Test fun `every open status is a user task and every end status an end event`() {
        assertThat(byTag("userTask").map { it.getAttribute("id") }).containsExactly("status_open", "status_in_progress", "status_review")
        assertThat(byTag("endEvent").map { it.getAttribute("id") }).containsExactly("status_done")
        assertThat(byId("status_review").getAttributeNS(BpmnGenerator.NAMESPACE, "status")).isEqualTo("review")
        assertThat(byId("status_done").getAttributeNS(BpmnGenerator.NAMESPACE, "status")).isEqualTo("done")
    }

    @Test fun `start flow leads to the initial status`() {
        val flow = byId("start_flow")
        assertThat(flow.getAttribute("sourceRef")).isEqualTo("start")
        assertThat(flow.getAttribute("targetRef")).isEqualTo("status_open")
    }

    @Test fun `each transition is a flow from the gateway of its source status with a selector condition`() {
        val tr = byId("tr_to_review")
        assertThat(tr.getAttribute("sourceRef")).isEqualTo("gw_in_progress")
        assertThat(tr.getAttribute("targetRef")).isEqualTo("status_review")
        assertThat(tr.textContent.trim()).isEqualTo("\${protrack_transition == 'to_review'}")
        assertThat(byId("to_gw_in_progress").getAttribute("sourceRef")).isEqualTo("status_in_progress")
        assertThat(byTag("sequenceFlow")).hasSize(10)
    }

    /** Seit S1-3 steht die Bedingung in der Datei, aber nur als Angabe von ProTrack, die die Engine nicht auswertet. */
    @Test fun `ticket conditions stand only in the protrack element and never in an expression`() {
        val elements = doc.documentElement.allElements()
        val conditions = elements.filter { it.namespaceURI == BpmnGenerator.NAMESPACE && it.localName == "condition" }
        assertThat(conditions.map { it.textContent }).containsExactly("field.estimate_min > 0", "hasRole('reviewer')")

        val attributes = elements.flatMap { e -> (0 until e.attributes.length).map { e.attributes.item(it).nodeValue } }
        val otherTexts = elements.filter { it.allElements().isEmpty() && it !in conditions }.map { it.textContent }
        assertThat(attributes + otherTexts).noneMatch { "field." in it || "hasRole" in it }
        assertThat(byTag("conditionExpression").map { it.textContent })
            .isNotEmpty()
            .allMatch { Regex("\\$\\{protrack_transition == '[a-z][a-z0-9_]*'}").matches(it) }
    }

    @Test fun `user tasks carry no assignee, candidates, name or listeners`() {
        byTag("userTask").forEach { task ->
            assertThat(task.attributes.length).isEqualTo(2)
            assertThat(task.getAttribute("id")).startsWith("status_")
            assertThat(task.hasAttributeNS(BpmnGenerator.NAMESPACE, "status")).isTrue()
            assertThat(task.childNodes.length).isEqualTo(0)
        }
    }

    private companion object {
        const val BPMN = "http://www.omg.org/spec/BPMN/20100524/MODEL"
    }

    @Test fun `a timer transition is an interrupting boundary timer on its source status`() {
        val t = WorkflowTestModels.withTimer(m)
        val d = parse(BpmnGenerator.toBpmnXml(t))
        val b = d.byId("timer_auto_close")
        assertThat(b.localName).isEqualTo("boundaryEvent")
        assertThat(b.getAttribute("attachedToRef")).isEqualTo("status_waiting")
        assertThat(b.getAttribute("cancelActivity")).isEqualTo("true")
        assertThat(
            b
                .getElementsByTagNameNS("*", "timeDuration")
                .item(0)
                .textContent
                .trim(),
        ).isEqualTo("PT48H")
        val f = d.byId("tr_auto_close")
        assertThat(f.getAttribute("sourceRef")).isEqualTo("timer_auto_close")
        assertThat(f.getAttribute("targetRef")).isEqualTo("status_done")
        assertThat(f.textContent.trim()).isEmpty()
        assertThat(d.byId("gw_waiting")).isNotNull() // answer ist eine Transition ohne Timer
    }

    @Test fun `the only flow leaving a gateway carries no condition`() { // Flowable 8.0.0 lehnt sonst das Deployment ab
        val d = parse(BpmnGenerator.toBpmnXml(WorkflowTestModels.withTimer(m)))
        val f = d.byId("tr_answer")
        assertThat(f.getAttribute("sourceRef")).isEqualTo("gw_waiting")
        assertThat(f.getAttribute("targetRef")).isEqualTo("status_open")
        assertThat(f.getElementsByTagNameNS("*", "conditionExpression").length).isEqualTo(0)
        assertThat(d.byId("tr_ask").textContent.trim()).isEqualTo("\${protrack_transition == 'ask'}")
    }
}
