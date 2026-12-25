package org.protrack.workitem.internal

import org.protrack.workitem.FieldType
import org.protrack.workitem.FieldValidation
import org.protrack.workitem.OptionRef
import org.protrack.workitem.WorkItemException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

/** Am Typ gebundenes Feld mit allem, was für seine Werte gilt. */
data class BoundField(
    val id: UUID,
    val type: FieldType,
    val validation: FieldValidation,
    val options: List<OptionRef>,
    val required: Boolean,
    val defaultValue: JsonNode?,
)

/** Geänderter Wert eines Felds; null = leer. */
data class ValueChange(
    val fieldId: UUID,
    val old: JsonNode?,
    val new: JsonNode?,
)

/**
 * Werte freier Felder an einem Ticket (Spec S1-2b 6.2). Läuft in der Transaktion des Aufrufers, der vor [lockBound] die Typzeile
 * mindestens `FOR SHARE` gesperrt hat und erst danach Zählerzeile und Tickets sperrt (Spec 7.1). Die Sperre des Typs hält die
 * Bindungen fest, die der Felder ihre Prüfung und Auswahl; beides gilt dann bis zum Ende der Transaktion.
 */
@Repository
@Transactional(propagation = Propagation.MANDATORY)
class CustomValues(
    private val jdbc: JdbcClient,
    private val json: JsonMapper,
) {
    /**
     * Sperrt die Felder, die am Typ im Projekt gebunden sind, nach ID geordnet `FOR SHARE` und liest sie nach Position; mit
     * [only] nur diese. Ein Feld aus [only], das fehlt, ist dort nicht gebunden oder unbekannt.
     */
    fun lockBound(
        projectId: UUID,
        typeId: UUID,
        only: Set<UUID>? = null,
    ): List<BoundField> {
        val bound =
            jdbc
                .sql(
                    "SELECT field_id FROM field_binding WHERE type_id = :typeId AND (project_id IS NULL OR project_id = :projectId)",
                ).param("typeId", typeId)
                .param("projectId", projectId)
                .query { rs, _ -> rs.getObject("field_id", UUID::class.java) }
                .set()
        val ids = if (only == null) bound else bound intersect only
        if (ids.isEmpty()) return emptyList()
        jdbc
            .sql("SELECT id FROM field_definition WHERE id IN (:ids) ORDER BY id FOR SHARE")
            .param("ids", ids)
            .query(UUID::class.java)
            .list()
        // Eigene Anweisungen: Nur sie sehen, was während des Wartens festgeschrieben wurde.
        val options = options(ids)
        return jdbc
            .sql(
                """
                SELECT f.id, f.data_type, f.validation::text AS validation, b.required, b.default_value::text AS default_value
                  FROM field_binding b
                  JOIN field_definition f ON f.id = b.field_id
                 WHERE b.type_id = :typeId AND b.field_id IN (:ids)
                 ORDER BY b.position, f.key
                """.trimIndent(),
            ).param("typeId", typeId)
            .param("ids", ids)
            .query { rs, _ ->
                val id = rs.getObject("id", UUID::class.java)
                val type = fieldType(rs)
                BoundField(
                    id = id,
                    type = type,
                    validation = FieldValues.readValidation(type, json.readTree(rs.getString("validation"))),
                    options = options[id].orEmpty(),
                    required = rs.getBoolean("required"),
                    defaultValue = rs.getString("default_value")?.let(json::readTree),
                )
            }.list()
    }

    /**
     * Werte eines neuen Tickets. Der Standardwert füllt nur ein Feld, das in [input] fehlt; ein leerer Wert dort bleibt leer.
     * Ein Standardwert, der nicht mehr zur Prüfung passt, eine archivierte Auswahl oder ein Konto, das das Ticket nicht sieht,
     * füllt nicht. [sees] sagt, ob ein Konto das Ticket sehen darf.
     */
    fun forNewItem(
        bound: List<BoundField>,
        input: Map<UUID, JsonNode>,
        sees: (UUID) -> Boolean,
    ): Map<UUID, JsonNode> {
        checkKnown(bound, input.keys)
        return bound
            .mapNotNull { field ->
                val given = input[field.id]
                val value = if (given == null) usableDefault(field, sees) else parsed(field, given, null, sees)
                if (value == null && field.required) throw required()
                value?.let { field.id to it }
            }.toMap()
    }

    /** Was [input] an den Werten [current] ändert; Pflicht und Prüfung gelten nur für die Felder in [input]. */
    fun changes(
        bound: List<BoundField>,
        input: Map<UUID, JsonNode?>,
        current: Map<UUID, JsonNode>,
        sees: (UUID) -> Boolean,
    ): List<ValueChange> {
        checkKnown(bound, input.keys)
        return bound.filter { it.id in input }.mapNotNull { field ->
            val old = current[field.id]
            val new = input[field.id]?.let { parsed(field, it, old, sees) }
            if (new == null && field.required) throw required()
            ValueChange(field.id, old, new).takeUnless { isSame(old, new) }
        }
    }

    fun toJson(values: Map<UUID, JsonNode>): String = json.writeValueAsString(values.mapKeys { "${it.key}" })

    /** Ein unbekanntes und ein nicht gebundenes Feld antworten gleich, sonst verriete die Antwort Felder anderer Projekte. */
    private fun checkKnown(
        bound: List<BoundField>,
        ids: Set<UUID>,
    ) {
        if (!bound.map { it.id }.containsAll(ids)) throw WorkItemException("field.unknown", 400)
    }

    private fun parsed(
        field: BoundField,
        input: JsonNode,
        current: JsonNode?,
        sees: (UUID) -> Boolean,
    ): JsonNode? {
        val value = FieldValues.parse(field.type, field.validation, field.options, input, current) ?: return null
        // Das bisherige Konto bleibt gültig, auch wenn es die Sicht verloren hat (Spec 6.2).
        if (field.type == FieldType.USER && value != current && !sees(checkNotNull(uuidOf(value)))) throw valueInvalid()
        return value
    }

    private fun usableDefault(
        field: BoundField,
        sees: (UUID) -> Boolean,
    ): JsonNode? =
        try {
            field.defaultValue?.let { parsed(field, it, null, sees) }
        } catch (e: WorkItemException) {
            null
        }

    /** Eine Mehrfachauswahl ist auch dann gleich, wenn nur die Auswahlwerte seit dem Speichern umgeordnet wurden. */
    private fun isSame(
        old: JsonNode?,
        new: JsonNode?,
    ) = old == new || (old != null && new != null && old.isArray && new.isArray && old.toSet() == new.toSet())

    private fun options(fieldIds: Set<UUID>): Map<UUID, List<OptionRef>> =
        jdbc
            .sql("SELECT id, field_id, name, position, archived FROM field_option WHERE field_id IN (:fieldIds)")
            .param("fieldIds", fieldIds)
            .query { rs, _ ->
                rs.getObject("field_id", UUID::class.java) to
                    OptionRef(
                        id = rs.getObject("id", UUID::class.java),
                        name = rs.getString("name"),
                        position = rs.getInt("position"),
                        archived = rs.getBoolean("archived"),
                    )
            }.list()
            .groupBy({ it.first }, { it.second })

    private fun required() = WorkItemException("field.required", 400)
}
