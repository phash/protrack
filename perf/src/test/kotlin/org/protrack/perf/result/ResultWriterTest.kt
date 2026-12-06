package org.protrack.perf.result

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant

class ResultWriterTest {
    @TempDir
    lateinit var root: Path

    private fun sample(run: Int = 1) =
        MeasurementResult(
            suite = "baseline",
            task = "S0-4",
            gitCommit = "0123456789abcdef0123456789abcdef01234567",
            startedAt = Instant.parse("2026-12-18T23:30:00Z"),
            durationSec = 300.0,
            hardwareProfile = "S",
            state = "cold",
            run = run,
            dataset = Dataset("arch-1m", 1, 1_000_000),
            environment = mapOf("host" to "testbox", "cpuLimit" to "pg=1;jvm=1", "memoryLimit" to "pg=2g;jvm=1536m"),
            operations = listOf(OperationStats("workitem.get", "ms", 100, 0, 1.0, 50.0, 95.0, 99.0, 100.0)),
            gauges = listOf(Gauge("db.total.bytes", "bytes", 1.0)),
        )

    private val h = "a".repeat(64)

    private fun of(
        suite: String,
        task: String,
        env: Map<String, String> = emptyMap(),
    ) = sample().copy(suite = suite, task = task, environment = sample().environment + env)

    @Test
    fun `file name and folder follow the convention, date in UTC`() {
        assertThat(root.relativize(ResultWriter.write(sample(), root)).toString())
            .isEqualTo("2026-12-18/baseline-S-cold-1.json")
    }

    @Test
    fun `written file reads back equal`() {
        val path = ResultWriter.write(sample(), root)

        assertThat(ResultJson.read(path)).isEqualTo(sample())
        assertThat(Files.readString(path))
            .contains("\"startedAt\" : \"2026-12-18T23:30:00Z\"")
            .doesNotContain("networkTasks")
    }

    @Test
    fun `existing file is never overwritten`() {
        ResultWriter.write(sample(), root)

        assertThatThrownBy { ResultWriter.write(sample(), root) }.isInstanceOf(FileAlreadyExistsException::class.java)
    }

    @Test
    fun `invalid result is not written`() {
        assertThatThrownBy { ResultWriter.write(sample().copy(suite = "smoke"), root) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("suite")
        Files.list(root).use { assertThat(it.toList()).isEmpty() }
    }

    @Test
    fun `unknown field is rejected on read`() {
        val written = ResultWriter.write(sample(), root)
        val edited = root.resolve("edited.json")
        Files.writeString(edited, Files.readString(written).replaceFirst("{", "{\n  \"note\" : \"edited\","))

        assertThatThrownBy { ResultJson.read(edited) }.hasMessageContaining("note")
    }

    @Test
    fun `violations name each broken rule`() {
        val broken =
            sample().copy(
                gitCommit = "abc",
                run = 0,
                state = "hot",
                hardwareProfile = "L",
                environment = mapOf("host" to "x"),
                operations = listOf(sample().operations[0].copy(samples = 0)),
                gauges = listOf(Gauge("db.total.bytes", "MB", 1.0)),
                dataset = Dataset("big", 1, -1),
            )

        val text = broken.violations().joinToString("\n")

        listOf(
            "gitCommit",
            "run",
            "state",
            "hardwareProfile",
            "environment.cpuLimit",
            "environment.memoryLimit",
            "operations[0].samples",
            "gauges[0].unit",
            "dataset.name",
            "dataset.openWorkItems",
        ).forEach { assertThat(text).contains(it) }
        assertThat(sample().violations()).isEmpty()
    }

    @Test
    fun `hash keys are required per suite`() {
        assertThat(of("runtime-a", "S0-6b").violations().joinToString("\n"))
            .contains("environment.budgetsSha256", "environment.ruleSha256")
        assertThat(of("runtime-a", "S0-6b", mapOf("budgetsSha256" to h, "ruleSha256" to h)).violations()).isEmpty()

        assertThat(of("rechenkern", "S0-8").violations().joinToString("\n")).contains("environment.budgetsSha256")
        assertThat(of("rechenkern", "S0-8", mapOf("budgetsSha256" to h)).violations()).isEmpty()

        assertThat(of("gantt", "S0-9").violations().joinToString("\n")).contains("environment.thresholdsSha256")
        assertThat(of("gantt", "S0-9", mapOf("thresholdsSha256" to h)).violations()).isEmpty()

        assertThat(sample().violations()).isEmpty()
    }

    @Test
    fun `a hash is 64 lowercase hex characters`() {
        listOf("A".repeat(64), "a".repeat(63)).forEach { bad ->
            val violations = of("rechenkern", "S0-8", mapOf("budgetsSha256" to bad)).violations()
            assertThat(violations).describedAs(bad).hasSize(1)
            assertThat(violations[0]).contains("environment.budgetsSha256")
        }
    }

    @Test
    fun `measured values must be finite numbers`() {
        listOf(Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY).forEach { bad ->
            val op = sample().operations[0]
            val broken =
                sample().copy(
                    durationSec = bad,
                    operations = listOf(op.copy(min = bad, p50 = bad, p95 = bad, p99 = bad, max = bad)),
                    gauges = listOf(Gauge("db.total.bytes", "bytes", bad)),
                )

            val text = broken.violations().joinToString("\n")

            listOf(
                "durationSec",
                "operations[0].min",
                "operations[0].p50",
                "operations[0].p95",
                "operations[0].p99",
                "operations[0].max",
                "gauges[0].value",
            ).forEach { assertThat(text).describedAs("$bad").contains(it) }
        }
    }
}
