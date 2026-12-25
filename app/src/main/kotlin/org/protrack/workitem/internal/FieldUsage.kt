package org.protrack.workitem.internal

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.util.UUID

/** Bindung an einen Typ oder ein Wert in irgendeinem Ticket. */
internal val USED_FIELDS_SQL =
    """
    SELECT f.id
      FROM field_definition f
     WHERE f.id IN (:ids)
       AND (EXISTS (SELECT 1 FROM field_binding b WHERE b.field_id = f.id) OR ${ticketsWith("w.custom ?? f.id::text")})
    """.trimIndent()

/** Ein Standardwert oder irgendein Ticket nennt die Auswahl. */
internal val USED_OPTIONS_SQL =
    """
    SELECT o.id
      FROM field_option o
      JOIN field_definition f ON f.id = o.field_id
     WHERE o.id IN (:ids)
       AND (EXISTS (SELECT 1 FROM field_binding b WHERE b.field_id = f.id AND b.default_value @> to_jsonb(o.id::text))
            OR ${ticketsWith(
        "w.custom @> jsonb_build_object(f.id::text, " +
            "CASE f.data_type WHEN 'multi_select' THEN jsonb_build_array(o.id::text) ELSE to_jsonb(o.id::text) END)",
    )})
    """.trimIndent()

/**
 * SQL-Bedingung: Es gibt ein Ticket mit [condition]. Als `MATERIALIZED` plant PostgreSQL die innere Abfrage für alle Treffer
 * und nutzt `work_item_custom_gin`, liest aber nur den ersten. Ein einfaches `EXISTS` erwartet schnell einen Treffer und
 * liefe bei einem unbenutzten Feld über alle Tickets. `FieldUsagePlanShapeIT` sichert die Form.
 */
private fun ticketsWith(condition: String) =
    "(WITH hits AS MATERIALIZED (SELECT 1 FROM work_item w WHERE $condition) SELECT EXISTS (SELECT 1 FROM hits))"

/**
 * Ob Felder und Auswahlwerte benutzt sind, auch von unsichtbaren Tickets (`Field.inUse`). Das kostet je Feld oder Auswahl
 * eine Suche im Index über alle Tickets, bei 100 000 Tickets mit Wert rund 1 ms; deshalb nur fragen, wenn jemand die Antwort
 * bekommt oder eine Regel sie braucht.
 */
@Repository
class FieldUsage(
    private val jdbc: JdbcClient,
) {
    /** Die benutzten unter den Feldern [ids]. */
    fun usedFields(ids: Collection<UUID>): Set<UUID> = used(USED_FIELDS_SQL, ids)

    /** Die benutzten unter den Auswahlwerten [ids]. */
    fun usedOptions(ids: Collection<UUID>): Set<UUID> = used(USED_OPTIONS_SQL, ids)

    private fun used(
        sql: String,
        ids: Collection<UUID>,
    ): Set<UUID> =
        if (ids.isEmpty()) {
            emptySet()
        } else {
            jdbc
                .sql(sql)
                .param("ids", ids)
                .query { rs, _ -> rs.getObject("id", UUID::class.java) }
                .set()
        }
}
