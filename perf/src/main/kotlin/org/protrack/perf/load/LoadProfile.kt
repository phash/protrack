package org.protrack.perf.load

/** Closed-loop load: virtual users, share in the hot project, pacing, warm-up and measuring time, operation mix. */
data class LoadProfile(
    val name: String,
    val virtualUsers: Int,
    val hotProjectShare: Double,
    val pacingMs: Long,
    val warmupSec: Int,
    val measureSec: Int,
    val mix: Map<String, Int>,
) {
    companion object {
        val BASELINE_MIX =
            mapOf(
                "workitem.get" to 30,
                "workitem.list" to 20,
                "workitem.count" to 5,
                "workitem.create" to 5,
                "workitem.update_title" to 15,
                "board.load" to 10,
                "agile.rerank" to 10,
                "gantt.load" to 5,
            )
        val S = LoadProfile("S", 25, 0.8, 1_000, 120, 300, BASELINE_MIX)
        val M = LoadProfile("M", 100, 0.8, 1_000, 120, 300, BASELINE_MIX)

        /** Mix of the comparison measurement A against B (plan, task 16). */
        val RUNTIME_MIX =
            mapOf(
                "workflow.transition" to 40,
                "workflow.start" to 5,
                "workitem.get" to 20,
                "workitem.list" to 10,
                "board.load" to 10,
                "workitem.update_title" to 10,
                "agile.rerank" to 5,
            )
        val S_RUNTIME = S.copy(mix = RUNTIME_MIX)
        val M_RUNTIME = M.copy(mix = RUNTIME_MIX)
    }
}
