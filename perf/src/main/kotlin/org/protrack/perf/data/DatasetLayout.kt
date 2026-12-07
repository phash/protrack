package org.protrack.perf.data

/** Pure calculation of quantities and distributions, without a database. Project 0 is the hot project. */
class DatasetLayout(
    val profile: DatasetProfile,
) {
    init {
        require(profile.projects >= 2) { "a dataset needs the hot project and at least one more, was ${profile.projects}" }
        require(profile.users >= profile.hotProjectEditors + 3) { "too few users for the hot project: ${profile.users}" }
    }

    private val others = profile.projects - 1

    val totalWorkItems: Int = profile.openWorkItems + profile.closedWorkItems
    val migrationGroups: Int =
        minOf(PerfWorkflowCatalog.MAX_MIGRATION_GROUPS, (profile.openWorkItems - profile.hotProjectWorkItems) / 2_000)
    val migrationGroupSize: Int = 500

    fun openItemsOfProject(projectIndex: Int): Int =
        if (projectIndex == 0) profile.hotProjectWorkItems else share(profile.openWorkItems - profile.hotProjectWorkItems, projectIndex)

    fun closedItemsOfProject(projectIndex: Int): Int = if (projectIndex == 0) 0 else share(profile.closedWorkItems, projectIndex)

    /** Project index and role key (viewer, member, lead); the own projects come first, the hot project last. */
    fun projectsOfUser(userIndex: Int): List<Pair<Int, String>> {
        require(userIndex in 0 until profile.users) { "user index out of range: $userIndex" }
        if (userIndex == profile.users - 1) return emptyList()
        val role =
            when {
                userIndex % 10 == 0 -> "lead"
                userIndex % 10 >= 7 -> "viewer"
                else -> "member"
            }
        val i = userIndex.toLong()
        val own =
            listOf(i, 7 * i + 1, 13 * i + 2)
                .map { 1 + (it % others).toInt() }
                .distinct()
                .map { it to role }
        val hot =
            when {
                userIndex < profile.hotProjectEditors -> listOf(0 to "member")
                userIndex == profile.hotProjectEditors -> listOf(0 to "viewer")
                userIndex == profile.hotProjectEditors + 1 -> listOf(0 to "lead")
                else -> emptyList()
            }
        return own + hot
    }

    /** Even share of [total] over projects 1 to P−1; the remainder goes to the first projects. */
    private fun share(
        total: Int,
        projectIndex: Int,
    ): Int {
        require(projectIndex in 1..others) { "project index out of range: $projectIndex" }
        return total / others + if (projectIndex <= total % others) 1 else 0
    }
}
