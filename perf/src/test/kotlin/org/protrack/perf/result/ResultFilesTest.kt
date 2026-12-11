package org.protrack.perf.result

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.nio.file.Files
import java.nio.file.Path
import java.time.ZoneOffset

class ResultFilesTest {
    private val results = Path.of(System.getProperty("protrack.perf.root"), "results")

    @Test
    fun `every stored result reads strictly and sits under its own name`() {
        Files.walk(results).filter { it.toString().endsWith(".json") }.forEach { file ->
            val r = ResultJson.read(file)
            // the only measurement series with a subfolder
            val series = if (r.suite == "rechenkern") "netzlimit-${r.dataset.networkTasks}/" else ""
            val day = r.startedAt.atZone(ZoneOffset.UTC).toLocalDate()
            val expected = "$series$day/${r.suite}-${r.hardwareProfile}-${r.state}-${r.run}.json"
            assertThat(results.relativize(file).toString()).describedAs(file.toString()).isEqualTo(expected)
        }
    }

    @Test
    fun `results folder holds only json files, logs folders, failed attempt and superseded notes and gitkeep`() {
        Files.walk(results).filter(Files::isRegularFile).forEach {
            val rel = results.relativize(it).toString()
            assertThat(
                rel.endsWith(".json") ||
                    rel == ".gitkeep" ||
                    rel.matches(Regex("""\d{4}-\d{2}-\d{2}/logs/.+\.txt""")) ||
                    rel.matches(Regex("""\d{4}-\d{2}-\d{2}/FEHLVERSUCH\.md""")) ||
                    rel.matches(Regex("""\d{4}-\d{2}-\d{2}/ABGELOEST\.md""")),
            ).describedAs(rel)
                .isTrue()
        }
    }
}
