package org.protrack.perf.eval

import org.protrack.perf.result.ResultJson
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate

data class OperationBudget(
    val p95Ms: Double,
    val p99Ms: Double,
)

data class GaugeBudget(
    val max: Double,
)

data class ProfileBudgets(
    val operations: Map<String, OperationBudget>,
    val gauges: Map<String, GaugeBudget>,
)

/** Budgets from perf/budgets.json (ADR 0002); the form lives in the plan header, section "Budgets". */
data class Budgets(
    val schemaVersion: Int,
    val adr: String,
    val decidedAt: LocalDate,
    val profiles: Map<String, ProfileBudgets>,
) {
    companion object {
        /** The 13 operations of the plan without gantt.initial_render, gantt.scroll_frame and gantt.drag_frame. */
        val OPERATIONS: Set<String> =
            linkedSetOf(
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

        /** The 5 gauges of the plan. */
        val GAUGES: Set<String> =
            linkedSetOf(
                "engine.tables.rows",
                "engine.tables.bytes",
                "engine.tables.dead_tuple_ratio",
                "db.total.bytes",
                "outbox.backlog.max",
            )

        private val TOP_FIELDS = setOf("schemaVersion", "adr", "decidedAt", "profiles")
        private val PROFILE_FIELDS = setOf("operations", "gauges")
        private val OPERATION_FIELDS = setOf("p95Ms", "p99Ms")
        private val GAUGE_FIELDS = setOf("max")

        /** Strict: IllegalArgumentException for a missing or surplus entry or field. */
        fun load(path: Path): Budgets {
            val root = Files.newInputStream(path).use { ResultJson.mapper.readValue(it, Map::class.java) }
            val top = obj(root, "$path")
            fields(top, TOP_FIELDS, "$path")
            val profiles = obj(top["profiles"], "$path profiles")
            require(profiles.isNotEmpty()) { "$path must name at least one profile" }
            return Budgets(
                schemaVersion = number(top["schemaVersion"], "$path schemaVersion").toInt(),
                adr = text(top["adr"], "$path adr"),
                decidedAt = LocalDate.parse(text(top["decidedAt"], "$path decidedAt")),
                profiles =
                    profiles.entries.associate { (name, value) ->
                        val where = "$path profile $name"
                        val profile = obj(value, where)
                        fields(profile, PROFILE_FIELDS, where)
                        val operations = obj(profile["operations"], "$where operations")
                        val gauges = obj(profile["gauges"], "$where gauges")
                        fields(operations, OPERATIONS, "$where operations")
                        fields(gauges, GAUGES, "$where gauges")
                        name to
                            ProfileBudgets(
                                operations.entries.associate { (op, v) ->
                                    val b = obj(v, "$where $op")
                                    fields(b, OPERATION_FIELDS, "$where $op")
                                    op to OperationBudget(number(b["p95Ms"], "$where $op p95Ms"), number(b["p99Ms"], "$where $op p99Ms"))
                                },
                                gauges.entries.associate { (g, v) ->
                                    val b = obj(v, "$where $g")
                                    fields(b, GAUGE_FIELDS, "$where $g")
                                    g to GaugeBudget(number(b["max"], "$where $g max"))
                                },
                            )
                    },
            )
        }

        private fun obj(
            value: Any?,
            where: String,
        ): Map<String, Any?> {
            require(value is Map<*, *>) { "$where must be a JSON object" }
            return value.entries.associate { (k, v) -> k.toString() to v }
        }

        private fun fields(
            obj: Map<String, Any?>,
            expected: Set<String>,
            where: String,
        ) {
            val missing = expected - obj.keys
            val surplus = obj.keys - expected
            require(missing.isEmpty() && surplus.isEmpty()) { "$where: missing entries $missing, surplus entries $surplus" }
        }

        private fun number(
            value: Any?,
            where: String,
        ): Double {
            require(value is Number) { "$where must be a number" }
            return value.toDouble()
        }

        private fun text(
            value: Any?,
            where: String,
        ): String {
            require(value is String) { "$where must be a string" }
            return value
        }
    }
}
