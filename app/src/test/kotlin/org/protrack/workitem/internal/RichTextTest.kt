package org.protrack.workitem.internal

import org.assertj.core.api.Assertions.assertThat
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertTimeoutPreemptively
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.Arguments.arguments
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.MethodSource
import java.time.Duration
import java.util.concurrent.Callable
import java.util.concurrent.Executors

class RichTextTest {
    private val richText = RichText()

    @ParameterizedTest(name = "{0}")
    @MethodSource("elements")
    fun `allowed elements`(
        markdown: String,
        html: String,
    ) {
        assertThat(richText.render(markdown).trim()).isEqualTo(html)
        assertThat(violations(html)).isEmpty()
    }

    @ParameterizedTest
    @CsvSource("http://a.example/x", "https://a.example/x", "HTTPS://a.example/x", "mailto:a.b")
    fun `links with an allowed scheme get rel`(target: String) {
        val link = body(richText.render("[x]($target)")).select("a").single()
        assertThat(link.attr("href")).isEqualTo(target)
        assertThat(link.attr("rel")).isEqualTo(REL)
        assertThat(link.text()).isEqualTo("x")
    }

    @Test
    fun `autolinks and reference links get rel`() {
        val links = body(richText.render("<https://a.example/> <a@b.example> [r]\n\n[r]: http://c.example")).select("a")
        assertThat(links.map { it.attr("href") }).containsExactly("https://a.example/", "mailto:a@b.example", "http://c.example")
        assertThat(links.map { it.attr("rel") }).containsOnly(REL)
    }

    @Test
    fun `a link with another target keeps only its text`() {
        listOf("javascript:alert(1)", "/logout", "//evil.example", "ftp://a.example", "#top").forEach { target ->
            assertThat(richText.render("vor [Text]($target) nach").trim()).`as`(target).isEqualTo("<p>vor Text nach</p>")
        }
    }

    @Test
    fun `images are dropped`() {
        assertThat(richText.render("a ![alt](https://a.example/p.png) b").trim()).isEqualTo("<p>a  b</p>")
        assertThat(richText.render("a ![alt][r] b\n\n[r]: https://a.example/p.png").trim()).isEqualTo("<p>a  b</p>")
    }

    @Test
    fun `an image in a link leaves its alternative text, a link without visible text is dropped`() {
        val link = "<a href=\"https://e.x\" rel=\"$REL\">"
        assertThat(richText.render("[![Bau *ok*](https://e/i)](https://e.x)").trim()).isEqualTo("<p>${link}Bau <em>ok</em></a></p>")
        listOf("[![](https://e/i)](https://e.x)", "[](https://e.x)", "[&nbsp;](https://e.x)", "[*![&#8203;](i)*](https://e.x)").forEach {
            assertThat(body(richText.render("vor $it nach")).select("a")).`as`(it).isEmpty()
        }
    }

    /** Der Sanitizer entfernt diese Zeichen erst nach dem Umwandeln. */
    @Test
    fun `a link whose text the sanitizer removes is dropped`() {
        val control = "\u0001"
        listOf("&#1;", control, "`$control`", "*`$control`*", "&#127;", "&#xFFFE;", "&#x1FFFF;", "`\u200B`", "![&#1;](i)").forEach {
            assertThat(body(richText.render("vor [$it](https://e.x) nach")).select("a")).`as`(it).isEmpty()
        }
        listOf("a&#1;", "`a$control`", "&#x1F600;", "`\uD83D\uDE00`").forEach {
            assertThat(body(richText.render("vor [$it](https://e.x) nach")).select("a")).`as`(it).hasSize(1)
        }
    }

    @Test
    fun `a link in a link becomes its text`() {
        val link = "<a href=\"https://d.x\" rel=\"$REL\">"
        mapOf(
            "[<https://b.x>](https://d.x)" to "${link}https://b.x</a>",
            "[a *<https://b.x>* c](https://d.x)" to "${link}a <em>https://b.x</em> c</a>",
            "[a <https://b.x> ![alt](i) c](https://d.x)" to "${link}a https://b.x alt c</a>",
            "[<https://b.x>](/x)" to "https://b.x",
            "[<https://b.x>](https://d.x) ![alt](i)[r](https://d.x)" to "${link}https://b.x</a> ${link}r</a>",
        ).forEach { (markdown, html) ->
            assertThat(richText.render(markdown).trim()).`as`(markdown).isEqualTo("<p>$html</p>")
        }
    }

    @Test
    fun `raw html is shown as text`() {
        val html = "<b onclick=\"x\">fett</b>"
        assertThat(body(richText.render("a $html")).text()).isEqualTo("a $html")
        assertThat(body(richText.render("<div>\n$html\n</div>")).wholeText()).contains(html)
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("attacks")
    fun `attacks leave only allowed elements and attributes`(
        name: String,
        markdown: String,
        text: String?,
    ) {
        val html = richText.render(markdown)
        assertThat(violations(html)).`as`("%s: %s", name, html).isEmpty()
        if (text != null) assertThat(body(html).text()).isEqualTo(text)
    }

    @Test
    fun `attack corpus has at least 25 entries`() {
        assertThat(attacks()).hasSizeGreaterThanOrEqualTo(25)
        assertThat(attacks().count { it.get()[2] != null }).isGreaterThanOrEqualTo(25)
    }

    /** Gegenprobe: Die Prüfung am Baum erkennt, was die Angriffe erreichen wollen. */
    @ParameterizedTest
    @CsvSource(
        delimiter = '|',
        value = [
            "<script>x</script>",
            "<p onclick=x>a</p>",
            "<p style=x>a</p>",
            "<img src=x>",
            "<svg></svg>",
            "<a href=javascript:x rel='nofollow noopener noreferrer'>a</a>",
            "<a href=//evil.example rel='nofollow noopener noreferrer'>a</a>",
            "<a href=https://a.example>a</a>",
            "<ol start=x></ol>",
        ],
    )
    fun `tree check finds violations`(html: String) {
        assertThat(violations(html)).isNotEmpty()
    }

    /** Je 100 000 Zeichen; begrenzt sind Tiefe, Laufzeit und Größe des Ergebnisses (Vervielfachung über Verweise und Tabellen). */
    @ParameterizedTest(name = "{0}")
    @MethodSource("hostileShapes")
    fun `hostile input of full length stays fast, shallow and small`(
        name: String,
        markdown: String,
    ) {
        assertThat(markdown.length).`as`(name).isBetween(90_000, 100_000)
        val html = assertTimeoutPreemptively<String>(Duration.ofSeconds(5)) { richText.render(markdown) }
        assertThat(html.length).isLessThan(3_000_000)
        assertThat(violations(html)).isEmpty()
    }

    @Test
    fun `nesting beyond the limit becomes text and nothing is lost`() {
        val html = body(richText.render(">".repeat(RichText.MAX_BLOCK_DEPTH + 50) + " Ende"))
        assertThat(html.select("blockquote")).hasSize(RichText.MAX_BLOCK_DEPTH)
        assertThat(html.text()).isEqualTo(">".repeat(50) + " Ende")
    }

    @Test
    fun `reference links beyond the limit keep their text, written out targets stay links`() {
        val target = "https://a.example/".padEnd(10_000, 'x')
        val html = body(richText.render("[r] ".repeat(100) + "[i]($target)\n\n[r]: $target"))
        assertThat(html.select("a").map { it.text() }).isEqualTo(List(1 + RichText.MAX_REPEATED_TARGET_CHARS / 10_000) { "r" } + "i")
        assertThat(html.text()).isEqualTo("r ".repeat(100) + "i")
    }

    @Test
    fun `reference names are found up to 999 characters`() {
        fun links(length: Int) = "ß".repeat(length).let { body(richText.render("[$it]\n\n[$it]: https://a.example")).select("a") }
        assertThat(links(999)).hasSize(1)
        assertThat(links(1_000)).isEmpty()
        assertThat(body(richText.render("[a!\\[b]\n\n[a!\\[b]: https://a.example")).select("a")).hasSize(1)
    }

    @Test
    fun `tables beyond the cell limit are shown as text`() {
        val row = "|a|b|c|d|e|f|g|h|i|j|\n"
        val head = row + "|-".repeat(10) + "|\n"
        val rows = RichText.MAX_TABLE_CELLS / 10 - 1
        assertThat(body(richText.render(head + row.repeat(rows))).select("td, th")).hasSize(RichText.MAX_TABLE_CELLS)

        val one = body(richText.render(head + row.repeat(rows + 1)))
        assertThat(one.select("table")).isEmpty()
        assertThat(one.text()).startsWith("|a|b|c|").endsWith("|h|i|j|")

        val half = head + row.repeat(rows / 2 + 1) + "\n"
        assertThat(body(richText.render(half + half)).select("table")).isEmpty()
    }

    @Test
    fun `a paragraph beyond the marker limit is shown as text, the others keep their format`() {
        val paragraph = "[a](https://a.example)\n".repeat(RichText.MAX_INLINE_MARKERS)
        assertThat(body(richText.render(paragraph)).select("a")).hasSize(RichText.MAX_INLINE_MARKERS)

        val html = body(richText.render("$paragraph[\n\n*b*"))
        assertThat(html.select("a")).isEmpty()
        assertThat(html.select("p").first()!!.wholeText()).isEqualTo("$paragraph[")
        assertThat(html.select("em").text()).isEqualTo("b")
    }

    @Test
    fun `a paragraph with too many images for its lines is shown as text`() {
        val lines = (RichText.MAX_IMAGES_TIMES_LINES / 1_000).toInt()

        fun paragraph(lines: Int) = "![x](i)".repeat(1_000) + "\na".repeat(lines - 1)
        assertThat(body(richText.render(paragraph(lines))).text()).startsWith("a a")
        assertThat(body(richText.render(paragraph(lines + 1))).text()).startsWith("![x](i)![x](i)")
    }

    @Test
    fun `render is safe for concurrent use`() {
        val markdown = attacks().joinToString("\n\n") { it.get()[1] as String }
        val expected = richText.render(markdown)
        Executors.newFixedThreadPool(8).use { pool ->
            val results = pool.invokeAll(List(64) { Callable { richText.render(markdown) } }).map { it.get() }
            assertThat(results).containsOnly(expected)
        }
    }

    companion object {
        private const val REL = "nofollow noopener noreferrer"
        private const val LENGTH = 100_000

        private val ALLOWED: Map<String, Set<String>> =
            (
                "p br h1 h2 h3 h4 h5 h6 em strong del code pre blockquote ul li table thead tbody tr th td hr".split(' ').associateWith {
                    emptySet<String>()
                }
            ) + mapOf("a" to setOf("href", "rel"), "ol" to setOf("start"))
        private val TARGET = Regex("(?:https?://|mailto:).*", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

        private fun body(html: String): Element = Jsoup.parse(html).body()

        /** Alles im geparsten Baum, auch in `head`, das nicht auf der Positivliste steht. */
        private fun violations(html: String): List<String> {
            val document = Jsoup.parse(html)
            val elements = document.head().allElements.drop(1) + document.body().allElements.drop(1)
            return document.body().attributes().map { "body ${it.key}" } +
                elements.flatMap { element ->
                    val allowed = ALLOWED[element.normalName()] ?: return@flatMap listOf(element.normalName())
                    element.attributes().filter { it.key !in allowed }.map { "${element.normalName()} ${it.key}" } +
                        listOfNotNull(
                            "a href ${element.attr("href")}".takeIf {
                                element.normalName() == "a" && !TARGET.matches(element.attr("href"))
                            },
                            "a rel ${element.attr("rel")}".takeIf { element.normalName() == "a" && element.attr("rel") != REL },
                            "ol start".takeIf { element.hasAttr("start") && !Regex("[0-9]{1,9}").matches(element.attr("start")) },
                        )
                }
        }

        @JvmStatic
        fun elements(): List<Arguments> =
            listOf(
                arguments("Absatz", "<p>Absatz</p>"),
                arguments("eins  \nzwei", "<p>eins<br />\nzwei</p>"),
                arguments("eins\nzwei", "<p>eins\nzwei</p>"),
                arguments("*a* **b** ~~c~~ `d`", "<p><em>a</em> <strong>b</strong> <del>c</del> <code>d</code></p>"),
                arguments("```kotlin\nval a = 1 < 2\n```", "<pre><code>val a &#61; 1 &lt; 2\n</code></pre>"),
                arguments("> Zitat", "<blockquote>\n<p>Zitat</p>\n</blockquote>"),
                arguments("- a\n- b", "<ul><li>a</li><li>b</li></ul>"),
                arguments("1. a\n2. b", "<ol><li>a</li><li>b</li></ol>"),
                arguments("3. a", "<ol start=\"3\"><li>a</li></ol>"),
                arguments("a\n\n---\n\nb", "<p>a</p>\n<hr />\n<p>b</p>"),
                arguments(
                    "|a|b|\n|:-|-:|\n|c|d|",
                    "<table><thead><tr><th>a</th><th>b</th></tr></thead>" +
                        "<tbody><tr><td>c</td><td>d</td></tr></tbody></table>",
                ),
                arguments(
                    "[x](https://a.example 'Titel')",
                    "<p><a href=\"https://a.example\" rel=\"nofollow noopener noreferrer\">x</a></p>",
                ),
                arguments("", ""),
            ) + (1..6).map { arguments("#".repeat(it) + " T", "<h$it>T</h$it>") }

        @JvmStatic
        fun attacks(): List<Arguments> =
            RichTextTest::class.java
                .getResource("/richtext-attacks.tsv")!!
                .readText()
                .lines()
                .filter { it.isNotBlank() && !it.startsWith("#") }
                .map { line ->
                    val fields = line.split('\t')
                    arguments(fields[0], unescape(fields[1]), fields.getOrNull(2))
                }

        private fun unescape(text: String) =
            Regex("""\\(?:u([0-9A-Fa-f]{4})|([nt\\]))""").replace(text) {
                val code = it.groupValues[1]
                when {
                    code.isNotEmpty() -> code.toInt(16).toChar().toString()
                    it.groupValues[2] == "n" -> "\n"
                    it.groupValues[2] == "t" -> "\t"
                    else -> "\\"
                }
            }

        private fun fill(unit: String) = unit.repeat(LENGTH / unit.length)

        /** Je Zeile eine Einrückung tiefer, bis [LENGTH] erreicht ist. */
        private fun stairs(marker: String) =
            buildString {
                var depth = 0
                while (true) {
                    val line = "  ".repeat(depth++) + marker + " x\n"
                    if (length + line.length > LENGTH) break
                    append(line)
                }
            }

        /** [count] öffnende Klammern, Füllung, ebenso viele schließende; zusammen [LENGTH] Zeichen. */
        private fun nested(
            open: String,
            count: Int,
            filler: String,
        ) = open.repeat(count) + filler.repeat((LENGTH - count * (open.length + 1)) / filler.length) + "]".repeat(count)

        /** Knapp unter jeder Grenze, wo sie noch nicht greift; Füllung auch mit Zeichen, deren Großschreibung länger ist (ß). */
        private fun belowLimits(): List<Pair<String, String>> {
            val markers = RichText.MAX_INLINE_MARKERS - 1
            val columns = 99
            val rows = RichText.MAX_TABLE_CELLS / columns - 1
            val head = "|ß".repeat(columns) + "|\n" + "|-".repeat(columns) + "|\n"
            val cell = "ß".repeat((LENGTH - head.length) / (rows * columns) - 1)
            return listOf("![", "[").flatMap { open ->
                listOf("a", "ß", "Ж", "ß\n", "\\", "&").map { filler ->
                    "nested $open around ${filler.trim()}${if ('\n' in filler) " lines" else ""}" to nested(open, markers, filler)
                }
            } +
                listOf("*", "_", "~~", "*_").flatMap { marker ->
                    val count = markers / marker.length
                    val filler = "ß".repeat((LENGTH - count * marker.length) / count)
                    listOf(
                        "$marker opening" to (" $marker" + filler.drop(1)).repeat(count),
                        "$marker around ß" to
                            marker.repeat(count / 2) + "ß".repeat(LENGTH - markers) + marker.repeat(count / 2),
                        "$marker opening then closing" to
                            (" $marker" + filler.drop(1)).repeat(count / 2) + (filler.drop(1) + "$marker ").repeat(count / 2),
                    )
                } +
                listOf(
                    "many images around many lines, several paragraphs" to
                        fill("![".repeat(1_414) + "ß\n".repeat(1_413) + "]".repeat(1_414) + "\n\n"),
                    "most images around fewer lines" to
                        ("![".repeat(markers) + "ß\n".repeat(399) + "]".repeat(markers) + "\n\n").let {
                            it + fill("ß").drop(it.length)
                        },
                    "single pair around ß" to "[" + "ß".repeat(LENGTH - 2) + "]",
                    "open brackets before links with ß" to
                        ("[".repeat(markers / 2) + "[ß](ß)".repeat(markers / 2)).let { it + "ß".repeat(LENGTH - it.length) },
                    "open images before links with ß" to
                        ("![".repeat(markers / 2) + "[ß](ß)".repeat(markers / 2)).let { it + "ß".repeat(LENGTH - it.length) },
                    "names of up to 999 characters" to
                        fill("![".repeat(111) + "ß".repeat(666) + "]".repeat(111) + "\n\n"),
                    "definitions with names of 999 characters" to
                        (100..195).joinToString("") { "[$it" + "ß".repeat(996) + "]: ß\n" } + "ß".repeat(3_000),
                    "table cells with ß" to head + ("|$cell".repeat(columns) + "|\n").repeat(rows),
                    "table cells with nested images" to
                        head + ("|" + "![".repeat(40) + "ß".repeat(800) + "]".repeat(40) + "\n").repeat(rows),
                    "deepest quotes with ß" to fill(">".repeat(RichText.MAX_BLOCK_DEPTH) + "ß\n\n"),
                    "deepest lists with ß" to
                        fill("- ".repeat(RichText.MAX_BLOCK_DEPTH / 2) + "ß\n\n***\n"),
                    "deepest emphasis with ß" to
                        fill("*ß ".repeat(RichText.MAX_INLINE_DEPTH) + " ß*".repeat(RichText.MAX_INLINE_DEPTH) + "\n\n"),
                    "repeated target with ß" to
                        ("[ß]: http://" + "ß".repeat(989) + "\n\n" + "[ß]".repeat(100) + "\n\n").let {
                            it + fill("ß").drop(it.length)
                        },
                    "one long target used twice" to "[ß]: http://" + "ß".repeat(LENGTH - 22) + "\n\n[ß][ß]",
                    "one long title" to "[ß](http://ß '" + "ß".repeat(LENGTH - 20) + "')",
                    "one long code info" to "```" + "ß".repeat(LENGTH - 4),
                )
        }

        private fun wideTable(columns: Int): String {
            val head = "|a".repeat(columns) + "|\n" + "|-".repeat(columns) + "|\n"
            return head + "|x\n".repeat((LENGTH - head.length) / 3)
        }

        @JvmStatic
        fun hostileShapes(): List<Arguments> {
            val half = LENGTH / 2
            return listOf(
                "quotes on one line" to fill(">"),
                "quotes with spaces" to fill("> "),
                "bullets on one line" to fill("- "),
                "numbers on one line" to fill("1. "),
                "quotes and lists mixed" to fill("> - 1. "),
                "nested lists by indentation" to stairs("-"),
                "many deep quote lines" to fill(">".repeat(100) + "a\n"),
                "deep quote reopened" to fill(">".repeat(100) + "a\n\n"),
                "blank lines in a deep list" to "- ".repeat(50) + "a" + "\n".repeat(LENGTH - 101),
                "emphasis" to "*".repeat(half - 1) + "a" + "*".repeat(half - 1),
                "underscores" to "_".repeat(half - 1) + "a" + "_".repeat(half - 1),
                "strikethrough" to fill("~~a "),
                "unclosed emphasis" to fill("*a "),
                "alternating delimiters" to fill("*a_ "),
                "alternating closers" to fill("a**b_c* "),
                "open brackets" to fill("["),
                "open images" to fill("!["),
                "bracket pairs" to "[".repeat(half) + "]".repeat(half),
                "nested images" to "![".repeat(16_000) + "x" + "](u)".repeat(16_000),
                "open brackets before links" to "[".repeat(half) + "[a](b)".repeat(half / 6),
                "link with open target" to fill("[a](b"),
                "link with open angle target" to fill("[a](<b"),
                "link with open title" to fill("[a](b (c "),
                "backslash brackets" to fill("[\\"),
                "parentheses in target" to "[a](" + "(".repeat(LENGTH - 10) + ")",
                "open tags" to fill("<a "),
                "open tag with attributes" to fill("<a b=\"c "),
                "open comments" to fill("a<!--"),
                "open processing instructions" to fill("a<?"),
                "open declarations" to fill("a<!A "),
                "open cdata" to fill("a<![CDATA["),
                "less-than" to fill("<"),
                "backticks of growing length" to (1..440).joinToString(" ") { "`".repeat(it) }.take(LENGTH),
                "backticks single" to fill("`a``"),
                "ampersands" to fill("&"),
                "entities" to fill("&#38;"),
                "quotes to encode" to fill("\""),
                "template braces" to fill("{"),
                "definitions" to (1..8_000).joinToString("") { "[$it]: /u\n" }.let { it + "a".repeat(LENGTH - it.length) },
                "long definition used often" to "[a]: http:" + "/".repeat(half) + "\n\n" + "[a]".repeat(16_000),
                "long title used often" to "[a]: http://b '" + "\"".repeat(half) + "'\n\n" + "[a]".repeat(16_000),
                "long image target used often" to "[a]: http:" + "/".repeat(half) + "\n\n" + "![a]".repeat(12_000),
                "wide table" to wideTable(12_500),
                "table with 3000 columns" to wideTable(3_000),
                "table with one long row" to "|a".repeat(half / 2 - 1) + "|\n" + "|-".repeat(half / 2 - 1) + "|",
                "many small sparse tables" to fill("|a".repeat(70) + "|\n" + "|-".repeat(70) + "|\n" + "|x\n".repeat(94) + "\n"),
                "table separators" to fill("|-"),
                "pipe lines" to fill("|a\n"),
                "hard breaks" to fill("a  \n"),
                "tabs" to "- a\n" + fill("\t").drop(10),
                "spaces" to "a" + " ".repeat(LENGTH - 2) + "a",
                "code fences" to fill("```\n"),
                "setext" to fill("a\n=\n"),
                "surrogates" to fill("\uD83D"),
            ).plus(belowLimits()).map { (name, markdown) -> arguments(name, markdown) }
        }
    }
}
