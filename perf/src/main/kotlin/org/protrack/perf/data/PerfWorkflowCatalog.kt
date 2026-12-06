package org.protrack.perf.data

/** Workflow definitions of the generated datasets; statuses as (key, category, isEnd). */
object PerfWorkflowCatalog {
    const val SIMPLE_KEY = "perf_simple"
    val STATUSES: List<Triple<String, String, Boolean>> =
        listOf(
            Triple("open", "open", false),
            Triple("in_progress", "in_progress", false),
            Triple("in_review", "in_progress", false),
            Triple("done", "done", true),
        )
    val EXTRA_STATUS_V2 = Triple("blocked", "in_progress", false)

    fun migrationKey(group: Int): String {
        require(group in 1..MAX_MIGRATION_GROUPS) { "migration group must be between 1 and $MAX_MIGRATION_GROUPS, was $group" }
        return "perf_mig_%02d".format(group)
    }

    const val MAX_MIGRATION_GROUPS = 40
}
