package org.protrack.perf.eval

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.protrack.perf.result.ResultJson
import java.math.BigDecimal
import java.nio.file.Files
import java.nio.file.Path

class BudgetsTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))
    private val path = repo.resolve("perf/budgets.json")
    private val results = repo.resolve("perf/results")

    @TempDir
    lateinit var dir: Path

    @Test
    fun `operation and gauge names are those of the plan`() {
        assertThat(Budgets.OPERATIONS).containsExactlyInAnyOrder(
            "workitem.get",
            "workitem.list",
            "workitem.count",
            "workitem.create",
            "workitem.update_title",
            "board.load",
            "agile.rerank",
            "gantt.load",
            "db.lock_wait",
            "workflow.transition",
            "workflow.start",
            "workflow.migrate_batch",
            "planning.recalculate",
        )
        assertThat(Budgets.GAUGES).containsExactlyInAnyOrder(
            "engine.tables.rows",
            "engine.tables.bytes",
            "engine.tables.dead_tuple_ratio",
            "db.total.bytes",
            "outbox.backlog.max",
        )
    }

    @Test
    fun `budgets file is complete for S and M and holds no placeholder`() {
        val budgets = Budgets.load(path)
        assertThat(budgets.schemaVersion).isEqualTo(1)
        assertThat(budgets.adr).isEqualTo("0002")
        assertThat(budgets.profiles.keys).containsExactlyInAnyOrder("S", "M")
        budgets.profiles.forEach { (profile, p) ->
            assertThat(p.operations.keys).describedAs("$profile operations").isEqualTo(Budgets.OPERATIONS)
            assertThat(p.gauges.keys).describedAs("$profile gauges").isEqualTo(Budgets.GAUGES)
            p.operations.forEach { (name, b) ->
                assertThat(b.p95Ms).describedAs("$profile $name p95Ms").isGreaterThan(0.0)
                assertThat(b.p95Ms).describedAs("$profile $name p95Ms <= p99Ms").isLessThanOrEqualTo(b.p99Ms)
            }
            p.gauges.forEach { (name, g) -> assertThat(g.max).describedAs("$profile $name max").isGreaterThan(0.0) }
        }
    }

    @Test
    fun `missing entry, surplus entry and unknown field are rejected`() {
        val text = Files.readString(path)
        val renamed = Files.writeString(dir.resolve("renamed.json"), text.replaceFirst("\"workitem.get\"", "\"workitem.fetch\""))
        assertThatThrownBy { Budgets.load(renamed) }
            .isInstanceOf(IllegalArgumentException::class.java)
            .hasMessageContaining("workitem.get")
        val unknownField = Files.writeString(dir.resolve("field.json"), text.replaceFirst("\"p95Ms\"", "\"p90Ms\""))
        assertThatThrownBy { Budgets.load(unknownField) }.isInstanceOf(IllegalArgumentException::class.java)
    }

    @Test
    fun `baseline covers every kernel budget on S and M`() {
        val files =
            Files.walk(results).use { paths ->
                paths
                    .filter { it.toString().endsWith(".json") && !Files.exists(it.parent.resolve("FEHLVERSUCH.md")) }
                    .sorted()
                    .toList()
            }
        val baseline = files.map(ResultJson::read)
        val kernel = KERNEL_OPERATIONS + "db.lock_wait"
        for (profile in listOf("S", "M")) {
            val lines = BudgetCheck.check(Budgets.load(path), baseline, setOf("baseline"), profile)
            lines.forEach { println(format(it)) }
            lines.filter { it.name in kernel }.forEach {
                assertThat(it.verdict).describedAs("${it.profile} ${it.name} ${it.kind}").isNotEqualTo(Verdict.NOT_MEASURED)
            }
        }
    }

    private fun format(l: BudgetLine): String {
        val measured = l.measured?.let(::plain)
        return "${l.profile} ${l.name} ${l.kind} budget=${plain(l.budget)} measured=$measured ${l.verdict}"
    }

    private fun plain(d: Double) = BigDecimal.valueOf(d).stripTrailingZeros().toPlainString()

    private companion object {
        val KERNEL_OPERATIONS =
            setOf(
                "workitem.get",
                "workitem.list",
                "workitem.count",
                "workitem.create",
                "workitem.update_title",
                "board.load",
                "agile.rerank",
                "gantt.load",
            )
    }
}
