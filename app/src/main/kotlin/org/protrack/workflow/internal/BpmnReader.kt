package org.protrack.workflow.internal

import org.protrack.workflow.StatusCategory
import org.protrack.workflow.StatusDef
import org.protrack.workflow.StatusKey
import org.protrack.workflow.TransitionDef
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.WorkflowModel
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.SAXException
import org.xml.sax.ext.DefaultHandler2
import java.io.StringReader
import java.time.DateTimeException
import java.time.Duration
import java.util.UUID
import javax.xml.XMLConstants
import javax.xml.parsers.SAXParserFactory

/** Die Datei hat nicht die Form, die [BpmnGenerator] schreibt. Die Meldung enthält höchstens einen kurzen Teil des Inhalts. */
class InvalidBpmnException(
    message: String,
    cause: Throwable? = null,
) : RuntimeException(message, cause)

/**
 * Umkehrung von [BpmnGenerator]: liest das Modell aus den Angaben im Namensraum `protrack` (Spec S1-3, 7.1).
 *
 * Name und Kategorie im BPMN sind eine Momentaufnahme vom Speichern der Version. Die heutigen Werte stehen in
 * `workflow_status` und werden später über das Modell gelegt, nicht hier und nicht in der Registry.
 *
 * Angenommen wird nur, was der Generator schreibt: Aus den Angaben entsteht ein Modell, und dessen Datei muss Element für
 * Element der gelesenen gleichen. So kann der Ablauf, den die Engine ausführt, nie von den Angaben abweichen. Egal sind nur
 * die Reihenfolge der Attribute und Schreibweisen, die für XML dasselbe bedeuten.
 *
 * Gespeicherte Versionen sind unveränderlich. Kommt ein neues Format dazu, muss dieser Leser Format 1 weiter lesen, also auch
 * weiter gegen die Form von Format 1 vergleichen.
 */
object BpmnReader {
    private const val MAX_DEPTH = 10
    private const val MAX_SHOWN = 20

    /**
     * [statusIds] ordnet jedem Status-Schlüssel der Datei seine ID zu; weitere Einträge stören nicht.
     * Wirft [InvalidBpmnException] bei allem anderen als einer Datei des Generators für [definitionId].
     */
    fun read(
        xml: String,
        definitionId: UUID,
        versionId: UUID,
        version: Int,
        statusIds: Map<StatusKey, UUID>,
    ): WorkflowModel {
        // Die Länge zuerst: Sie kostet nichts und ist nie größer als die Zahl der Bytes.
        if (xml.length > BpmnGenerator.MAX_BYTES || xml.toByteArray().size > BpmnGenerator.MAX_BYTES) {
            throw InvalidBpmnException("BPMN exceeds ${BpmnGenerator.MAX_BYTES} bytes")
        }
        // Schließt XML 1.1 mit seinen anderen Regeln für Zeichen und Zeilenenden aus.
        if (!xml.startsWith(BpmnGenerator.XML_DECLARATION)) throw InvalidBpmnException("BPMN does not start with the expected declaration")
        val root = parse(xml)
        checkFormat(root)
        val model =
            try {
                modelOf(root, definitionId, versionId, version, statusIds)
            } catch (e: IllegalArgumentException) {
                throw InvalidBpmnException("BPMN describes no valid model", e)
            } catch (e: DateTimeException) {
                throw InvalidBpmnException("BPMN contains an invalid duration", e)
            }
        if (BpmnGenerator.document(model) != root) throw InvalidBpmnException("BPMN differs from the generated form of its model")
        return model
    }

    private fun checkFormat(root: XmlElement) {
        val known = BpmnGenerator.FORMAT
        val format = root.attributes["protrack:format"] ?: throw InvalidBpmnException("BPMN without format, known: $known")
        if (format != known) throw InvalidBpmnException("Unknown BPMN format '${format.take(MAX_SHOWN)}', known: $known")
    }

    private fun modelOf(
        root: XmlElement,
        definitionId: UUID,
        versionId: UUID,
        version: Int,
        statusIds: Map<StatusKey, UUID>,
    ): WorkflowModel {
        val process = root.children.singleOrNull() ?: throw InvalidBpmnException("BPMN must contain exactly one process")
        val details = process.child("extensionElements").children
        val start = process.children.firstOrNull { it.attributes["id"] == "start_flow" } ?: throw InvalidBpmnException("BPMN has no start")
        return WorkflowModel(
            definitionId = definitionId,
            definitionVersionId = versionId,
            version = version,
            initial = StatusKey(start.attribute("targetRef").removePrefix("status_")),
            statuses = details.filter { it.name == "protrack:status" }.map { status(it, statusIds) },
            transitions = details.filter { it.name == "protrack:transition" }.map(::transition),
        )
    }

    private fun status(
        element: XmlElement,
        ids: Map<StatusKey, UUID>,
    ): StatusDef {
        val key = StatusKey(element.attribute("protrack:key"))
        return StatusDef(
            id = ids[key] ?: throw InvalidBpmnException("Status ${key.value} has no id"),
            key = key,
            category = StatusCategory.valueOf(element.attribute("protrack:category").uppercase()),
            isEnd = element.attribute("protrack:end") == "true",
            name = element.attribute("protrack:name"),
        )
    }

    private fun transition(element: XmlElement) =
        TransitionDef(
            key = TransitionKey(element.attribute("protrack:key")),
            from = StatusKey(element.attribute("protrack:from")),
            to = StatusKey(element.attribute("protrack:to")),
            condition = element.children.firstOrNull { it.name == "protrack:condition" }?.text,
            timerAfter = element.attributes["protrack:timer"]?.let(Duration::parse),
            name = element.attribute("protrack:name"),
        )

    private fun XmlElement.child(name: String) =
        children.firstOrNull { it.name == name } ?: throw InvalidBpmnException("BPMN has no element $name")

    private fun XmlElement.attribute(name: String) =
        attributes[name] ?: throw InvalidBpmnException("BPMN has an element without attribute $name")

    /** Der Parser des JDK, unabhängig vom Klassenpfad; ohne Namensräume, denn verglichen werden die Namen samt Präfix. */
    private fun parse(xml: String): XmlElement {
        val factory = SAXParserFactory.newDefaultInstance()
        factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
        // Ohne DTD gibt es keine eigenen Entitäten; die übrigen Schalter sind die zweite Sperre.
        factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
        factory.setFeature("http://xml.org/sax/features/external-general-entities", false)
        factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false)
        factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false)
        val handler = TreeHandler()
        val parser = factory.newSAXParser()
        parser.setProperty("http://xml.org/sax/properties/lexical-handler", handler)
        try {
            parser.parse(InputSource(StringReader(xml)), handler)
        } catch (e: SAXException) {
            throw InvalidBpmnException("BPMN is not acceptable XML", e)
        }
        return handler.root ?: throw InvalidBpmnException("BPMN is empty")
    }

    private class TreeHandler : DefaultHandler2() {
        private class Open(
            val name: String,
            val attributes: Map<String, String>,
        ) {
            val children = ArrayList<XmlElement>()
            val text = StringBuilder()
            var cdata = false
        }

        private val open = ArrayDeque<Open>()
        var root: XmlElement? = null
            private set

        override fun startElement(
            uri: String?,
            localName: String?,
            qName: String,
            attributes: Attributes,
        ) {
            if (open.size >= MAX_DEPTH) throw SAXException("nested too deeply")
            open.addLast(Open(qName, (0 until attributes.length).associate { attributes.getQName(it) to attributes.getValue(it) }))
        }

        override fun endElement(
            uri: String?,
            localName: String?,
            qName: String,
        ) {
            val done = open.removeLast()
            val element = XmlElement(done.name, done.attributes, done.children, done.text.toString())
            if (done.cdata != XmlElement.isCdata(element.text)) throw SAXException("unexpected spelling of a text")
            val parent = open.lastOrNull()
            if (parent == null) root = element else parent.children += element
        }

        override fun characters(
            ch: CharArray,
            start: Int,
            length: Int,
        ) {
            open.last().text.append(ch, start, length)
        }

        override fun comment(
            ch: CharArray,
            start: Int,
            length: Int,
        ): Unit = throw SAXException("comment")

        override fun startCDATA() {
            open.last().cdata = true
        }

        override fun processingInstruction(
            target: String?,
            data: String?,
        ): Unit = throw SAXException("processing instruction")

        override fun resolveEntity(
            name: String?,
            publicId: String?,
            baseURI: String?,
            systemId: String?,
        ): InputSource = throw SAXException("external entity")
    }
}
