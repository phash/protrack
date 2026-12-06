package org.protrack.perf.result

import java.time.Instant

/** One measurement run; the field table lives in the plan header, section "Messdateien". */
data class MeasurementResult(
    val schemaVersion: Int = 1,
    val suite: String,
    val task: String,
    val gitCommit: String,
    val startedAt: Instant,
    val durationSec: Double,
    val hardwareProfile: String,
    val state: String,
    val run: Int,
    val dataset: Dataset,
    val environment: Map<String, String>,
    val operations: List<OperationStats>,
    val gauges: List<Gauge>,
) {
    /** Empty means valid. Each entry is an English sentence naming the field and its value. */
    fun violations(): List<String> {
        val v = mutableListOf<String>()

        fun oneOf(
            field: String,
            value: Any?,
            allowed: Set<Any>,
        ) {
            if (value !in allowed) v += "$field must be one of $allowed but was '$value'"
        }

        fun finite(
            field: String,
            value: Double,
        ) {
            if (!value.isFinite()) v += "$field must be a finite number but was $value"
        }

        oneOf("schemaVersion", schemaVersion, setOf(1))
        oneOf("suite", suite, SUITES)
        oneOf("task", task, TASKS)
        if (!COMMIT.matches(gitCommit)) v += "gitCommit must be 40 lowercase hex characters but was '$gitCommit'"
        finite("durationSec", durationSec)
        if (durationSec < 0) v += "durationSec must be at least 0 but was $durationSec"
        oneOf("hardwareProfile", hardwareProfile, PROFILES)
        oneOf("state", state, STATES)
        if (run < 1) v += "run must be at least 1 but was $run"

        oneOf("dataset.name", dataset.name, DATASETS)
        if (dataset.openWorkItems < 0) v += "dataset.openWorkItems must be at least 0 but was ${dataset.openWorkItems}"
        dataset.networkTasks?.let { if (it < 0) v += "dataset.networkTasks must be at least 0 but was $it" }

        REQUIRED_ENVIRONMENT.filterNot(environment::containsKey).forEach { v += "environment.$it is required but missing" }
        HASH_KEYS[suite].orEmpty().forEach { key ->
            val value = environment[key]
            when {
                value == null -> v += "environment.$key is required for suite $suite but missing"
                !SHA256.matches(value) -> v += "environment.$key must be 64 lowercase hex characters but was '$value'"
            }
        }

        operations.forEachIndexed { i, op ->
            if (op.unit != "ms") v += "operations[$i].unit must be 'ms' but was '${op.unit}'"
            if (op.samples < 1) v += "operations[$i].samples must be at least 1 but was ${op.samples}"
            if (op.errors < 0) v += "operations[$i].errors must be at least 0 but was ${op.errors}"
            listOf("min" to op.min, "p50" to op.p50, "p95" to op.p95, "p99" to op.p99, "max" to op.max)
                .forEach { (name, value) -> finite("operations[$i].$name", value) }
        }
        gauges.forEachIndexed { i, g ->
            oneOf("gauges[$i].unit", g.unit, GAUGE_UNITS)
            finite("gauges[$i].value", g.value)
        }
        return v
    }

    companion object {
        private val SUITES = setOf("baseline", "runtime-a", "runtime-b", "rechenkern", "gantt")
        private val TASKS = setOf("S0-4", "S0-6b", "S0-8", "S0-9")
        private val PROFILES = setOf("S", "M", "browser")
        private val STATES = setOf("cold", "warm")
        private val DATASETS = setOf("ci-small", "arch-1m", "net", "gantt-5000")
        private val GAUGE_UNITS = setOf("rows", "bytes", "ratio", "count")
        private val REQUIRED_ENVIRONMENT = listOf("host", "cpuLimit", "memoryLimit")
        private val HASH_KEYS =
            mapOf(
                "runtime-a" to listOf("budgetsSha256", "ruleSha256"),
                "runtime-b" to listOf("budgetsSha256", "ruleSha256"),
                "rechenkern" to listOf("budgetsSha256"),
                "gantt" to listOf("thresholdsSha256"),
            )
        private val COMMIT = Regex("^[0-9a-f]{40}$")
        private val SHA256 = Regex("^[0-9a-f]{64}$")
    }
}

data class Dataset(
    val name: String,
    val seed: Long,
    val openWorkItems: Int,
    val networkTasks: Int? = null,
)

data class OperationStats(
    val name: String,
    val unit: String,
    val samples: Int,
    val errors: Int,
    val min: Double,
    val p50: Double,
    val p95: Double,
    val p99: Double,
    val max: Double,
)

data class Gauge(
    val name: String,
    val unit: String,
    val value: Double,
)
