package org.protrack.workitem.internal

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.UuidV7
import org.protrack.workitem.ActivityEntry
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper
import java.sql.ResultSet
import java.time.Instant
import java.time.OffsetDateTime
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

    /** Schreibt `workflow` über [org.protrack.workitem.WorkItemHistory]. */
    STATUS("status"),

    /** Lage eines Tickets, dessen Vorfahr umgehängt wurde; ohne Werte, den Ort nennt der Eintrag `parent` des Auslösers. */
    PATH("path"),
    COMMENT_ADDED("comment_added"),
    COMMENT_EDITED("comment_edited"),
    COMMENT_DELETED("comment_deleted"),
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
    /** Eintrag für eine direkte Änderung. [old] und [new] sind Text, Zahl, ID oder ein Objekt; null bleibt SQL-NULL. */
    fun record(
        actor: Actor,
        workItemId: UUID,
        field: ActivityField,
        old: Any? = null,
        new: Any? = null,
        commentId: UUID? = null,
    ) = insert(actor, workItemId, field.key, old, new, commentId)

    /** Eintrag für den geänderten Wert eines freien Felds (Spec S1-2b 6.2). */
    fun recordCustom(
        actor: Actor,
        workItemId: UUID,
        change: ValueChange,
    ) = insert(actor, workItemId, "$CUSTOM_PREFIX${change.fieldId}", change.old, change.new, null)

    private fun insert(
        actor: Actor,
        workItemId: UUID,
        field: String,
        old: Any?,
        new: Any?,
        commentId: UUID?,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO activity (id, work_item_id, actor_kind, principal_id, token_id, field, old_value, new_value, cause_kind,
                                      comment_id)
                VALUES (:id, :workItemId, :actorKind, CAST(:principalId AS uuid), CAST(:tokenId AS uuid), :field,
                        CAST(:old AS jsonb), CAST(:new AS jsonb), 'direct', CAST(:commentId AS uuid))
                """.trimIndent(),
            ).param("id", UuidV7.generate())
            .param("workItemId", workItemId)
            .param("actorKind", actor.kind.key)
            .param("principalId", actor.principalId)
            .param("tokenId", actor.tokenId)
            .param("field", field)
            .param("old", old?.let(json::writeValueAsString))
            .param("new", new?.let(json::writeValueAsString))
            .param("commentId", commentId)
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

    /** Je Ticket ein Eintrag für den Wert des Felds [fieldId], den der Wechsel des Datentyps geändert hat (Spec S1-2b 7.5). */
    fun recordMigration(
        actor: Actor,
        fieldId: UUID,
        changes: List<Pair<UUID, ValueChange>>,
    ) {
        if (changes.isEmpty()) return
        val entries =
            changes.map { (workItemId, change) ->
                mapOf("id" to UuidV7.generate(), "work_item_id" to workItemId, "old_value" to change.old, "new_value" to change.new)
            }
        jdbc
            .sql(
                """
                INSERT INTO activity (id, work_item_id, actor_kind, principal_id, token_id, field, old_value, new_value, cause_kind)
                SELECT e.id, e.work_item_id, :actorKind, CAST(:principalId AS uuid), CAST(:tokenId AS uuid), :field,
                       e.old_value, e.new_value, 'field_migration'
                  FROM jsonb_to_recordset(CAST(:entries AS jsonb))
                       AS e (id uuid, work_item_id uuid, old_value jsonb, new_value jsonb)
                """.trimIndent(),
            ).param("actorKind", actor.kind.key)
            .param("principalId", actor.principalId)
            .param("tokenId", actor.tokenId)
            .param("field", "$CUSTOM_PREFIX$fieldId")
            .param("entries", json.writeValueAsString(entries))
            .update()
    }

    /**
     * Einträge des Tickets, neueste zuerst, ältere als der Eintrag [before] dieses Tickets; keine, wenn das Ticket selbst eine
     * Stufe außerhalb von [visible] hat (dieselbe Anweisung, damit ein Stufenwechsel nicht dazwischenkommt). Texte eines
     * gelöschten Kommentars und IDs von Tickets mit einer Stufe außerhalb von [visible] bleiben weg: Beides steht in der Zeile,
     * darf aber niemand mehr lesen. Gekürzt wird erst, was danach übrig ist: So verrät `truncated` nicht, wie lang ein verborgener Text war.
     */
    fun entries(
        workItemId: UUID,
        visible: Set<UUID>,
        before: UUID?,
        limit: Int,
    ): List<ActivityEntry> =
        jdbc
            .sql(
                """
                SELECT e.id, e.created_at, e.actor_kind, e.principal_id, e.token_id, e.field, e.cause_kind, e.comment_id, e.cause_work_item_id,
                       ${shortened("e.old_value")}::text AS old_value, ${shortened("e.new_value")}::text AS new_value,
                       coalesce(${isLong("e.old_value")}, false) OR coalesce(${isLong("e.new_value")}, false) AS truncated
                  FROM (
                    SELECT a.id, a.created_at, a.actor_kind, a.principal_id, a.token_id, a.field, a.cause_kind, a.comment_id,
                           CASE WHEN ${readable("old_value")} THEN a.old_value END AS old_value,
                           CASE WHEN ${readable("new_value")} THEN a.new_value END AS new_value,
                           (SELECT w.id FROM work_item w WHERE w.id = a.cause_work_item_id AND w.security_level_id IN (:visible))
                               AS cause_work_item_id
                      FROM activity a
                      LEFT JOIN work_item_comment c ON c.id = a.comment_id
                     WHERE a.work_item_id = (SELECT w.id FROM work_item w WHERE w.id = :workItemId AND w.security_level_id IN (:visible))
                       AND (CAST(:before AS uuid) IS NULL
                            OR (a.created_at, a.id) < (SELECT b.created_at, b.id FROM activity b
                                                        WHERE b.id = CAST(:before AS uuid) AND b.work_item_id = :workItemId))
                     ORDER BY a.created_at DESC, a.id DESC
                     LIMIT :limit
                  ) e
                 ORDER BY e.created_at DESC, e.id DESC
                """.trimIndent(),
            ).param("visible", visible)
            .param("workItemId", workItemId)
            .param("before", before)
            .param("limit", limit)
            .query { rs, _ ->
                ActivityEntry(
                    id = rs.getObject("id", UUID::class.java),
                    createdAt = rs.instant("created_at")!!,
                    actorKind = actorKind(rs),
                    principalId = rs.getObject("principal_id", UUID::class.java),
                    tokenId = rs.getObject("token_id", UUID::class.java),
                    field = rs.getString("field"),
                    oldValue = rs.getString("old_value")?.let { json.readValue(it, Any::class.java) },
                    newValue = rs.getString("new_value")?.let { json.readValue(it, Any::class.java) },
                    causeKind = rs.getString("cause_kind"),
                    causeWorkItemId = rs.getObject("cause_work_item_id", UUID::class.java),
                    commentId = rs.getObject("comment_id", UUID::class.java),
                    truncated = rs.getBoolean("truncated"),
                )
            }.list()

    /** SQL-Bedingung: Der Wert in [column] darf ausgeliefert werden. */
    private fun readable(column: String) =
        """
        CASE WHEN a.field = '${ActivityField.PARENT.key}'
             THEN EXISTS (SELECT 1 FROM work_item w
                           WHERE w.id = CAST(a.$column #>> '{}' AS uuid) AND w.security_level_id IN (:visible))
             ELSE c.deleted_at IS NULL END
        """.trimIndent()

    /**
     * SQL-Bedingung: [value] ist ein Text über [MAX_TEXT] Zeichen. PostgreSQL zählt und schneidet Codepunkte, halbiert also kein Zeichen.
     * Andere Werte sind klein: Zahlen, IDs und Listen aus höchstens 200 IDs.
     */
    private fun isLong(value: String) = "(jsonb_typeof($value) = 'string' AND char_length($value #>> '{}') > $MAX_TEXT)"

    private fun shortened(value: String) = "CASE WHEN ${isLong(value)} THEN to_jsonb(left($value #>> '{}', $MAX_TEXT)) ELSE $value END"

    private companion object {
        /** Zeichen je Wert in der Ausgabe (Spec S1-7 4.6); gespeichert ist er ganz. */
        const val MAX_TEXT = 1_000

        /** Vor der ID eines freien Felds in `activity.field`. */
        const val CUSTOM_PREFIX = "custom:"
    }
}

internal fun actorKind(rs: ResultSet): ActorKind = rs.getString("actor_kind").let { key -> ActorKind.entries.single { it.key == key } }

internal fun ResultSet.instant(column: String): Instant? = getObject(column, OffsetDateTime::class.java)?.toInstant()
