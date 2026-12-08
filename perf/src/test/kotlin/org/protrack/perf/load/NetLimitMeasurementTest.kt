package org.protrack.perf.load

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.protrack.perf.load.NetLimitMeasurement.Args
import org.protrack.perf.result.FileHash
import org.protrack.perf.result.MeasurementResult
import tools.jackson.databind.json.JsonMapper
import tools.jackson.module.kotlin.KotlinModule
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

class NetLimitMeasurementTest {
    @TempDir
    lateinit var root: Path

    @TempDir
    lateinit var dir: Path

    private val repo = Path.of(System.getProperty("protrack.repo.root"))
    private val mapper = JsonMapper.builder().addModule(KotlinModule.Builder().build()).build()

    private fun budgets(): Path = dir.resolve("budgets.json").also { Files.writeString(it, "{}") }

    private fun read(file: Path): MeasurementResult = Files.newInputStream(file).use { mapper.readValue(it, MeasurementResult::class.java) }

    @Test
    fun `a cold run writes one result file with 30 samples and the budget hash and refuses to overwrite it`() {
        val budgets = budgets()
        val file = NetLimitMeasurement.run(Args("S", "cold", 1, 1_000, Duration.ZERO), root, budgets)
        assertThat(root.relativize(file).toString()).matches("""netzlimit-1000/\d{4}-\d{2}-\d{2}/rechenkern-S-cold-1\.json""")
        val r = read(file)
        assertThat(r.suite).isEqualTo("rechenkern")
        assertThat(r.task).isEqualTo("S0-8")
        assertThat(r.dataset.name).isEqualTo("net")
        assertThat(r.dataset.networkTasks).isEqualTo(1000)
        assertThat(r.environment["budgetsSha256"]).isEqualTo(FileHash.sha256(budgets)).hasSize(64)
        assertThat(r.environment["cpuLimit"]).isEqualTo("1")
        assertThat(r.environment["memoryLimit"]).isEqualTo("1536m")
        assertThat(r.operations).hasSize(1)
        val op = r.operations.single()
        assertThat(op.name).isEqualTo("planning.recalculate")
        assertThat(op.samples).isEqualTo(30)
        assertThat(op.errors).isEqualTo(0)
        assertThatThrownBy { NetLimitMeasurement.run(Args("S", "cold", 1, 1_000, Duration.ZERO), root, budgets) }
            .isInstanceOf(Exception::class.java)
    }

    @Test
    fun `a warm run computes for the warm-up time first and keeps exactly 30 samples`() {
        val began = System.nanoTime()
        val file = NetLimitMeasurement.run(Args("S", "warm", 1, 1_000, Duration.ofMillis(50)), root, budgets())
        assertThat(Duration.ofNanos(System.nanoTime() - began)).isGreaterThanOrEqualTo(Duration.ofMillis(50))
        val r = read(file)
        assertThat(r.state).isEqualTo("warm")
        assertThat(r.operations.single().samples).isEqualTo(30)
    }

    @Test
    fun `arguments set the warm-up to 120 seconds for warm runs only`() {
        assertThat(NetLimitMeasurement.parse(arrayOf("--profile=M", "--state=warm", "--run=2", "--tasks=20000")))
            .isEqualTo(Args("M", "warm", 2, 20_000, Duration.ofSeconds(120)))
        assertThat(NetLimitMeasurement.parse(arrayOf("--profile=S", "--state=cold", "--run=1", "--tasks=1000")).warmUp)
            .isEqualTo(Duration.ZERO)
        listOf(
            arrayOf("--profile=S", "--state=hot", "--run=1", "--tasks=1000"),
            arrayOf("--profile=S", "--state=cold", "--run=4", "--tasks=1000"),
            arrayOf("--profile=L", "--state=cold", "--run=1", "--tasks=1000"),
            arrayOf("--profile=S", "--state=cold", "--run=1"),
        ).forEach { args ->
            assertThatThrownBy { NetLimitMeasurement.parse(args) }
                .describedAs(args.joinToString(" "))
                .isInstanceOf(IllegalArgumentException::class.java)
        }
    }

    @Test
    fun `the script checks the freeze first and then lists all 72 runs`() {
        val p =
            ProcessBuilder("bash", "perf/scripts/measure-netlimit.sh", "--dry-run")
                .directory(repo.toFile())
                .redirectErrorStream(true)
                .start()
        val lines = p.inputStream.bufferedReader().readLines()
        assertThat(p.waitFor()).describedAs(lines.joinToString("\n")).isEqualTo(0)
        assertThat(lines[0]).startsWith("git status --porcelain")
        assertThat(lines[1]).contains("BudgetsFrozenTest")
        val runs = lines.drop(2)
        assertThat(runs).hasSize(72).allMatch { it.startsWith("./gradlew :perf:measureNetLimit") }
        assertThat(runs.first()).endsWith("-Pprofile=S -Pstate=cold -Prun=1 -Ptasks=1000")
        assertThat(runs.last()).endsWith("-Pprofile=M -Pstate=warm -Prun=3 -Ptasks=50000")
    }
}
