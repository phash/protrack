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
    SECURITY_LEVEL("security_level"),
    PARENT("parent"),

    /** Lage eines Tickets, dessen Vorfahr umgehängt wurde; ohne Werte, den Ort nennt der Eintrag `parent` des Auslösers. */
    PATH("path"),
}

/** Auslöser einer Folgeänderung im Teilbaum; [key] ist der Wert in `activity.cause_kind`. */
enum class ActivityCause(
    val key: String,
) {
    CONTAINER_LEVEL("container_level"),
    MOVE("move"),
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

    /**
     * Je Ticket aus [workItemIds] ein Eintrag mit denselben Werten, in einer Anweisung. Das Ticket [rootId], an dem die
     * Änderung ansetzt, trägt `direct`, alle anderen [cause] mit [rootId] als Auslöser. Erst aufrufen, wenn die Tickets
     * gesperrt sind: Zeitpunkte und IDs entstehen hier und folgen so der Reihenfolge der Änderungen.
     */
    fun recordSubtree(
        actor: Actor,
        workItemIds: List<UUID>,
        rootId: UUID,
        cause: ActivityCause,
        field: ActivityField,
        old: Any? = null,
        new: Any? = null,
    ) {
        if (workItemIds.isEmpty()) return
        jdbc
            .sql(
                """
                INSERT INTO activity (id, work_item_id, actor_kind, principal_id, token_id, field, old_value, new_value,
                                      cause_kind, cause_work_item_id)
                SELECT e.id, e.work_item_id, :actorKind, CAST(:principalId AS uuid), CAST(:tokenId AS uuid), :field,
                       CAST(:old AS jsonb), CAST(:new AS jsonb),
                       CASE WHEN e.work_item_id = :rootId THEN 'direct' ELSE :cause END,
                       CASE WHEN e.work_item_id = :rootId THEN NULL ELSE CAST(:rootId AS uuid) END
                  FROM unnest(CAST(string_to_array(:ids, ',') AS uuid[]), CAST(string_to_array(:workItemIds, ',') AS uuid[]))
                       AS e (id, work_item_id)
                """.trimIndent(),
            ).param("ids", workItemIds.joinToString(",") { "${UuidV7.generate()}" })
            .param("workItemIds", workItemIds.joinToString(","))
            .param("rootId", rootId)
            .param("cause", cause.key)
            .param("actorKind", actor.kind.key)
            .param("principalId", actor.principalId)
            .param("tokenId", actor.tokenId)
            .param("field", field.key)
            .param("old", old?.let(json::writeValueAsString))
            .param("new", new?.let(json::writeValueAsString))
            .update()
    }
}
