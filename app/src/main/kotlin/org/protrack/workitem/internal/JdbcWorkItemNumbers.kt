package org.protrack.workitem.internal

import org.protrack.workitem.WorkItemNumbers
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.util.UUID

/** Zähler je Projekt in `work_item_number_seq`; eine einzige Anweisung, damit Zeilensperre und Erhöhung atomar sind. */
@Repository
class JdbcWorkItemNumbers(
    private val jdbc: JdbcClient,
) : WorkItemNumbers {
    override fun next(projectId: UUID): Long =
        jdbc
            .sql(
                """
                INSERT INTO work_item_number_seq (project_id, next_number) VALUES (:projectId, 2)
                ON CONFLICT (project_id) DO UPDATE SET next_number = work_item_number_seq.next_number + 1
                RETURNING next_number - 1
                """.trimIndent(),
            ).param("projectId", projectId)
            .query(Long::class.java)
            .single()
}
