package org.protrack.perf.result

import kotlin.math.ceil

/** Collects latencies in nanoseconds; thread-safe. Percentiles use the nearest-rank method. */
class LatencyRecorder(
    private val name: String,
) {
    private val samples = ArrayList<Long>()
    private var errors = 0

    fun record(nanos: Long) {
        synchronized(this) { samples.add(nanos) }
    }

    fun recordError() {
        synchronized(this) { errors++ }
    }

    fun stats(): OperationStats {
        val (sorted, errorCount) = synchronized(this) { samples.sorted() to errors }
        check(sorted.isNotEmpty()) { "no samples recorded for operation $name" }

        fun rank(q: Double) = millis(sorted[ceil(q * sorted.size).toInt() - 1])
        return OperationStats(
            name = name,
            unit = "ms",
            samples = sorted.size,
            errors = errorCount,
            min = millis(sorted.first()),
            p50 = rank(0.50),
            p95 = rank(0.95),
            p99 = rank(0.99),
            max = millis(sorted.last()),
        )
    }

    private fun millis(nanos: Long) = nanos / 1_000_000.0
}
