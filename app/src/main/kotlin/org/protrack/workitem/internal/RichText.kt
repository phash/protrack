package org.protrack.workitem.internal

import org.commonmark.Extension
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension
import org.commonmark.ext.gfm.tables.TableCell
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.internal.InlineParserImpl
import org.commonmark.node.AbstractVisitor
import org.commonmark.node.Image
import org.commonmark.node.Link
import org.commonmark.node.Node
import org.commonmark.node.SoftLineBreak
import org.commonmark.node.Text
import org.commonmark.parser.InlineParser
import org.commonmark.parser.Parser
import org.commonmark.parser.SourceLines
import org.commonmark.renderer.html.HtmlRenderer
import org.owasp.html.HtmlPolicyBuilder
import org.owasp.html.PolicyFactory
import org.springframework.stereotype.Component

/**
 * Wandelt Markdown (CommonMark mit Tabellen und Durchstreichen) in bereinigtes HTML um (Spec S1-2a 7.6). Zustandslos und
 * threadsicher.
 *
 * Die Eingabe gilt als feindlich. Rohes HTML wird schon beim Umwandeln zu Text; was erlaubt ist, entscheidet danach allein
 * die Positivliste [POLICY]. Die Grenzen im Begleitobjekt halten Stapeltiefe, Laufzeit und Größe des Ergebnisses klein. Was
 * über einer Grenze liegt, wird nicht abgelehnt, sondern bleibt als Text ohne die betreffende Formatierung stehen.
 */
@Component
class RichText {
    fun render(markdown: String): String {
        val document =
            try {
                WITH_TABLES.parse(markdown)
            } catch (e: TooManyTableCells) {
                WITHOUT_TABLES.parse(markdown)
            }
        document.accept(LinkFilter(budget = markdown.length + MAX_REPEATED_TARGET_CHARS))
        return POLICY.sanitize(RENDERER.render(document))
    }

    /** Eigener Typ ohne Stapelspur, damit `render` nur diesen Fall abfängt. */
    private class TooManyTableCells : RuntimeException(null, null, false, false)

    /**
     * Begrenzt, was der Inline-Parser von commonmark an Arbeit bekommt; commonmark legt je Dokument genau eine Instanz an.
     *
     * - Kurze Tabellenzeilen werden auf die Spaltenzahl des Kopfs aufgefüllt; ohne Grenze entstehen aus 100 000 Zeichen
     *   Hunderte Millionen Zellen.
     * - Offene Klammern und Hervorhebungszeichen werden bei jedem Link und jedem Schlusszeichen erneut durchlaufen; die Zeit
     *   wächst quadratisch mit ihrer Zahl im selben Absatz.
     */
    private class BoundedInlineParser(
        private val delegate: InlineParser,
    ) : InlineParser {
        private var cells = 0

        override fun parse(
            lines: SourceLines,
            node: Node,
        ) {
            if (node is TableCell && ++cells > MAX_TABLE_CELLS) throw TooManyTableCells()
            if (lines.lines.sumOf { line -> line.content.count { it in INLINE_MARKERS } } <= MAX_INLINE_MARKERS) {
                delegate.parse(lines, node)
            } else {
                lines.lines.forEachIndexed { index, line ->
                    if (index > 0) node.appendChild(SoftLineBreak())
                    node.appendChild(Text(line.content.toString()))
                }
            }
        }
    }

    /**
     * Entfernt Bilder und Linktitel und begrenzt die Summe der Linkziele: Ein langes, einmal definiertes Ziel ließe sich
     * sonst mit `[a][a][a]…` tausendfach in das Ergebnis schreiben. [budget] deckt jedes ausgeschriebene Ziel; darüber
     * bleibt vom Link der Text.
     */
    private class LinkFilter(
        private var budget: Int,
    ) : AbstractVisitor() {
        override fun visit(image: Image) = image.unlink()

        override fun visit(link: Link) {
            visitChildren(link)
            link.title = null
            if (link.destination.length <= budget) {
                budget -= link.destination.length
                return
            }
            while (true) link.insertBefore(link.firstChild ?: break)
            link.unlink()
        }
    }

    companion object {
        /** Version der Umwandlung, gespeichert als `render_version`; steigt mit jeder Änderung des Ergebnisses. */
        const val VERSION: Short = 1

        /** Tiefste Schachtelung von Zitaten und Listen; eine Listenebene zählt doppelt (Liste und Eintrag). */
        const val MAX_BLOCK_DEPTH = 100

        /** Tiefste Schachtelung von Hervorhebungen und Links in einem Absatz. */
        const val MAX_INLINE_DEPTH = 100

        /** Tabellenzellen im ganzen Text, aufgefüllte eingeschlossen; darüber bleiben alle Tabellen Text. */
        const val MAX_TABLE_CELLS = 10_000

        /** Zeichen aus [INLINE_MARKERS] in einem Absatz, einer Überschrift oder Zelle; darüber bleibt dieser Block Text. */
        const val MAX_INLINE_MARKERS = 5_000

        /** Zeichen, die mehrfach verwendete Linkziele über die Länge des Markdowns hinaus belegen dürfen. */
        const val MAX_REPEATED_TARGET_CHARS = 100_000

        private const val INLINE_MARKERS = "[*_~"

        private val STRIKETHROUGH = StrikethroughExtension.create()
        private val TABLES = TablesExtension.create()

        private val WITH_TABLES = parser(TABLES, STRIKETHROUGH)
        private val WITHOUT_TABLES = parser(STRIKETHROUGH)
        private val RENDERER =
            HtmlRenderer
                .builder()
                .extensions(listOf(TABLES, STRIKETHROUGH))
                .escapeHtml(true)
                .build()

        /** Nur Ziele mit ausgeschriebenem Schema; relative Ziele (`/…`, `//host`) ließe der Protokollfilter allein durch. */
        private val LINK_TARGET = Regex("(?:https?://|mailto:).*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

        /** Positivliste aus Spec 7.6; `start` hält die Zählung nummerierter Listen, die nicht bei 1 beginnen. */
        private val POLICY: PolicyFactory =
            HtmlPolicyBuilder()
                .allowElements("p", "br", "hr", "h1", "h2", "h3", "h4", "h5", "h6")
                .allowElements("em", "strong", "del", "code", "pre", "blockquote")
                .allowElements("ul", "ol", "li")
                .allowElements("table", "thead", "tbody", "tr", "th", "td")
                .allowElements("a")
                .allowUrlProtocols("http", "https", "mailto")
                .allowAttributes("href")
                .matching(LINK_TARGET.toPattern())
                .onElements("a")
                .requireRelsOnLinks("nofollow", "noopener", "noreferrer")
                .allowAttributes("start")
                .matching(Regex("[0-9]{1,9}").toPattern())
                .onElements("ol")
                .toFactory()

        private fun parser(vararg extensions: Extension): Parser =
            Parser
                .builder()
                .extensions(extensions.asList())
                .maxOpenBlockParsers(MAX_BLOCK_DEPTH)
                .maxInlineNesting(MAX_INLINE_DEPTH)
                .inlineParserFactory { context -> BoundedInlineParser(InlineParserImpl(context)) }
                .build()
    }
}
