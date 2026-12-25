package org.protrack.workitem.internal

import org.protrack.common.Actor
import org.protrack.common.UuidV7
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

/** Geändertes Feld eines Eintrags; [key] ist der Wert in `activity.field`. */
enum class ActivityField(
    val key: String,
) {
    CREATED("created"),
    TITLE("title"),
    DESCRIPTION("description"),
    OWNER("owner"),
    PRIORITY("priority"),
}

/**
 * Historie (Spec S1-2a 7.7). Schreibt nur in der laufenden Transaktion der Änderung (`MANDATORY`): Änderung und Eintrag
 * werden gemeinsam festgeschrieben oder gar nicht.
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class ActivityLog(
    private val jdbc: JdbcClient,
    private val json: JsonMapper,
) {
    /** Eintrag für eine direkte Änderung. [old] und [new] sind Text, Zahl oder ID; null bleibt SQL-NULL. */
    fun record(
        actor: Actor,
        workItemId: UUID,
        field: ActivityField,
        old: Any? = null,
        new: Any? = null,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO activity (id, work_item_id, actor_kind, principal_id, token_id, field, old_value, new_value, cause_kind)
                VALUES (:id, :workItemId, :actorKind, CAST(:principalId AS uuid), CAST(:tokenId AS uuid), :field,
                        CAST(:old AS jsonb), CAST(:new AS jsonb), 'direct')
                """.trimIndent(),
            ).param("id", UuidV7.generate())
            .param("workItemId", workItemId)
            .param("actorKind", actor.kind.key)
            .param("principalId", actor.principalId)
            .param("tokenId", actor.tokenId)
            .param("field", field.key)
            .param("old", old?.let(json::writeValueAsString))
            .param("new", new?.let(json::writeValueAsString))
            .update()
    }
}
