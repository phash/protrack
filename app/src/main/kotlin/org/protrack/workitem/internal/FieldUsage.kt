package org.protrack.workitem.internal

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.util.UUID

/** Liste von IDs als ein Parameter; je ID einer wäre bei 65 535 zu Ende. */
private const val IDS = "CAST(string_to_array(:ids, ',') AS uuid[])"

/**
 * Bindung an einen Typ oder ein Wert in irgendeinem Ticket. Als `MATERIALIZED` plant PostgreSQL die innere Abfrage für alle
 * Treffer und nutzt `work_item_custom_gin`, liest aber nur den ersten. Ein einfaches `EXISTS` erwartet schnell einen Treffer und
 * liefe bei einem unbenutzten Feld über alle Tickets. `FieldUsagePlanShapeIT` sichert die Form beider Abfragen.
 */
internal val USED_FIELDS_SQL =
    """
    SELECT f.id
      FROM field_definition f
     WHERE f.id = ANY ($IDS)
       AND (EXISTS (SELECT 1 FROM field_binding b WHERE b.field_id = f.id)
            OR (WITH hits AS MATERIALIZED (SELECT 1 FROM work_item w WHERE w.custom ?? f.id::text)
                SELECT EXISTS (SELECT 1 FROM hits)))
    """.trimIndent()

/** Auswahlwerte der Felder, die ein Standardwert oder irgendein Ticket nennt: alle vorkommenden Werte je Feld. */
internal val USED_OPTIONS_SQL =
    """
    SELECT DISTINCT CAST(o.id AS uuid) AS id
      FROM field_definition f
     CROSS JOIN LATERAL (SELECT w.custom -> f.id::text AS value FROM work_item w WHERE w.custom ?? f.id::text
                         UNION
                         SELECT b.default_value FROM field_binding b WHERE b.field_id = f.id AND b.default_value IS NOT NULL) v
     CROSS JOIN LATERAL jsonb_array_elements_text(
           CASE jsonb_typeof(v.value) WHEN 'array' THEN v.value ELSE jsonb_build_array(v.value) END) AS o (id)
     WHERE f.id = ANY ($IDS) AND f.data_type IN ('select', 'multi_select')
    """.trimIndent()

/**
 * Ob Felder und Auswahlwerte benutzt sind, auch von unsichtbaren Tickets (`Field.inUse`). Die Auswahl liest je Feld alle Tickets
 * mit einem Wert dazu, bei 100 000 rund 0,1 s, gleich wie viele Auswahlwerte es hat; deshalb nur fragen, wenn jemand die
 * Antwort bekommt oder eine Regel sie braucht.
 */
@Repository
class FieldUsage(
    private val jdbc: JdbcClient,
) {
    /** Die benutzten unter den Feldern [fieldIds]. */
    fun usedFields(fieldIds: Collection<UUID>): Set<UUID> = used(USED_FIELDS_SQL, fieldIds)

    /** Die benutzten Auswahlwerte der Felder [fieldIds]. */
    fun usedOptions(fieldIds: Collection<UUID>): Set<UUID> = used(USED_OPTIONS_SQL, fieldIds)

    private fun used(
        sql: String,
        fieldIds: Collection<UUID>,
    ): Set<UUID> =
        if (fieldIds.isEmpty()) {
            emptySet()
        } else {
            jdbc
                .sql(sql)
                .param("ids", fieldIds.joinToString(","))
                .query { rs, _ -> rs.getObject("id", UUID::class.java) }
                .set()
        }
}
