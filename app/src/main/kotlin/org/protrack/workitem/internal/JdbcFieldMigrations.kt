package org.protrack.workitem.internal

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.UuidV7
import org.protrack.identity.AccountStatus
import org.protrack.identity.Accounts
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.Projects
import org.protrack.workitem.FieldMigrations
import org.protrack.workitem.FieldType
import org.protrack.workitem.MigrationReport
import org.protrack.workitem.MigrationRequest
import org.protrack.workitem.OnImpossible
import org.protrack.workitem.OptionRef
import org.protrack.workitem.WorkItemException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.ConnectionHolder
import org.springframework.stereotype.Repository
import org.springframework.transaction.TransactionTimedOutException
import org.springframework.transaction.annotation.Isolation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronizationManager
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.sql.SQLException
import java.util.UUID
import javax.sql.DataSource

/**
 * Wechsel des Datentyps (Spec S1-2b 7.5). Der Lauf sperrt nach Spec 7.1:
 *
 * 1. die Zeile des Felds `FOR UPDATE`. Wer einen Wert dazu schreibt, hält sie `FOR SHARE` ([CustomValues]); danach entsteht,
 *    ändert und verschwindet also kein Wert, kein Standardwert und kein Auswahlwert des Felds. Einen Typ sperrt der Lauf nie:
 *    Binden hält den Typ und wartet auf das Feld.
 * 2. die Zeilen in `work_item_number_seq` aller Projekte mit Werten, nach Projekt-ID. Welche das sind, steht erst nach 1 fest.
 *    Umhängen und Stufe setzen halten sie, bevor sie mehrere Tickets sperren, in anderer Reihenfolge als hier.
 * 3. alle Tickets mit Wert, nach Projekt und Nummer, bevor der erste Eintrag der Historie entsteht. Geschrieben wird jedes mit
 *    genau einem `UPDATE` ([JdbcWorkItems.write] nennt den Grund). Sichtbarkeitsschema und Projekt braucht er nicht: Weder Stufe
 *    noch Elternteil ändern sich.
 * 4. zuletzt das Konto des Handelnden, durch den Fremdschlüssel der Historie. Hielte der Lauf es schon, während er auf ein Ticket
 *    wartet, verklemmte er sich mit dessen Schreiber und jedem, der Konten `FOR UPDATE` sperrt. `identity` sperrt sie schwächer;
 *    die Reihenfolge bleibt als zweite Sicherung.
 *
 * Alles nach einer Sperre lesen eigene Anweisungen, denn nur sie sehen, was während des Wartens festgeschrieben wurde. Der
 * Probelauf sperrt nichts und liest alles in einem Stand (`REPEATABLE READ`).
 *
 * Speicher: Von allen Tickets stehen nur die IDs im Speicher, dazu die verschiedenen fehlenden Auswahlnamen (je höchstens 100
 * Zeichen); Werte liest und schreibt er in Blöcken zu [BLOCK].
 */
@Repository
@Transactional
class JdbcFieldMigrations(
    private val jdbc: JdbcClient,
    private val dataSource: DataSource,
    private val json: JsonMapper,
    private val access: ProjectAccess,
    private val projects: Projects,
    private val accounts: Accounts,
    private val activity: ActivityLog,
) : FieldMigrations {
    private data class Source(
        val type: FieldType,
        val revision: Long,
    )

    private data class Ticket(
        val id: UUID,
        val projectId: UUID,
        val number: Long,
        val levelId: UUID,
        val value: JsonNode,
    )

    private class Values(
        val ticketIds: List<UUID>,
        val projectIds: Set<UUID>,
    )

    /** Standardwert der Bindung an [typeId]. */
    private data class Default(
        val typeId: UUID,
        val value: JsonNode,
    )

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    override fun dryRun(
        actor: Actor,
        projectId: UUID?,
        fieldId: UUID,
        request: MigrationRequest,
    ): MigrationReport {
        checkRights(actor, projectId)
        val source = source(projectId, fieldId, "")
        checkAllowed(source, request)
        return count(actor, fieldId, valuesOf(fieldId), Conversion(source.type, request.target, options(fieldId)), request).report()
    }

    /**
     * Spring gibt jeder Anweisung den Rest der Zeit mit; danach bricht PostgreSQL sie ab, auch beim Warten auf eine Sperre. Beginnt nach
     * Ablauf noch eine, wirft Spring selbst. In beiden Fällen macht die Transaktion alles rückgängig.
     */
    @Transactional(timeoutString = "\${protrack.field-migration-seconds}")
    override fun run(
        actor: Actor,
        projectId: UUID?,
        fieldId: UUID,
        expectedRevision: Long,
        request: MigrationRequest,
        onImpossible: OnImpossible,
        expectedImpossible: Long,
        expectedClearedDefaults: Int,
    ): MigrationReport =
        try {
            migrate(actor, projectId, fieldId, expectedRevision, request, onImpossible, expectedImpossible, expectedClearedDefaults)
        } catch (e: Exception) {
            if (!isOutOfTime(e)) throw e
            throw WorkItemException("fieldMigration.tooSlow", 422)
        }

    /** PostgreSQL meldet jeden Abbruch gleich, auch den durch die Verwaltung der Datenbank; am Ablauf liegt er erst nach der Frist. */
    private fun isOutOfTime(e: Throwable): Boolean {
        val causes = generateSequence(e) { it.cause }
        if (causes.any { it is TransactionTimedOutException }) return true
        val deadline = (TransactionSynchronizationManager.getResource(dataSource) as? ConnectionHolder)?.deadline ?: return false
        return causes.any { (it as? SQLException)?.sqlState == QUERY_CANCELED } && deadline.time <= System.currentTimeMillis()
    }

    private fun migrate(
        actor: Actor,
        projectId: UUID?,
        fieldId: UUID,
        expectedRevision: Long,
        request: MigrationRequest,
        onImpossible: OnImpossible,
        expectedImpossible: Long,
        expectedClearedDefaults: Int,
    ): MigrationReport {
        checkRights(actor, projectId)
        val source = source(projectId, fieldId, "FOR UPDATE")
        checkRights(actor, projectId)
        if (source.revision != expectedRevision) throw WorkItemException("field.revisionConflict", 412)
        checkAllowed(source, request)
        val values = valuesOf(fieldId)
        lockTrees(values.projectIds)
        lockTickets(fieldId)

        val conversion = Conversion(source.type, request.target, options(fieldId))
        val count = count(actor, fieldId, values, conversion, request)
        if (count.impossible != expectedImpossible || count.clearedDefaults != expectedClearedDefaults) {
            throw WorkItemException("fieldMigration.reportOutdated", 409)
        }
        if (count.impossible > 0 && onImpossible == OnImpossible.ABORT) throw WorkItemException("fieldMigration.impossibleValues", 409)

        conversion.options += createOptions(fieldId, conversion.options, count.newOptions)
        values.ticketIds.chunked(BLOCK).forEach { ids ->
            val changes =
                tickets(fieldId, ids)
                    .map { it.id to ValueChange(fieldId, it.value, conversion.valueOf(it.value)) }
                    .filter { (_, change) -> change.old != change.new }
            write(fieldId, changes)
            activity.recordMigration(actor, fieldId, changes)
        }
        convertDefaults(fieldId, conversion)
        if (request.target !in WITH_OPTIONS) jdbc.sql("DELETE FROM field_option WHERE field_id = :id").param("id", fieldId).update()
        jdbc
            .sql("UPDATE field_definition SET data_type = :type, validation = '{}', revision = revision + 1 WHERE id = :id")
            .param("type", request.target.key)
            .param("id", fieldId)
            .update()
        return count.report()
    }

    /** Umwandlung eines Felds; merkt sich die Namen der Konten, damit Zählen und Schreiben eines Laufs dieselben nutzen. */
    private inner class Conversion(
        private val from: FieldType,
        private val to: FieldType,
        var options: List<OptionRef>,
    ) {
        private val userNames = mutableMapOf<UUID, String>()
        private val asked = mutableSetOf<UUID>()

        fun convert(value: JsonNode): Converted {
            if (from == FieldType.USER) {
                uuidOf(value)?.takeIf(asked::add)?.let { id -> accounts.find(id)?.let { userNames[id] = it.displayName } }
            }
            return FieldConversion.convert(from, to, value, options, userNames)
        }

        /** Neuer Wert; null, wenn es keinen gibt. */
        fun valueOf(value: JsonNode): JsonNode? = (convert(value) as? Converted.Value)?.value
    }

    /** Fehlender Auswahlname: Zahl der Tickets, und ob ihn ein sichtbares Ticket oder ein Standardwert nennt. */
    private class MissingName(
        var tickets: Long = 0,
        var isNamed: Boolean = false,
    )

    /**
     * Zählt und sammelt, was der Bericht nennt; dieselbe Klasse für Probelauf und Lauf. Ob ein fehlender Name angelegt werden darf,
     * steht erst fest, wenn alle Tickets und Standardwerte gelesen sind ([finish]): Ein sichtbares Ticket kann ihn nach einem
     * unsichtbaren nennen. Der Lauf legt genau [newOptions] an, also die Namen, mit denen gezählt wurde.
     */
    private inner class Count(
        private val actor: Actor,
        private val conversion: Conversion,
        private val createMissing: Boolean,
        private val total: Int,
    ) {
        private val visibleLevels = mutableMapOf<UUID, Set<UUID>>()
        private val examples = mutableListOf<Ticket>()
        private val missing = mutableMapOf<String, MissingName>()

        /** Anzulegende Namen, sortiert; ein Name nur aus unsichtbaren Tickets gehört nie dazu (Spec 7.5). */
        var newOptions = emptyList<String>()
            private set
        var impossible = 0L
            private set
        var clearedDefaults = 0
            private set

        fun add(ticket: Ticket) {
            when (val converted = conversion.convert(ticket.value)) {
                is Converted.Value -> {}

                is Converted.MissingOption -> {
                    val name = missing.getOrPut(converted.name, ::MissingName)
                    name.tickets++
                    name.isNamed = name.isNamed || isVisible(ticket)
                    if (!createMissing) addExample(ticket)
                }

                Converted.Impossible -> {
                    impossible++
                    addExample(ticket)
                }
            }
        }

        fun addDefault(value: JsonNode) {
            when (val converted = conversion.convert(value)) {
                is Converted.Value -> {}

                is Converted.MissingOption -> {
                    missing.getOrPut(converted.name, ::MissingName).isNamed = true
                    if (!createMissing) clearedDefaults++
                }

                Converted.Impossible -> {
                    clearedDefaults++
                }
            }
        }

        /** Nach dem letzten Wert. Die Grenze zählt nur anzulegende Namen, sonst verriete der Fehler verborgene. */
        fun finish() {
            if (createMissing) newOptions = namedMissing()
            if (newOptions.isNotEmpty() && conversion.options.size + newOptions.size > MAX_OPTIONS) {
                throw WorkItemException("fieldMigration.tooManyOptions", 409)
            }
            impossible += missing.values.filter { !(createMissing && it.isNamed) }.sumOf { it.tickets }
        }

        private fun namedMissing() = missing.filterValues { it.isNamed }.keys.sorted()

        private fun addExample(ticket: Ticket) {
            if (examples.size < MAX_EXAMPLES && isVisible(ticket)) examples += ticket
        }

        private fun isVisible(ticket: Ticket): Boolean =
            ticket.levelId in
                visibleLevels.getOrPut(ticket.projectId) {
                    access.clearedLevels(actor, ticket.projectId, PermissionAction.VIEW)
                }

        fun report(): MigrationReport {
            val keys = if (examples.isEmpty()) emptyMap() else projects.list().associate { it.id to it.key }
            return MigrationReport(
                total = total.toLong(),
                convertible = total - impossible,
                impossible = impossible,
                examples = examples.map { MigrationReport.Example(keys.getValue(it.projectId), it.number, it.value) },
                missingOptions = namedMissing().take(MAX_OPTIONS),
                otherMissingOptions = missing.values.count { !it.isNamed },
                clearedDefaults = clearedDefaults,
            )
        }
    }

    private fun count(
        actor: Actor,
        fieldId: UUID,
        values: Values,
        conversion: Conversion,
        request: MigrationRequest,
    ): Count {
        val count = Count(actor, conversion, request.createMissingOptions, values.ticketIds.size)
        values.ticketIds.chunked(BLOCK).forEach { ids -> tickets(fieldId, ids).forEach(count::add) }
        defaults(fieldId).forEach { count.addDefault(it.value) }
        count.finish()
        return count
    }

    private fun checkRights(
        actor: Actor,
        projectId: UUID?,
    ) {
        // Vor der Sicht auf das Projekt, wie ein geschlossener Endpunkt (Spec S1-7 4.4): Jeder Agent bekommt dieselbe Antwort.
        if (actor.kind == ActorKind.AGENT) throw forbidden()
        val isAdmin = actor.principalId?.let(accounts::find)?.let { it.isAdmin && it.status == AccountStatus.ACTIVE } == true
        if (projectId == null) {
            if (!isAdmin) throw forbidden()
            return
        }
        if (!isAdmin && !access.can(actor, projectId, PermissionAction.VIEW)) throw WorkItemException("project.notFound", 404)
        if (!access.can(actor, projectId, PermissionAction.START_MIGRATION)) throw forbidden()
    }

    private fun checkAllowed(
        source: Source,
        request: MigrationRequest,
    ) {
        if (!FieldConversion.allowed(source.type, request.target)) throw WorkItemException("fieldMigration.notAllowed", 400)
    }

    private fun source(
        projectId: UUID?,
        fieldId: UUID,
        lock: String,
    ): Source =
        jdbc
            .sql(
                "SELECT data_type, revision FROM field_definition " +
                    "WHERE id = :id AND project_id IS NOT DISTINCT FROM CAST(:projectId AS uuid) $lock",
            ).param("id", fieldId)
            .param("projectId", projectId)
            .query { rs, _ -> Source(fieldType(rs), rs.getLong("revision")) }
            .optional()
            .orElseThrow { WorkItemException("field.notFound", 404) }

    private fun options(fieldId: UUID): List<OptionRef> =
        jdbc
            .sql("SELECT id, name, position, archived FROM field_option WHERE field_id = :fieldId ORDER BY position")
            .param("fieldId", fieldId)
            .query { rs, _ ->
                OptionRef(rs.getObject("id", UUID::class.java), rs.getString("name"), rs.getInt("position"), rs.getBoolean("archived"))
            }.list()

    /** Tickets mit Wert nach Projekt und Nummer; über der Grenze `fieldMigration.tooLarge`, ohne alle zu lesen. */
    private fun valuesOf(fieldId: UUID): Values {
        val rows =
            jdbc
                .sql(VALUES)
                .param("fieldId", "$fieldId")
                .param("limit", MAX_TICKETS + 1)
                .query { rs, _ -> rs.getObject("id", UUID::class.java) to rs.getObject("project_id", UUID::class.java) }
                .list()
        if (rows.size > MAX_TICKETS) throw WorkItemException("fieldMigration.tooLarge", 409)
        return Values(rows.map { it.first }, rows.mapTo(mutableSetOf()) { it.second })
    }

    /** Jedes Projekt mit Tickets hat einen Zähler, denn aus ihm stammen deren Nummern. */
    private fun lockTrees(projectIds: Set<UUID>) {
        if (projectIds.isEmpty()) return
        jdbc
            .sql("SELECT next_number FROM work_item_number_seq WHERE project_id IN (:ids) ORDER BY project_id FOR UPDATE")
            .param("ids", projectIds)
            .query(Long::class.java)
            .list()
    }

    /** Welche Tickets einen Wert tragen, steht seit der Sperre des Felds fest. */
    private fun lockTickets(fieldId: UUID) {
        jdbc
            .sql(
                """
                SELECT count(*) FROM (SELECT id FROM work_item WHERE custom ?? CAST(:fieldId AS text)
                                       ORDER BY project_id, number FOR NO KEY UPDATE) AS locked
                """.trimIndent(),
            ).param("fieldId", "$fieldId")
            .query(Long::class.java)
            .single()
    }

    private fun tickets(
        fieldId: UUID,
        ids: List<UUID>,
    ): List<Ticket> =
        jdbc
            .sql(
                """
                SELECT id, project_id, number, security_level_id, (custom -> CAST(:fieldId AS text))::text AS value
                  FROM work_item
                 WHERE id = ANY (CAST(string_to_array(:ids, ',') AS uuid[]))
                 ORDER BY project_id, number
                """.trimIndent(),
            ).param("fieldId", "$fieldId")
            .param("ids", ids.joinToString(","))
            .query { rs, _ ->
                Ticket(
                    id = rs.getObject("id", UUID::class.java),
                    projectId = rs.getObject("project_id", UUID::class.java),
                    number = rs.getLong("number"),
                    levelId = rs.getObject("security_level_id", UUID::class.java),
                    value = json.readTree(rs.getString("value")),
                )
            }.list()

    /** Nur dieses Feld ändert sich in `custom`; was andere gleichzeitig am Ticket geändert haben, bleibt. */
    private fun write(
        fieldId: UUID,
        changes: List<Pair<UUID, ValueChange>>,
    ) {
        if (changes.isEmpty()) return
        val written =
            jdbc
                .sql(
                    """
                    UPDATE work_item w
                       SET custom = CASE WHEN c.value IS NULL THEN w.custom - CAST(:fieldId AS text)
                                         ELSE w.custom || jsonb_build_object(CAST(:fieldId AS text), c.value) END,
                           revision = w.revision + 1
                      FROM jsonb_to_recordset(CAST(:changes AS jsonb)) AS c (id uuid, value jsonb)
                     WHERE w.id = c.id
                    """.trimIndent(),
                ).param("fieldId", "$fieldId")
                .param("changes", json.writeValueAsString(changes.map { (id, change) -> mapOf("id" to id, "value" to change.new) }))
                .update()
        check(written == changes.size) { "$written of ${changes.size} tickets written" }
    }

    /** Neue Auswahlwerte in dieser Reihenfolge hinter den vorhandenen. */
    private fun createOptions(
        fieldId: UUID,
        existing: List<OptionRef>,
        names: List<String>,
    ): List<OptionRef> {
        val first = (existing.maxOfOrNull { it.position } ?: -1) + 1
        val created = names.mapIndexed { index, name -> OptionRef(UuidV7.generate(), name, first + index, false) }
        created.forEach {
            jdbc
                .sql("INSERT INTO field_option (id, field_id, name, position) VALUES (:id, :fieldId, :name, :position)")
                .param("id", it.id)
                .param("fieldId", fieldId)
                .param("name", it.name)
                .param("position", it.position)
                .update()
        }
        return created
    }

    private fun defaults(fieldId: UUID): List<Default> =
        jdbc
            .sql(
                "SELECT type_id, default_value::text AS default_value FROM field_binding " +
                    "WHERE field_id = :fieldId AND default_value IS NOT NULL ORDER BY type_id",
            ).param("fieldId", fieldId)
            .query { rs, _ -> Default(rs.getObject("type_id", UUID::class.java), json.readTree(rs.getString("default_value"))) }
            .list()

    /** Löscht jemand gleichzeitig den Typ, ist die Bindung danach weg und nichts zu tun. */
    private fun convertDefaults(
        fieldId: UUID,
        conversion: Conversion,
    ) = defaults(fieldId).forEach { default ->
        jdbc
            .sql(
                "UPDATE field_binding SET default_value = CAST(:value AS jsonb) WHERE type_id = :typeId AND field_id = :fieldId",
            ).param("value", conversion.valueOf(default.value)?.let(json::writeValueAsString))
            .param("typeId", default.typeId)
            .param("fieldId", fieldId)
            .update()
    }

    companion object {
        private const val BLOCK = 1_000

        /** SQLSTATE `query_canceled`: Der Treiber hat die Anweisung nach Ablauf der Zeit abgebrochen. */
        private const val QUERY_CANCELED = "57014"
        private const val MAX_TICKETS = 100_000
        private const val MAX_EXAMPLES = 20
        private const val MAX_OPTIONS = 200
        private val WITH_OPTIONS = setOf(FieldType.SELECT, FieldType.MULTI_SELECT)

        /**
         * Tickets mit einem Wert zu `:fieldId`, höchstens `:limit`. Als `MATERIALIZED` plant PostgreSQL die innere Abfrage für alle
         * Treffer und nutzt `work_item_custom_gin`; sonst zöge die Grenze den Lauf über alle Tickets vor.
         */
        internal const val VALUES =
            "WITH hits AS MATERIALIZED (SELECT id, project_id, number FROM work_item WHERE custom ?? CAST(:fieldId AS text)) " +
                "SELECT id, project_id FROM (SELECT * FROM hits LIMIT :limit) AS h ORDER BY project_id, number"
    }
}
