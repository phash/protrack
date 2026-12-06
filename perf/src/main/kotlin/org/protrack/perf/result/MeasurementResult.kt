package org.protrack.perf.result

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
