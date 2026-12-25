package org.protrack.workflow.internal

import org.protrack.workflow.StatusDef
import org.protrack.workflow.TransitionDef
import org.protrack.workflow.WorkflowModel

/**
 * Generates BPMN 2.0 XML for Flowable from a [WorkflowModel] (concept 5.1, 5.4).
 *
 * The file is the source of structure, order, transitions and conditions of a version (S1-3): `extensionElements` of the
 * process list all statuses and transitions in the order of the model, in the namespace `protrack`. The engine does not
 * evaluate them. Name and category of a status are only a snapshot from the time of saving; `workflow_status` holds the
 * current values. The condition is an element, because only text can do without escaped characters, and the XML parser
 * limits their number (see [XmlElement]). [BpmnReader] reads all of it back and compares the exact text. Stored versions
 * never change, so a change of the output needs a new [FORMAT], and the reader must keep reading the old ones.
 *
 * Conditions of transitions never become an expression; the only expression is the selector
 * `${protrack_transition == '<key>'}` on each flow leaving a status gateway with more than one flow; the only flow
 * leaving a gateway has no condition. A transition with `timerAfter` is an
 * interrupting boundary timer `timer_<key>` on its source status with the fixed ISO 8601 duration and a flow `tr_<key>`.
 */
object BpmnGenerator {
    const val NAMESPACE = "https://protrack.org/bpmn"
    const val SELECTOR_VARIABLE = "protrack_transition"

    /** Value of `protrack:format` on the root element. */
    const val FORMAT = "1"

    /** Upper limit of a file in bytes (UTF-8), for writing and reading. The largest allowed model stays below it. */
    const val MAX_BYTES = 1_000_000

    internal const val XML_DECLARATION = """<?xml version="1.0" encoding="UTF-8"?>"""

    private const val BPMN = "http://www.omg.org/spec/BPMN/20100524/MODEL"
    private const val XSI = "http://www.w3.org/2001/XMLSchema-instance"

    fun processKey(model: WorkflowModel): String = "wf_" + model.definitionId.toString().replace("-", "")

    /** Throws [IllegalArgumentException] if a text has a character XML cannot carry or the file exceeds [MAX_BYTES]. */
    fun toBpmnXml(model: WorkflowModel): String {
        val xml = StringBuilder(XML_DECLARATION).also { document(model).writeTo(it) }.toString()
        require(xml.toByteArray().size <= MAX_BYTES) { "BPMN of workflow version ${model.definitionVersionId} exceeds $MAX_BYTES bytes" }
        return xml
    }

    private fun document(model: WorkflowModel): XmlElement {
        val process =
            element(
                "process",
                "id" to processKey(model),
                "isExecutable" to "true",
                children =
                    buildList {
                        add(XmlElement("extensionElements", children = model.statuses.map(::details) + model.transitions.map(::details)))
                        add(element("startEvent", "id" to "start"))
                        add(flow("start_flow", "start", statusId(model.initial.value)))
                        val transitions = model.transitions.groupBy { it.from }
                        for (status in model.statuses) addStatus(status, transitions[status.key].orEmpty())
                    },
            )
        return element(
            "definitions",
            "xmlns" to BPMN,
            "xmlns:xsi" to XSI,
            "xmlns:protrack" to NAMESPACE,
            "targetNamespace" to NAMESPACE,
            "protrack:format" to FORMAT,
            children = listOf(process),
        )
    }

    private fun details(status: StatusDef) =
        element(
            "protrack:status",
            "protrack:key" to status.key.value,
            "protrack:name" to status.name,
            "protrack:category" to status.category.name.lowercase(),
            "protrack:end" to status.isEnd.toString(),
        )

    private fun details(transition: TransitionDef) =
        XmlElement(
            "protrack:transition",
            buildMap {
                put("protrack:key", transition.key.value)
                put("protrack:name", transition.name)
                put("protrack:from", transition.from.value)
                put("protrack:to", transition.to.value)
                transition.timerAfter?.let { put("protrack:timer", it.toString()) }
            },
            children = listOfNotNull(transition.condition?.let { XmlElement("protrack:condition", text = it) }),
        )

    private fun MutableList<XmlElement>.addStatus(
        status: StatusDef,
        transitions: List<TransitionDef>,
    ) {
        val key = status.key.value
        add(element(if (status.isEnd) "endEvent" else "userTask", "id" to statusId(key), "protrack:status" to key))

        val (timed, outgoing) = transitions.partition { it.timerAfter != null }
        for (t in timed) {
            val timerId = "timer_${t.key.value}"
            val duration = XmlElement("timeDuration", text = t.timerAfter.toString())
            add(
                element(
                    "boundaryEvent",
                    "id" to timerId,
                    "attachedToRef" to statusId(key),
                    "cancelActivity" to "true",
                    children = listOf(XmlElement("timerEventDefinition", children = listOf(duration))),
                ),
            )
            add(flow("tr_${t.key.value}", timerId, statusId(t.to.value)))
        }

        if (outgoing.isEmpty()) return
        add(flow("to_gw_$key", statusId(key), "gw_$key"))
        add(element("exclusiveGateway", "id" to "gw_$key"))
        for (t in outgoing) {
            // Flowable rejects a condition on the only flow leaving an exclusive gateway.
            val selector = if (outgoing.size > 1) listOf(selector(t)) else emptyList()
            add(flow("tr_${t.key.value}", "gw_$key", statusId(t.to.value), selector))
        }
    }

    private fun selector(transition: TransitionDef) =
        XmlElement(
            "conditionExpression",
            mapOf("xsi:type" to "tFormalExpression"),
            text = "\${$SELECTOR_VARIABLE == '${transition.key.value}'}",
        )

    private fun statusId(key: String) = "status_$key"

    private fun element(
        name: String,
        vararg attributes: Pair<String, String>,
        children: List<XmlElement> = emptyList(),
    ) = XmlElement(name, mapOf(*attributes), children)

    private fun flow(
        id: String,
        source: String,
        target: String,
        children: List<XmlElement> = emptyList(),
    ) = element("sequenceFlow", "id" to id, "sourceRef" to source, "targetRef" to target, children = children)
}
