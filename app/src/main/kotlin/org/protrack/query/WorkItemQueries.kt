package org.protrack.query

import org.protrack.common.Actor
import java.util.UUID

data class WorkItemFilter(
    val projectId: UUID? = null,
    val statusCategory: String? = null,
    val ownerId: UUID? = null,
)

enum class WorkItemSort { NUMBER_ASC, RANK_ASC }

/** Keyset-Seite; [after] ist der Cursor der letzten Zeile der vorigen Seite. */
data class KeysetPage(
    val size: Int,
    val after: String? = null,
) {
    init {
        require(size in 1..MAX_SIZE) { "Page size must be between 1 and $MAX_SIZE, was $size" }
    }

    companion object {
        const val MAX_SIZE = 200
    }
}

data class WorkItemRow(
    val id: UUID,
    val projectId: UUID,
    val number: Long,
    val title: String,
    val statusKey: String,
    val rank: String?,
)

data class WorkItemPage(
    val rows: List<WorkItemRow>,
    val next: String?,
)

/** Lesende Abfragen über Arbeitspakete; Rechte gelten in SQL vor Sortierung, Paginierung und Zählung. */
interface WorkItemQueries {
    fun list(
        actor: Actor,
        filter: WorkItemFilter,
        sort: WorkItemSort,
        page: KeysetPage,
    ): WorkItemPage

    fun count(
        actor: Actor,
        filter: WorkItemFilter,
    ): Long
}
