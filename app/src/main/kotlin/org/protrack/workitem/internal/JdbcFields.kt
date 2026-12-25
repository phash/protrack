package org.protrack.workitem.internal

import org.protrack.common.UuidV7
import org.protrack.common.isEmptyText
import org.protrack.workitem.Field
import org.protrack.workitem.FieldBinding
import org.protrack.workitem.FieldChange
import org.protrack.workitem.FieldDraft
import org.protrack.workitem.FieldOption
import org.protrack.workitem.FieldType
import org.protrack.workitem.FieldValidation
import org.protrack.workitem.Fields
import org.protrack.workitem.OptionDraft
import org.protrack.workitem.OptionRef
import org.protrack.workitem.WorkItemException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.sql.ResultSet
import java.util.UUID

/** Schlüssel freier Felder: dieselbe Regel wie bei Typen und im CHECK `field_definition_key_check`. */
private val KEY = Regex("^[a-z][a-z0-9-]{1,31}$")
private val WITH_OPTIONS = setOf(FieldType.SELECT, FieldType.MULTI_SELECT)

/** Zeile gilt im Bereich `:projectId`; ohne Projekt trifft der Vergleich nie zu und es bleiben die globalen. */
private const val USABLE = "(project_id IS NULL OR project_id = CAST(:projectId AS uuid))"

/**
 * Freie Felder (Spec S1-2b 6.1). Sperren in der Reihenfolge aus Spec 7.1; Gegenstück beim Schreiben von Werten ist
 * [CustomValues]:
 *
 * - Anlegen sperrt die Tabelle gegen andere Änderungen, damit globaler und Projektschlüssel nicht gleichzeitig entstehen.
 * - Jede Änderung an einem Feld sperrt dessen Zeile `FOR UPDATE` und wartet damit auf Tickets, die gerade einen Wert dazu
 *   schreiben. Erst danach, in einer eigenen Anweisung, wird gelesen und geprüft, ob Feld oder Auswahl benutzt sind.
 * - Binden und Lösen sperren zuerst den Typ, dann das Feld. Die Sperre des Typs hält Tickets auf, die von der Bindung noch
 *   nichts wissen können, und sichert die Höchstzahl.
 *
 * Die Nutzung ([FieldUsage]) wird nur für Antworten an Verwaltende und für die Regeln beim Löschen ermittelt. Für Antworten
 * geschieht das erst nach dem Festschreiben ([change]): Sonst wartete jedes Ticket mit einem Wert zu diesem Feld darauf, und mit
 * ihm der Typ. Zwischen beidem kann sich die Nutzung ändern; sie ist ohnehin nur ein Stand des Augenblicks.
 */
@Repository
@Transactional
class JdbcFields(
    private val jdbc: JdbcClient,
    private val json: JsonMapper,
    private val usage: FieldUsage,
    transactions: PlatformTransactionManager,
) : Fields {
    private val transaction = TransactionTemplate(transactions)

    @Transactional(readOnly = true)
    override fun global(): List<Field> = load("f.project_id IS NULL").withUsage()

    @Transactional(readOnly = true)
    override fun usableIn(
        projectId: UUID,
        withUsage: Boolean,
    ): List<Field> {
        val usable = load("f.project_id IS NULL OR f.project_id = :projectId", "projectId" to projectId)
        if (!withUsage) return usable
        val own = usable.filter { it.projectId != null }.withUsage().associateBy { it.id }
        return usable.map { own[it.id] ?: it }
    }

    @Transactional(readOnly = true)
    override fun find(
        projectId: UUID?,
        id: UUID,
        withUsage: Boolean,
    ): Field {
        val field = load("f.id = :id", "id" to id).singleOrNull()?.takeIf { it.projectId == null || it.projectId == projectId }
        if (field == null) throw fieldNotFound()
        return if (withUsage && field.projectId == projectId) field.withUsage() else field
    }

    override fun create(
        projectId: UUID?,
        draft: FieldDraft,
    ): Field {
        if (!KEY.matches(draft.key)) throw WorkItemException("field.keyInvalid", 400)
        val name = fieldName(draft.name)
        val validation = FieldValues.readValidation(draft.dataType, draft.validation)
        jdbc.sql("LOCK TABLE field_definition IN SHARE ROW EXCLUSIVE MODE").update()
        checkKeyFree(projectId, draft.key)
        val id = UuidV7.generate()
        jdbc
            .sql(
                """
                INSERT INTO field_definition (id, key, name, data_type, project_id, validation)
                VALUES (:id, :key, :name, :dataType, CAST(:projectId AS uuid), CAST(:validation AS jsonb))
                """.trimIndent(),
            ).param("id", id)
            .param("key", draft.key)
            .param("name", name)
            .param("dataType", draft.dataType.key)
            .param("projectId", projectId)
            .param("validation", validationJson(validation))
            .update()
        return find(id).copy(inUse = false)
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    override fun update(
        projectId: UUID?,
        id: UUID,
        expectedRevision: Long,
        change: FieldChange,
    ): Field {
        val name = fieldName(change.name)
        return change(projectId, id, expectedRevision) { current -> updated(current, name, change.validation) }
    }

    private fun updated(
        current: Field,
        name: String,
        newValidation: JsonNode?,
    ): Field {
        val validation = FieldValues.readValidation(current.dataType, newValidation)
        if (name == current.name && validation == current.validation) return current
        jdbc
            .sql(
                "UPDATE field_definition SET name = :name, validation = CAST(:validation AS jsonb), revision = revision + 1 WHERE id = :id",
            ).param("name", name)
            .param("validation", validationJson(validation))
            .param("id", current.id)
            .update()
        return find(current.id)
    }

    override fun delete(
        projectId: UUID?,
        id: UUID,
    ) {
        lockField(projectId, id)
        if (usage.usedFields(listOf(id)).isNotEmpty()) throw WorkItemException("field.inUse", 409)
        jdbc.sql("DELETE FROM field_definition WHERE id = :id").param("id", id).update()
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    override fun setOptions(
        projectId: UUID?,
        id: UUID,
        expectedRevision: Long,
        options: List<OptionDraft>,
    ): Field {
        val drafts = options.map { it.copy(name = optionName(it.name)) }
        return change(projectId, id, expectedRevision) { current -> withOptions(current, drafts) }
    }

    private fun withOptions(
        current: Field,
        drafts: List<OptionDraft>,
    ): Field {
        checkOptions(current, drafts)
        val removed = current.options.map { it.id } - drafts.mapNotNull { it.id }.toSet()
        val used = if (removed.isEmpty()) emptySet() else usage.usedOptions(listOf(current.id))
        if (removed.any { it in used }) throw WorkItemException("field.optionInUse", 409)

        val target = drafts.mapIndexed { index, it -> OptionRef(it.id ?: UuidV7.generate(), it.name, index, it.archived) }
        if (target == current.options.map { it.ref() }) return current
        writeOptions(current.id, removed, target)
        jdbc.sql("UPDATE field_definition SET revision = revision + 1 WHERE id = :id").param("id", current.id).update()
        return find(current.id)
    }

    /**
     * Ändert das gesperrte Feld mit [write] in einer Transaktion und ermittelt danach die Nutzung für die Antwort. In einer
     * Transaktion des Aufrufers läuft beides dort.
     */
    private fun change(
        projectId: UUID?,
        id: UUID,
        expectedRevision: Long,
        write: (Field) -> Field,
    ): Field {
        val changed =
            transaction.execute {
                lockField(projectId, id)
                val current = find(id)
                checkRevision(current, expectedRevision)
                write(current)
            }
        return changed.withUsage()
    }

    @Transactional(readOnly = true)
    override fun bindings(
        projectId: UUID?,
        typeId: UUID,
    ): List<FieldBinding> {
        val typeExists =
            jdbc
                .sql("SELECT EXISTS (SELECT 1 FROM work_item_type WHERE id = :typeId AND $USABLE)")
                .param("typeId", typeId)
                .param("projectId", projectId)
                .query(Boolean::class.java)
                .single()
        if (!typeExists) throw typeNotFound()
        return jdbc
            .sql(
                """
                SELECT b.type_id, b.field_id, b.project_id, b.required, b.default_value::text AS default_value, b.position
                  FROM field_binding b
                  JOIN field_definition f ON f.id = b.field_id
                 WHERE b.type_id = :typeId AND (b.project_id IS NULL OR b.project_id = CAST(:projectId AS uuid))
                 ORDER BY b.position, f.key
                """.trimIndent(),
            ).param("typeId", typeId)
            .param("projectId", projectId)
            .query { rs, _ -> binding(rs) }
            .list()
    }

    override fun bind(
        projectId: UUID?,
        typeId: UUID,
        fieldId: UUID,
        required: Boolean,
        defaultValue: JsonNode?,
        position: Int,
    ): FieldBinding {
        if (position < 0) throw requestInvalid()
        val scope = lockPair(projectId, typeId, fieldId)
        val current = bindings(projectId, typeId).find { it.fieldId == fieldId }
        if (current == null && boundFields(typeId, scope) >= MAX_FIELDS) throw limitReached()
        val field = find(fieldId)
        val value =
            defaultValue?.let {
                FieldValues.parse(field.dataType, field.validation, field.options.map { o -> o.ref() }, it, current?.defaultValue)
            }
        jdbc
            .sql(
                """
                INSERT INTO field_binding (type_id, field_id, project_id, required, default_value, position)
                VALUES (:typeId, :fieldId, CAST(:projectId AS uuid), :required, CAST(:defaultValue AS jsonb), :position)
                ON CONFLICT (type_id, field_id) DO UPDATE
                   SET required = excluded.required, default_value = excluded.default_value, position = excluded.position
                """.trimIndent(),
            ).param("typeId", typeId)
            .param("fieldId", fieldId)
            .param("projectId", scope)
            .param("required", required)
            .param("defaultValue", value?.let(json::writeValueAsString))
            .param("position", position)
            .update()
        return FieldBinding(typeId, fieldId, scope, required, value, position)
    }

    override fun unbind(
        projectId: UUID?,
        typeId: UUID,
        fieldId: UUID,
    ) {
        lockPair(projectId, typeId, fieldId)
        val removed =
            jdbc
                .sql("DELETE FROM field_binding WHERE type_id = :typeId AND field_id = :fieldId")
                .param("typeId", typeId)
                .param("fieldId", fieldId)
                .update()
        if (removed == 0) throw fieldNotFound()
    }

    /** Sperrt Typ und Feld, beide im Bereich nutzbar, und liefert das Projekt der Bindung wie der Trigger `field_binding_scope`. */
    private fun lockPair(
        projectId: UUID?,
        typeId: UUID,
        fieldId: UUID,
    ): UUID? {
        val typeProject = lockUsable("work_item_type", projectId, typeId) ?: throw typeNotFound()
        val fieldProject = lockUsable("field_definition", projectId, fieldId) ?: throw fieldNotFound()
        val scope = fieldProject.id ?: typeProject.id
        if (projectId != null && scope == null) throw forbidden()
        return scope
    }

    /** Projekt einer Zeile; unterscheidet „global“ von „keine Zeile“. */
    private data class Owner(
        val id: UUID?,
    )

    private fun lockUsable(
        table: String,
        projectId: UUID?,
        id: UUID,
    ): Owner? =
        jdbc
            .sql("SELECT project_id FROM $table WHERE id = :id AND $USABLE FOR UPDATE")
            .param("id", id)
            .param("projectId", projectId)
            .query { rs, _ -> Owner(rs.getObject("project_id", UUID::class.java)) }
            .optional()
            .orElse(null)

    /**
     * Felder am Typ im Projekt [scope]; bei einer globalen Bindung in dem Projekt mit den meisten, denn sie kommt in jedem dazu.
     */
    private fun boundFields(
        typeId: UUID,
        scope: UUID?,
    ): Int =
        jdbc
            .sql(
                """
                SELECT (SELECT count(*) FROM field_binding WHERE type_id = :typeId AND project_id IS NULL)
                     + coalesce((SELECT max(n) FROM (SELECT count(*) AS n FROM field_binding
                                                      WHERE type_id = :typeId AND project_id IS NOT NULL
                                                        AND (CAST(:scope AS uuid) IS NULL OR project_id = :scope)
                                                      GROUP BY project_id) AS per_project), 0)
                """.trimIndent(),
            ).param("typeId", typeId)
            .param("scope", scope)
            .query(Int::class.java)
            .single()

    private fun lockField(
        projectId: UUID?,
        id: UUID,
    ) {
        jdbc
            .sql(
                "SELECT id FROM field_definition " +
                    "WHERE id = :id AND project_id IS NOT DISTINCT FROM CAST(:projectId AS uuid) FOR UPDATE",
            ).param("id", id)
            .param("projectId", projectId)
            .query(UUID::class.java)
            .optional()
            .orElseThrow { fieldNotFound() }
    }

    /** Global ist der Schlüssel vergeben, wenn ihn irgendein Feld trägt; im Projekt, wenn ihn ein nutzbares Feld trägt. */
    private fun checkKeyFree(
        projectId: UUID?,
        key: String,
    ) {
        val taken =
            jdbc
                .sql(
                    "SELECT EXISTS (SELECT 1 FROM field_definition WHERE key = :key AND (CAST(:projectId AS uuid) IS NULL OR $USABLE))",
                ).param("key", key)
                .param("projectId", projectId)
                .query(Boolean::class.java)
                .single()
        if (taken) throw WorkItemException("field.keyTaken", 409)
    }

    private fun checkRevision(
        current: Field,
        expectedRevision: Long,
    ) {
        if (current.revision != expectedRevision) throw WorkItemException("field.revisionConflict", 412)
    }

    /** Doppelte Namen meldete die Datenbank erst am Ende der Transaktion (V0025). */
    private fun checkOptions(
        field: Field,
        drafts: List<OptionDraft>,
    ) {
        if (field.dataType !in WITH_OPTIONS) throw optionInvalid()
        if (drafts.size > MAX_OPTIONS) throw limitReached()
        val ids = drafts.mapNotNull { it.id }
        val known = field.options.associateBy { it.id }
        if (ids.distinct().size != ids.size || !known.keys.containsAll(ids)) throw optionInvalid()
        if (drafts.distinctBy { it.name }.size != drafts.size) throw optionInvalid()
        val archivedRenamed =
            drafts.any { draft ->
                val old = draft.id?.let(known::getValue)
                old != null && old.name != draft.name && (old.archived || draft.archived)
            }
        if (archivedRenamed) throw optionInvalid()
    }

    private fun writeOptions(
        fieldId: UUID,
        removed: List<UUID>,
        target: List<OptionRef>,
    ) {
        if (removed.isNotEmpty()) jdbc.sql("DELETE FROM field_option WHERE id IN (:ids)").param("ids", removed).update()
        jdbc
            .sql(
                """
                INSERT INTO field_option (id, field_id, name, position, archived)
                SELECT o.id, :fieldId, o.name, o.position, o.archived
                  FROM jsonb_to_recordset(CAST(:options AS jsonb)) AS o (id uuid, name text, position integer, archived boolean)
                ON CONFLICT (id) DO UPDATE SET name = excluded.name, position = excluded.position, archived = excluded.archived
                """.trimIndent(),
            ).param("fieldId", fieldId)
            .param("options", json.writeValueAsString(target))
            .update()
        // Die aufgeschobenen Regeln hier prüfen statt erst beim Commit; danach gilt für den Rest der Transaktion wieder V0025.
        jdbc.sql("SET CONSTRAINTS field_option_name_uq, field_option_position_uq IMMEDIATE").update()
        jdbc.sql("SET CONSTRAINTS field_option_name_uq, field_option_position_uq DEFERRED").update()
    }

    private fun fieldName(raw: String) = checkedName(raw) ?: throw WorkItemException("field.nameInvalid", 400)

    private fun optionName(raw: String) = checkedName(raw) ?: throw optionInvalid()

    /** Name ohne Leerraum am Rand; null, wenn er leer oder zu lang ist. */
    private fun checkedName(raw: String): String? {
        checkStorable(raw)
        return raw.trim().takeIf { !isEmptyText(it) && codePoints(it) <= MAX_NAME }
    }

    private fun validationJson(validation: FieldValidation) = json.writeValueAsString(FieldValues.writeValidation(validation))

    private fun find(id: UUID): Field = load("f.id = :id", "id" to id).single()

    /**
     * Felder ohne ihre Nutzung. Zuerst die Felder, dann die Auswahl: Ändert sich die Auswahl dazwischen, ist die Revision zu
     * alt und nie zu neu.
     */
    private fun load(
        condition: String,
        vararg params: Pair<String, Any>,
    ): List<Field> {
        val fields =
            jdbc
                .sql(
                    """
                    SELECT f.id, f.key, f.name, f.data_type, f.project_id, f.validation::text AS validation, f.revision
                      FROM field_definition f WHERE $condition ORDER BY f.key
                    """.trimIndent(),
                ).params(params.toMap())
                .query { rs, _ -> field(rs) }
                .list()
        val options = options(fields.filter { it.dataType in WITH_OPTIONS }.map { it.id })
        return fields.map { it.copy(options = options[it.id].orEmpty()) }
    }

    private fun options(fieldIds: List<UUID>): Map<UUID, List<FieldOption>> {
        if (fieldIds.isEmpty()) return emptyMap()
        return jdbc
            .sql(
                "SELECT id, field_id, name, position, archived FROM field_option WHERE field_id IN (:fieldIds) ORDER BY position",
            ).param("fieldIds", fieldIds)
            .query { rs, _ -> rs.getObject("field_id", UUID::class.java) to option(rs) }
            .list()
            .groupBy({ it.first }, { it.second })
    }

    private fun Field.withUsage() = listOf(this).withUsage().single()

    /** Dieselben Felder mit ihrer Nutzung, je eine Abfrage für alle Felder und alle Auswahlwerte. */
    private fun List<Field>.withUsage(): List<Field> {
        val usedFields = usage.usedFields(map { it.id })
        val usedOptions = usage.usedOptions(filter { it.options.isNotEmpty() }.map { it.id })
        return map { field ->
            field.copy(
                inUse = field.id in usedFields,
                options = field.options.map { it.copy(inUse = it.id in usedOptions) },
            )
        }
    }

    private fun field(rs: ResultSet): Field {
        val type = fieldType(rs)
        return Field(
            id = rs.getObject("id", UUID::class.java),
            key = rs.getString("key"),
            name = rs.getString("name"),
            dataType = type,
            projectId = rs.getObject("project_id", UUID::class.java),
            validation = FieldValues.readValidation(type, json.readTree(rs.getString("validation"))),
            options = emptyList(),
            inUse = null,
            revision = rs.getLong("revision"),
        )
    }

    private fun option(rs: ResultSet) =
        FieldOption(
            id = rs.getObject("id", UUID::class.java),
            name = rs.getString("name"),
            position = rs.getInt("position"),
            archived = rs.getBoolean("archived"),
            inUse = null,
        )

    private fun binding(rs: ResultSet) =
        FieldBinding(
            typeId = rs.getObject("type_id", UUID::class.java),
            fieldId = rs.getObject("field_id", UUID::class.java),
            projectId = rs.getObject("project_id", UUID::class.java),
            required = rs.getBoolean("required"),
            defaultValue = rs.getString("default_value")?.let(json::readTree),
            position = rs.getInt("position"),
        )

    private fun FieldOption.ref() = OptionRef(id, name, position, archived)

    private fun fieldNotFound() = WorkItemException("field.notFound", 404)

    private fun typeNotFound() = WorkItemException("type.notFound", 404)

    private fun optionInvalid() = WorkItemException("field.optionInvalid", 400)

    private fun limitReached() = WorkItemException("field.limitReached", 409)

    private companion object {
        const val MAX_NAME = 100
        const val MAX_FIELDS = 50
        const val MAX_OPTIONS = 200
    }
}

internal fun fieldType(rs: ResultSet): FieldType =
    rs.getString("data_type").let { checkNotNull(FieldType.fromKey(it)) { "unknown data type $it" } }
