package org.protrack.workitem

import org.junit.jupiter.api.BeforeEach
import org.protrack.common.Actor
import org.protrack.testsupport.TestData
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.util.UUID

/** Baum aus [WorkItemTreeTestBase], in dem `lead` und `deputy` Migrationen starten dürfen, dazu ein Administrator ohne Rolle. */
abstract class FieldMigrationTestBase : WorkItemTreeTestBase() {
    @Autowired protected lateinit var fields: Fields

    @Autowired protected lateinit var migrations: FieldMigrations

    @Autowired protected lateinit var json: JsonMapper

    protected lateinit var admin: Actor

    @BeforeEach
    fun migrationRights() {
        jdbc
            .sql(
                "INSERT INTO permission_scheme_grant (scheme_id, role_id, action) " +
                    "SELECT s.id, r.id, 'start_migration' FROM permission_scheme s, role r " +
                    "WHERE s.key = 'std' AND r.key IN ('lead', 'deputy')",
            ).update()
        admin = Actor.human(data.user("admin"))
        jdbc
            .sql("UPDATE app_user SET is_admin = true, status = 'active', password_hash = 'x' WHERE id = :id")
            .param("id", admin.id)
            .update()
    }

    protected fun json(raw: String): JsonNode = json.readTree(raw)

    /** Feld am Typ `epic`, ohne [scope] global, mit den Auswahlwerten [options]. */
    protected fun boundField(
        type: FieldType,
        vararg options: String,
        scope: UUID? = null,
        validation: String? = null,
        default: String? = null,
    ): Field {
        var field = fields.create(scope, FieldDraft("field", "Feld", type, validation?.let(::json)))
        if (options.isNotEmpty()) field = fields.setOptions(scope, field.id, 1, options.map { OptionDraft(null, it) })
        fields.bind(scope, epic, field.id, false, default?.let(::json), 0)
        return field
    }

    protected fun current(field: Field) = fields.find(field.projectId, field.id, withUsage = true)

    /** Ticket mit [value] im Feld, an den Diensten vorbei geschrieben, damit auch unzulässige Werte möglich sind. */
    protected fun itemWith(
        field: Field,
        value: String,
        rank: Int = 0,
        parent: WorkItem? = null,
        type: UUID = epic,
    ): WorkItem = item(type, parent, rank).also { put(it.id, field, value) }.let(::reload)

    protected fun put(
        itemId: UUID,
        field: Field,
        value: String,
    ) {
        jdbc
            .sql("UPDATE work_item SET custom = jsonb_build_object(CAST(:field AS text), CAST(:value AS jsonb)) WHERE id = :id")
            .param("field", "${field.id}")
            .param("value", value)
            .param("id", itemId)
            .update()
    }

    /** Gespeicherter Wert als JSON-Text, auch ohne Bindung; null, wenn keiner da ist. */
    protected fun stored(
        itemId: UUID,
        field: Field,
    ): JsonNode? =
        jdbc
            .sql("SELECT coalesce(custom -> CAST(:field AS text), 'null')::text FROM work_item WHERE id = :id")
            .param("field", "${field.id}")
            .param("id", itemId)
            .query(String::class.java)
            .single()
            .let(::json)
            .takeUnless { it.isNull }

    protected fun dryRun(
        field: Field,
        target: FieldType,
        create: Boolean = false,
        actor: Actor = if (field.projectId == null) admin else lead,
    ) = migrations.dryRun(actor, field.projectId, field.id, MigrationRequest(target, create))

    protected fun run(
        field: Field,
        target: FieldType,
        create: Boolean = false,
        onImpossible: OnImpossible = OnImpossible.ABORT,
        impossible: Long = 0,
        clearedDefaults: Int = 0,
        actor: Actor = if (field.projectId == null) admin else lead,
        revision: Long = current(field).revision,
    ) = migrations.run(
        actor,
        field.projectId,
        field.id,
        revision,
        MigrationRequest(target, create),
        onImpossible,
        impossible,
        clearedDefaults,
    )

    /** Legt Tickets 1 bis [count] mit dem Wert [value] (SQL über die Nummer `n`) an. */
    protected fun bulk(
        count: Int,
        value: String,
        field: Field,
        projectIds: TestData.ProjectIds = project,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO work_item (id, project_id, number, type_id, title, path, security_level_id, custom)
                SELECT gen_random_uuid(), :project, n, :type, 'T', CAST(n::text AS ltree), :level,
                       jsonb_build_object(CAST(:field AS text), $value)
                  FROM generate_series(1, :count) AS n
                """.trimIndent(),
            ).param("project", projectIds.id)
            .param("type", epic)
            .param("level", projectIds.securityLevelIds[0])
            .param("field", "${field.id}")
            .param("count", count)
            .update()
        jdbc
            .sql("INSERT INTO work_item_number_seq (project_id, next_number) VALUES (:project, :next)")
            .param("project", projectIds.id)
            .param("next", count + 1)
            .update()
    }

    /** Weiteres Projekt mit denselben Schemata, in dem `lead` seine Rolle hat. */
    protected fun secondProject(): TestData.ProjectIds {
        val permissions = jdbc.sql("SELECT id FROM permission_scheme WHERE key = 'std'").query(UUID::class.java).single()
        return data.project("FAR", permissions, schemeId).also {
            jdbc
                .sql(
                    "INSERT INTO project_member (project_id, role_id, group_id) " +
                        "SELECT :project, r.id, g.id FROM role r, user_group g WHERE r.key = 'lead' AND g.key = 'lead-g'",
                ).param("project", it.id)
                .update()
        }
    }
}
