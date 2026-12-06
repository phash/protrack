package org.protrack.architecture

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path

class RepositoryLayoutTest {
    private val root: Path = Path.of(System.getProperty("protrack.rootDir"))

    private fun read(relative: String): String = Files.readString(root.resolve(relative))

    @Test
    fun `license is the unmodified AGPL 3_0 text`() {
        val text = read("LICENSE")
        val firstLine = text.lines().first { it.isNotBlank() }.trim()
        assertThat(firstLine).isEqualTo("GNU AFFERO GENERAL PUBLIC LICENSE")
        assertThat(text).contains("Version 3, 19 November 2007", "END OF TERMS AND CONDITIONS")
    }

    @Test
    fun `adr readme lists the six planned decisions and the template`() {
        val text = read("docs/adr/README.md")
        assertThat(text).contains(
            "0001-versionskombination.md",
            "0002-schwellen-und-lastbudgets.md",
            "0003-workflow-laufzeit.md",
            "0004-netzlimit.md",
            "0005-gantt-schwelle-bedienbar.md",
            "0006-gantt-bibliothek.md",
            "- Status:",
            "- Datum:",
            "- Aufgabe:",
            "- Geprüft von:",
            "## Kontext",
            "## Entscheidung",
            "## Belege",
            "## Folgen",
        )
    }

    @Test
    fun `decision template lists E1 to E10 with answer columns`() {
        val lines = read("docs/vorlagen/entscheidungen-vor-beginn.md").lines()
        for (n in 1..10) {
            assertThat(lines).anyMatch { it.startsWith("| E$n |") }
        }
        val header = lines.first { it.startsWith("| Nr. |") }
        assertThat(header.trimEnd()).endsWith("| Antwort | Datum | Name |")
    }

    @Test
    fun `template for condition 3 offers the three answers`() {
        val text = read("docs/vorlagen/g1-bedingung-3.md")
        assertThat(text).contains(
            "**Sachverhalt.**",
            "(a) Die Zählung des Plans gilt.",
            "(b) Gezählt werden die Ergebnisse",
            "(c) Der Auftraggeber fasst (3) im Konzept neu",
            "**Antwort:**",
        )
    }

    @Test
    fun `effort log has the fixed header`() {
        val lines = read("docs/nachweise/stufe-0-ist-aufwand.md").lines()
        assertThat(lines).contains("| Aufgabe | Paket | Personentage | Abgeschlossen am |")
    }

    @Test
    fun `wrapper pins gradle 9_9_3 with checksum`() {
        val text = read("gradle/wrapper/gradle-wrapper.properties")
        assertThat(text).contains(
            "gradle-9.9.3-bin.zip",
            "distributionSha256Sum=4f2135b741f272acc88c168a52202a0a63fceee0cd61ee753da79694cd2b1e4b",
        )
    }
}
