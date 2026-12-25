package org.protrack.workflow.internal

/**
 * Ein Element des erzeugten BPMN; Namen stehen samt Präfix, Namensraum-Angaben sind gewöhnliche Attribute. [BpmnGenerator]
 * baut diesen Baum, [BpmnReader] liest ihn und vergleicht. Die Reihenfolge der Attribute zählt beim Vergleich nicht.
 */
internal data class XmlElement(
    val name: String,
    val attributes: Map<String, String> = emptyMap(),
    val children: List<XmlElement> = emptyList(),
    val text: String = "",
) {
    /** Eigener Schreiber: Der aus dem JDK lässt Zeilenumbrüche in Attributen stehen, und beim Lesen würden daraus Leerzeichen. */
    fun writeTo(out: StringBuilder) {
        require(isXmlText(text) && attributes.values.all(::isXmlText)) { "Text contains a character XML 1.0 cannot carry" }
        out.append('<').append(name)
        for ((key, value) in attributes) {
            out.append(' ').append(key).append("=\"")
            escapeAttribute(value, out)
            out.append('"')
        }
        if (children.isEmpty() && text.isEmpty()) {
            out.append("/>")
            return
        }
        out.append('>')
        if (isCdata(text)) out.append(CDATA_START).append(text).append(CDATA_END) else escapeText(text, out)
        children.forEach { it.writeTo(out) }
        out.append("</").append(name).append('>')
    }

    private fun escapeAttribute(
        value: String,
        out: StringBuilder,
    ) {
        for (c in value) {
            when (c) {
                '<' -> out.append("&lt;")
                '&' -> out.append("&amp;")
                '"' -> out.append("&quot;")
                '\t', '\n', '\r' -> out.append("&#").append(c.code).append(';')
                else -> out.append(c)
            }
        }
    }

    private fun escapeText(
        value: String,
        out: StringBuilder,
    ) {
        val hasCdataEnd = CDATA_END in value
        for (c in value) {
            when (c) {
                '<' -> out.append("&lt;")
                '>' -> out.append(if (hasCdataEnd) "&gt;" else ">")
                '&' -> out.append("&amp;")
                '\r' -> out.append("&#13;")
                else -> out.append(c)
            }
        }
    }

    companion object {
        private const val CDATA_START = "<![CDATA["
        private const val CDATA_END = "]]>"

        /**
         * Ob [writeTo] den Text eines Elements als CDATA schreibt. Der Parser des JDK, den auch Flowable nutzt, zählt jedes
         * maskierte Zeichen und bricht ab 100 000 je Datei ab; in CDATA zählt nichts. `]]>` und Wagenrücklauf gehen dort nicht.
         */
        fun isCdata(text: String): Boolean = ('<' in text || '&' in text) && CDATA_END !in text && '\r' !in text
    }
}

/** Ob XML 1.0 jedes Zeichen tragen kann. Halbe Ersatzpaare liefert `codePoints` einzeln, sie fallen in die Lücke ab U+D800. */
internal fun isXmlText(text: String): Boolean =
    text.codePoints().allMatch {
        it == 0x9 || it == 0xA || it == 0xD || it in 0x20..0xD7FF || it in 0xE000..0xFFFD || it in 0x10000..0x10FFFF
    }
