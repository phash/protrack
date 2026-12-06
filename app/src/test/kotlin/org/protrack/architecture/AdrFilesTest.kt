package org.protrack.architecture

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.name
import kotlin.io.path.readText

class AdrFilesTest {
    private val adrDir: Path = Path.of(System.getProperty("protrack.rootDir")).resolve("docs/adr")

    private fun adrFiles(): List<Path> =
        Files.list(adrDir).use { files ->
            files.filter { Regex("""\d{4}-[a-z0-9-]+\.md""").matches(it.name) }.sorted().toList()
        }

    private fun adr0001(): String = Files.readString(adrDir.resolve("0001-versionskombination.md"))

    @Test
    fun `every adr carries the fixed header and sections`() {
        val files = adrFiles()
        assertThat(files).isNotEmpty()
        for (file in files) {
            val text = file.readText()
            assertThat(text)
                .describedAs(file.name)
                .containsPattern("""(?m)^# ADR \d{4}: .+$""")
                .containsPattern("""(?m)^- Status: (vorgeschlagen|angenommen|ersetzt durch \d{4})$""")
                .containsPattern("""(?m)^- Datum: \d{4}-\d{2}-\d{2}$""")
                .containsPattern("""(?m)^- Aufgabe: S0-\d+[ab]?$""")
                .contains("- Geprüft von:", "## Kontext", "## Entscheidung", "## Belege", "## Folgen")
        }
    }

    @Test
    fun `adr 0001 names the verified combination and the stop rule`() {
        assertThat(adr0001()).contains(
            "Flowable 8.0.0",
            "Spring Boot 4.",
            "Spring Modulith 2.",
            "JDK 25",
            "PostgreSQL 18.7",
            "Flyway 12.11.0",
            "Kotlin 2.4.21",
            "Gradle 9.9.3",
            "Kotest 6.2.7",
            "ktlint",
            "JdbcClient",
            "TypeScript 6.0.3",
            "AGPL-3.0-only",
            "Abbruchregel",
            "FlowableSmokeIT",
            "RestartOnExistingDatabaseIT",
        )
    }

    @Test
    fun `adr 0001 carries the deviations from the newest versions`() {
        assertThat(adr0001()).contains(
            "Abweichungen von der neuesten Version",
            "2.5.0",
            "19.0",
            "13.13.0",
            "3.3.0",
            "42.7.15",
            "7.0.2",
        )
    }
}
