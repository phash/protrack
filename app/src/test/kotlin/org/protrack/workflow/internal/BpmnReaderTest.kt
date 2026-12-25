package org.protrack.workflow.internal

import com.sun.net.httpserver.HttpServer
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertTimeoutPreemptively
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.protrack.workflow.StatusCategory
import org.protrack.workflow.StatusDef
import org.protrack.workflow.StatusKey
import org.protrack.workflow.TransitionDef
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowTestModels
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Path
import java.time.Duration
import java.util.UUID
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.writeText
import kotlin.random.Random

/** Der Leser nimmt nur, was der Generator schreibt, und greift dabei nie auf Netz oder Dateien zu (Spec S1-3, 7.1 und 8). */
class BpmnReaderTest {
    private val model = WorkflowTestModels.withTimer(WorkflowTestModels.simple())
    private val xml = BpmnGenerator.toBpmnXml(model)

    private fun read(
        xml: String,
        model: WorkflowModel = this.model,
        ids: Map<StatusKey, UUID> = model.statuses.associate { it.key to it.id },
    ) = BpmnReader.read(xml, model.definitionId, model.definitionVersionId, model.version, ids)

    private fun assertRefused(xml: String) {
        assertThrows<InvalidBpmnException> { read(xml) }
    }

    /** Ersetzt genau eine Stelle; sonst prüfte ein Test unbemerkt nichts. */
    private fun changed(
        old: String,
        new: String,
        source: String = xml,
    ): String {
        assertThat(source.split(old)).describedAs(old).hasSizeGreaterThan(1)
        return source.replaceFirst(old, new)
    }

    /** Gespeicherte Versionen sind unveränderlich. Ändert sich diese Form, muss der Leser die alte weiter verstehen. */
    @Test fun `the stored form of today stays readable`() {
        val id = UUID.fromString("0193a5e0-0000-7000-8000-000000000001")
        val open = StatusDef(UUID.randomUUID(), StatusKey("open"), StatusCategory.OPEN, false, "Offen & \"neu\"")
        val done = StatusDef(UUID.randomUUID(), StatusKey("done"), StatusCategory.DONE, true, "Erledigt")
        val finish = TransitionDef(TransitionKey("finish"), open.key, done.key, "field.priority < 3", name = "Fertig\nmelden")
        val late = TransitionDef(TransitionKey("late"), open.key, done.key, timerAfter = Duration.ofHours(48), name = "Zu spät")
        val m = WorkflowModel(id, UUID.randomUUID(), 1, open.key, listOf(open, done), listOf(finish, late))
        val stored =
            """<?xml version="1.0" encoding="UTF-8"?>""" +
                """<definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"""" +
                """ xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance" xmlns:protrack="https://protrack.org/bpmn"""" +
                """ targetNamespace="https://protrack.org/bpmn" protrack:format="1">""" +
                """<process id="wf_0193a5e0000070008000000000000001" isExecutable="true">""" +
                """<extensionElements>""" +
                """<protrack:status protrack:key="open" protrack:name="Offen &amp; &quot;neu&quot;" protrack:category="open"""" +
                """ protrack:end="false"/>""" +
                """<protrack:status protrack:key="done" protrack:name="Erledigt" protrack:category="done" protrack:end="true"/>""" +
                """<protrack:transition protrack:key="finish" protrack:name="Fertig&#10;melden" protrack:from="open"""" +
                """ protrack:to="done"><protrack:condition><![CDATA[field.priority < 3]]></protrack:condition></protrack:transition>""" +
                """<protrack:transition protrack:key="late" protrack:name="Zu spät" protrack:from="open" protrack:to="done"""" +
                """ protrack:timer="PT48H"/>""" +
                """</extensionElements>""" +
                """<startEvent id="start"/><sequenceFlow id="start_flow" sourceRef="start" targetRef="status_open"/>""" +
                """<userTask id="status_open" protrack:status="open"/>""" +
                """<boundaryEvent id="timer_late" attachedToRef="status_open" cancelActivity="true"><timerEventDefinition>""" +
                """<timeDuration>PT48H</timeDuration></timerEventDefinition></boundaryEvent>""" +
                """<sequenceFlow id="tr_late" sourceRef="timer_late" targetRef="status_done"/>""" +
                """<sequenceFlow id="to_gw_open" sourceRef="status_open" targetRef="gw_open"/><exclusiveGateway id="gw_open"/>""" +
                """<sequenceFlow id="tr_finish" sourceRef="gw_open" targetRef="status_done"/>""" +
                """<endEvent id="status_done" protrack:status="done"/></process></definitions>"""

        assertThat(read(stored, m)).isEqualTo(m)
        assertThat(BpmnGenerator.toBpmnXml(m)).isEqualTo(stored)
    }

    @Test fun `an unknown or missing format is refused and named`() {
        for (format in listOf("0", "2", "01", "1.0", " 1", "")) {
            val e = assertThrows<InvalidBpmnException> { read(changed("protrack:format=\"1\"", "protrack:format=\"$format\"")) }
            assertThat(e).hasMessage("Unknown BPMN format '$format', known: 1")
        }
        val missing = assertThrows<InvalidBpmnException> { read(changed(" protrack:format=\"1\"", "")) }
        assertThat(missing).hasMessage("BPMN without format, known: 1")
        val long = assertThrows<InvalidBpmnException> { read(changed("protrack:format=\"1\"", "protrack:format=\"${"9".repeat(500)}\"")) }
        assertThat(long.message).hasSizeLessThan(100)
    }

    @Test fun `a DTD is refused without network or file access`(
        @TempDir dir: Path,
    ) {
        val hits = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0)
        server.createContext("/") {
            hits.incrementAndGet()
            it.sendResponseHeaders(404, -1)
            it.close()
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/x"
            val file = dir.resolve("secret.txt").apply { writeText("open") }.toUri()
            val header = xml.substringBefore("<definitions")
            val body = xml.removePrefix(header)
            val withEntity = changed("protrack:name=\"open\"", "protrack:name=\"&e;\"", body)
            val asText = changed("<timeDuration>PT48H", "<timeDuration>&e;", body)
            val doctypes =
                listOf(
                    "<!DOCTYPE definitions>",
                    "<!DOCTYPE definitions SYSTEM \"$url\">",
                    "<!DOCTYPE definitions PUBLIC \"-//X//Y\" \"$url\">",
                    "<!DOCTYPE definitions SYSTEM \"$file\">",
                    "<!DOCTYPE definitions [<!ENTITY e \"open\">]>",
                    "<!DOCTYPE definitions [<!ENTITY e SYSTEM \"$url\">]>",
                    "<!DOCTYPE definitions [<!ENTITY e SYSTEM \"$file\">]>",
                    "<!DOCTYPE definitions [<!ENTITY % p SYSTEM \"$url\"> %p;]>",
                )
            for (doctype in doctypes) {
                for (rest in listOf(body, withEntity, asText)) {
                    val e = assertThrows<InvalidBpmnException>(doctype) { read(header + doctype + rest) }
                    assertThat(e.cause).describedAs(doctype).hasMessageContaining("DOCTYPE")
                }
            }
            assertRefused(changed("<definitions", "<definitions xsi:schemaLocation=\"https://protrack.org/bpmn $url\""))
            assertRefused(
                changed(
                    "</extensionElements>",
                    "<x:include xmlns:x=\"http://www.w3.org/2001/XInclude\" href=\"$url\"/></extensionElements>",
                ),
            )
            assertThat(hits.get()).isZero()
        } finally {
            server.stop(0)
        }
    }

    @Test fun `nested entities do not expand`() {
        val entities = (1..9).joinToString("") { "<!ENTITY e$it \"${"&e${it - 1};".repeat(10)}\">" }
        val bomb = changed("<definitions", "<!DOCTYPE definitions [<!ENTITY e0 \"lol\">$entities]><definitions")
        assertTimeoutPreemptively(
            Duration.ofSeconds(5),
        ) { assertRefused(changed("protrack:name=\"open\"", "protrack:name=\"&e9;\"", bomb)) }
    }

    @Test fun `size, depth and number of attributes are bounded`() {
        assertTimeoutPreemptively(Duration.ofSeconds(20)) {
            assertRefused(changed("protrack:name=\"open\"", "protrack:name=\"${"x".repeat(BpmnGenerator.MAX_BYTES)}\""))
            assertRefused(changed("protrack:name=\"open\"", "protrack:name=\"${"€".repeat(BpmnGenerator.MAX_BYTES / 3)}\""))
            assertRefused(changed("</extensionElements>", "<a>".repeat(100_000) + "</a>".repeat(100_000) + "</extensionElements>"))
            assertRefused(changed("<startEvent", "<startEvent " + (1..50_000).joinToString(" ") { "a$it=\"\"" }))
            assertRefused(changed("</extensionElements>", "<protrack:status/>".repeat(50_000) + "</extensionElements>"))
        }
    }

    @Test fun `many statuses and transitions are read in bounded time`() {
        val statuses =
            (0 until 1_500).map { StatusDef(UUID.randomUUID(), StatusKey("s$it"), StatusCategory.OPEN, isEnd = false) }
        val transitions = (0 until 1_499).map { TransitionDef(TransitionKey("t$it"), StatusKey("s$it"), StatusKey("s${it + 1}")) }
        val big = RandomWorkflows.model(StatusKey("s0"), statuses, transitions, 1)
        assertTimeoutPreemptively(Duration.ofSeconds(10)) { assertThat(read(BpmnGenerator.toBpmnXml(big), big)).isEqualTo(big) }
    }

    @ParameterizedTest
    @MethodSource("deviations")
    fun `anything the generator does not write is refused`(change: Pair<String, String>) {
        assertRefused(changed(change.first, change.second))
    }

    @Test fun `text around the document is refused`() {
        for (bad in listOf(
            "",
            " ",
            "x",
            "<definitions/>",
            xml.substringAfter("?>"),
            " $xml",
            "\ufeff$xml",
            "$xml<a/>",
            "${xml}x",
            xml.dropLast(1),
        )) {
            assertRefused(bad)
        }
        assertRefused("$xml<!-- x -->")
        assertRefused("$xml<?x y?>")
    }

    /** Für XML bedeuten sie dasselbe; gespeichert wird trotzdem nur der genaue Text des Generators. */
    @Test fun `spellings that mean the same in XML are refused`() {
        val key = "protrack:key=\"open\""
        val name = "protrack:name=\"open\""
        for (other in listOf(
            changed("?><definitions", "?>\n<definitions"),
            "$xml\n",
            changed("$key $name", "$name $key"),
            changed(name, "protrack:name='open'"),
            changed(name, "protrack:name=\"&#x6f;pen\""),
            changed("$key ", "$key  "),
            changed("<startEvent id=\"start\"/>", "<startEvent id=\"start\"></startEvent>"),
        )) {
            assertRefused(other)
        }
        val m = RandomWorkflows.withTexts("x", "field.a == 1")
        val stored = BpmnGenerator.toBpmnXml(m)
        assertThat(read(stored, m)).isEqualTo(m)
        val reference = changed("protrack:name=\"x\"", "protrack:name=\"&#x78;\"", stored)
        assertThrows<InvalidBpmnException> { read(reference, m) }
    }

    @Test fun `a condition escaped in another way than the generator does is refused`() {
        val m = RandomWorkflows.withTexts("n", "field.a < 1")
        val stored = BpmnGenerator.toBpmnXml(m)
        assertThat(read(stored, m)).isEqualTo(m)
        val other = changed("<![CDATA[field.a < 1]]>", "field.a &lt; 1", stored)
        assertThrows<InvalidBpmnException> { read(other, m) }
    }

    @Test fun `a file of another definition or with an unknown status is refused`() {
        assertThrows<InvalidBpmnException> { read(xml, model.copy(definitionId = UUID.randomUUID())) }
        val ids = model.statuses.drop(1).associate { it.key to it.id }
        assertThrows<InvalidBpmnException> { read(xml, ids = ids) }
    }

    @Test fun `a damaged file is refused or read as exactly what it says, never anything else`() {
        val random = Random(20261225)
        val inserts = "<>&\"'= /ax0_\n\u0000\ud800]!-?:"
        repeat(5_000) {
            val at = random.nextInt(xml.length)
            val until = minOf(xml.length, at + random.nextInt(3))
            val damaged = xml.replaceRange(at, until, if (random.nextBoolean()) "" else inserts.random(random).toString())
            val result =
                try {
                    read(damaged)
                } catch (_: InvalidBpmnException) {
                    null
                }
            if (result != null) {
                assertThat(BpmnGenerator.toBpmnXml(result)).isEqualTo(damaged)
                assertThat(read(BpmnGenerator.toBpmnXml(result))).isEqualTo(result)
            }
        }
    }

    companion object {
        @JvmStatic
        fun deviations(): List<Pair<String, String>> =
            listOf(
                // kein XML
                "<startEvent" to "<startEvent a=\"1\" a=\"2\"",
                "protrack:key=\"open\"" to "protrack:key=\"open\" protrack:key=\"open\"",
                "</process>" to "",
                "protrack:name=\"open\"" to "protrack:name=\"&unknown;\"",
                "protrack:name=\"open\"" to "protrack:name=\"&#0;\"",
                "protrack:name=\"open\"" to "protrack:name=\"\u0001\"",
                "version=\"1.0\"" to "version=\"1.1\"",
                "encoding=\"UTF-8\"" to "encoding=\"UTF-16\"",
                // fremde Teile
                "<startEvent" to "<!-- x --><startEvent",
                "<startEvent" to "<?x y?><startEvent",
                "<startEvent" to " <startEvent",
                "<timeDuration>PT48H" to "<timeDuration><![CDATA[PT48H]]>",
                "<startEvent" to "<scriptTask id=\"x\"><script>1</script></scriptTask><startEvent",
                "</process>" to "</process><process id=\"other\"/>",
                "<userTask id=\"status_open\"" to "<userTask id=\"status_open\" name=\"x\"",
                "<process " to "<process name=\"x\" ",
                "</extensionElements>" to
                    "<executionListener event=\"start\" class=\"x\"/></extensionElements>",
                "xmlns:protrack=\"https://protrack.org/bpmn\"" to "xmlns:protrack=\"https://example.org\"",
                "<definitions " to "<definitions xmlns:flowable=\"http://flowable.org/bpmn\" ",
                "protrack:key=\"open\"" to "protrack:key=\"open\" protrack:color=\"red\"",
                // fehlende oder ungültige Angaben
                " protrack:name=\"open\"" to "",
                " protrack:category=\"open\"" to "",
                "protrack:category=\"open\"" to "protrack:category=\"OPEN\"",
                "protrack:category=\"open\"" to "protrack:category=\"other\"",
                "protrack:end=\"false\"" to "protrack:end=\"no\"",
                "protrack:key=\"open\"" to "protrack:key=\"Open\"",
                "protrack:key=\"in_progress\"" to "protrack:key=\"open\"",
                "protrack:key=\"discard\"" to "protrack:key=\"start_work\"",
                "protrack:to=\"in_progress\"" to "protrack:to=\"nowhere\"",
                "protrack:timer=\"PT48H\"" to "protrack:timer=\"soon\"",
                "protrack:timer=\"PT48H\"" to "protrack:timer=\"P2D\"",
                "protrack:timer=\"PT48H\"" to "protrack:timer=\"-PT48H\"",
                "protrack:timer=\"PT48H\"" to "protrack:condition=\"field.a == 1\" protrack:timer=\"PT48H\"",
                "protrack:timer=\"PT48H\"/>" to
                    "protrack:timer=\"PT48H\"><protrack:condition>field.a == 1</protrack:condition></protrack:transition>",
                "<protrack:condition>" to "<protrack:condition/><protrack:condition>",
                "<protrack:condition>" to "<protrack:condition a=\"1\">",
                "<protrack:condition>" to "x<protrack:condition>",
                "<protrack:condition>" to "<protrack:condition><![CDATA[]]>",
                // Widerspruch zwischen Angaben und Ablauf
                "protrack:end=\"true\"" to "protrack:end=\"false\"",
                "protrack:to=\"in_progress\"" to "protrack:to=\"review\"",
                "<timeDuration>PT48H" to "<timeDuration>PT1H",
                "targetRef=\"status_open\"" to "targetRef=\"status_done\"",
                "targetRef=\"status_open\"" to "targetRef=\"open\"",
                "protrack_transition == 'start_work'" to "protrack_transition == 'discard'",
                "\${protrack_transition == 'start_work'}" to "\${runtimeService.x()}",
                "isExecutable=\"true\"" to "isExecutable=\"false\"",
            )
    }
}
