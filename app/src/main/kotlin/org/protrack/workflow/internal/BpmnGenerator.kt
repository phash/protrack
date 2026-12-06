package org.protrack.workflow.internal

import org.protrack.workflow.WorkflowModel
import java.io.StringWriter
import javax.xml.stream.XMLOutputFactory
import javax.xml.stream.XMLStreamWriter

/**
 * Generates BPMN 2.0 XML for Flowable from a [WorkflowModel] (concept 5.1, 5.4).
 *
 * Conditions of transitions never reach the BPMN; the only expression is the selector
 * `${protrack_transition == '<key>'}` on each flow leaving a status gateway with more than one flow; the only flow
 * leaving a gateway has no condition. A transition with `timerAfter` is an
 * interrupting boundary timer `timer_<key>` on its source status with the fixed ISO 8601 duration and a flow `tr_<key>`.
 */
object BpmnGenerator {
    const val NAMESPACE = "https://protrack.org/bpmn"
    const val SELECTOR_VARIABLE = "protrack_transition"

    private const val BPMN = "http://www.omg.org/spec/BPMN/20100524/MODEL"
    private const val XSI = "http://www.w3.org/2001/XMLSchema-instance"

    fun processKey(model: WorkflowModel): String = "wf_" + model.definitionId.toString().replace("-", "")

    fun toBpmnXml(model: WorkflowModel): String {
        val out = StringWriter()
        val w = XMLOutputFactory.newInstance().createXMLStreamWriter(out)
        w.writeStartDocument("UTF-8", "1.0")
        w.writeStartElement("", "definitions", BPMN)
        w.writeDefaultNamespace(BPMN)
        w.writeNamespace("xsi", XSI)
        w.writeNamespace("protrack", NAMESPACE)
        w.writeAttribute("targetNamespace", NAMESPACE)

        w.writeStartElement(BPMN, "process")
        w.writeAttribute("id", processKey(model))
        w.writeAttribute("isExecutable", "true")

        w.empty("startEvent", "id" to "start")
        w.flow("start_flow", "start", statusId(model.initial.value))

        for (status in model.statuses) {
            val key = status.key.value
            w.writeEmptyElement(BPMN, if (status.isEnd) "endEvent" else "userTask")
            w.writeAttribute("id", statusId(key))
            w.writeAttribute(NAMESPACE, "status", key)

            for (t in model.transitionsFrom(status.key).filter { it.timerAfter != null }) {
                val timerId = "timer_${t.key.value}"
                w.writeStartElement(BPMN, "boundaryEvent")
                w.writeAttribute("id", timerId)
                w.writeAttribute("attachedToRef", statusId(key))
                w.writeAttribute("cancelActivity", "true")
                w.writeStartElement(BPMN, "timerEventDefinition")
                w.writeStartElement(BPMN, "timeDuration")
                w.writeCharacters(t.timerAfter.toString())
                w.writeEndElement()
                w.writeEndElement()
                w.writeEndElement()
                w.flow("tr_${t.key.value}", timerId, statusId(t.to.value))
            }

            val outgoing = model.transitionsFrom(status.key).filter { it.timerAfter == null }
            if (outgoing.isEmpty()) continue
            w.flow("to_gw_$key", statusId(key), "gw_$key")
            w.empty("exclusiveGateway", "id" to "gw_$key")
            for (t in outgoing) {
                w.writeStartElement(BPMN, "sequenceFlow")
                w.writeAttribute("id", "tr_${t.key.value}")
                w.writeAttribute("sourceRef", "gw_$key")
                w.writeAttribute("targetRef", statusId(t.to.value))
                // Flowable rejects a condition on the only flow leaving an exclusive gateway.
                if (outgoing.size > 1) {
                    w.writeStartElement(BPMN, "conditionExpression")
                    w.writeAttribute(XSI, "type", "tFormalExpression")
                    w.writeCharacters("\${$SELECTOR_VARIABLE == '${t.key.value}'}")
                    w.writeEndElement()
                }
                w.writeEndElement()
            }
        }

        w.writeEndElement()
        w.writeEndElement()
        w.writeEndDocument()
        w.close()
        return out.toString()
    }

    private fun statusId(key: String) = "status_$key"

    private fun XMLStreamWriter.empty(
        tag: String,
        vararg attributes: Pair<String, String>,
    ) {
        writeEmptyElement(BPMN, tag)
        attributes.forEach { (name, value) -> writeAttribute(name, value) }
    }

    private fun XMLStreamWriter.flow(
        id: String,
        source: String,
        target: String,
    ) = empty("sequenceFlow", "id" to id, "sourceRef" to source, "targetRef" to target)
}
