package org.protrack.testsupport

import org.protrack.common.UuidV7
import org.protrack.project.AgentLimitMode
import org.protrack.project.PermissionAction
import org.protrack.workflow.WorkflowTemplates
import org.protrack.workflow.internal.BpmnGenerator
import org.springframework.jdbc.core.simple.JdbcClient
import java.security.MessageDigest
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import java.util.UUID

/** Legt Testzeilen direkt per SQL an; jede ID ist eine UUIDv7, `display_name` und `name` sind gleich dem Schlüssel. */
class TestData(
    private val jdbc: JdbcClient,
) {
    fun user(login: String): UUID = insert("INSERT INTO app_user (id, login, display_name) VALUES (:id, :login, :login)", "login" to login)

    fun group(key: String): UUID = insert("INSERT INTO user_group (id, key, name) VALUES (:id, :key, :key)", "key" to key)

    fun groupMember(
        groupId: UUID,
        userId: UUID,
    ) {
        jdbc
            .sql("INSERT INTO group_member (group_id, user_id) VALUES (:groupId, :userId)")
            .param("groupId", groupId)
            .param("userId", userId)
            .update()
    }

    /** Globale Rolle; `name` gleich dem Schlüssel. */
    fun role(key: String): UUID = insert("INSERT INTO role (id, key, name) VALUES (:id, :key, :key)", "key" to key)

    /** Rechteschema mit Vorgabe Agentengrenze `off`; [grants] Rolle -> Aktionen. */
    fun permissionScheme(
        key: String,
        grants: Map<UUID, Set<PermissionAction>>,
    ): UUID {
        val id = insert("INSERT INTO permission_scheme (id, key, name) VALUES (:id, :key, :key)", "key" to key)
        grants.forEach { (roleId, actions) ->
            actions.forEach { action ->
                jdbc
                    .sql("INSERT INTO permission_scheme_grant (scheme_id, role_id, action) VALUES (:schemeId, :roleId, :action)")
                    .param("schemeId", id)
                    .param("roleId", roleId)
                    .param("action", action.key)
                    .update()
            }
        }
        return id
    }

    data class SecuritySchemeIds(
        val id: UUID,
        val levelIds: List<UUID>,
    )

    /**
     * Sichtbarkeitsschema mit den Stufen [levels]; der Index ist der Rang (0 = offenste Stufe). [clearances] Rolle -> Rang der
     * Freigabestufe; eine Rolle ohne Eintrag sieht nur Rang 0.
     */
    fun securityScheme(
        key: String,
        levels: List<String>,
        clearances: Map<UUID, Int> = emptyMap(),
    ): SecuritySchemeIds {
        val id = insert("INSERT INTO security_scheme (id, key, name) VALUES (:id, :key, :key)", "key" to key)
        val levelIds =
            levels.mapIndexed { rank, levelKey ->
                insert(
                    "INSERT INTO security_scheme_level (id, scheme_id, key, name, rank) VALUES (:id, :schemeId, :key, :key, :rank)",
                    "schemeId" to id,
                    "key" to levelKey,
                    "rank" to rank,
                )
            }
        clearances.forEach { (roleId, rank) ->
            jdbc
                .sql("INSERT INTO security_scheme_clearance (scheme_id, role_id, level_id) VALUES (:schemeId, :roleId, :levelId)")
                .param("schemeId", id)
                .param("roleId", roleId)
                .param("levelId", levelIds[rank])
                .update()
        }
        return SecuritySchemeIds(id, levelIds)
    }

    data class ProjectIds(
        val id: UUID,
        val securityLevelIds: List<UUID>,
    )

    /** Projekt mit einer `security_level`-Zeile je Stufe des Sichtbarkeitsschemas (Index = Rang); Vorgabestufe ist Rang 0. */
    fun project(
        key: String,
        permissionSchemeId: UUID,
        securitySchemeId: UUID,
        timeZone: String = "Europe/Berlin",
    ): ProjectIds {
        val schemeLevels =
            jdbc
                .sql("SELECT id FROM security_scheme_level WHERE scheme_id = :schemeId ORDER BY rank")
                .param("schemeId", securitySchemeId)
                .query(UUID::class.java)
                .list()
        val id =
            insert(
                """
                INSERT INTO project (id, key, name, time_zone, permission_scheme_id, security_scheme_id, default_level_id)
                VALUES (:id, :key, :key, :timeZone, :permissionSchemeId, :securitySchemeId, :defaultLevelId)
                """.trimIndent(),
                "key" to key,
                "timeZone" to timeZone,
                "permissionSchemeId" to permissionSchemeId,
                "securitySchemeId" to securitySchemeId,
                "defaultLevelId" to schemeLevels.first(),
            )
        val levelIds =
            schemeLevels.map { schemeLevelId ->
                insert(
                    "INSERT INTO security_level (id, project_id, scheme_id, scheme_level_id) " +
                        "VALUES (:id, :projectId, :schemeId, :schemeLevelId)",
                    "projectId" to id,
                    "schemeId" to securitySchemeId,
                    "schemeLevelId" to schemeLevelId,
                )
            }
        return ProjectIds(id, levelIds)
    }

    /**
     * Projekt mit eigenem leeren Rechteschema und eigenem Sichtbarkeitsschema mit den Stufen [levels] (Index = Rang), für Tests,
     * die nur Projekt und Stufen brauchen; Schlüssel der Schemata gleich [key].
     */
    fun projectWithLevels(
        key: String,
        levels: List<String> = listOf("public"),
    ): ProjectIds = project(key, permissionScheme(key, emptyMap()), securityScheme(key, levels).id)

    fun member(
        projectId: UUID,
        roleId: UUID,
        groupId: UUID,
    ) {
        jdbc
            .sql("INSERT INTO project_member (project_id, role_id, group_id) VALUES (:projectId, :roleId, :groupId)")
            .param("projectId", projectId)
            .param("roleId", roleId)
            .param("groupId", groupId)
            .update()
    }

    /** Setzt die Agentengrenze; [project] legt keine an, und ohne Zeile darf dort kein Agent etwas. */
    fun agentLimit(
        projectId: UUID,
        mode: AgentLimitMode = AgentLimitMode.READ_WRITE,
        actions: Set<PermissionAction>? = null,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO project_agent_limit (project_id, mode, actions) VALUES (:projectId, :mode, string_to_array(:actions, ','))
                ON CONFLICT (project_id) DO UPDATE SET mode = excluded.mode, actions = excluded.actions
                """.trimIndent(),
            ).param("projectId", projectId)
            .param("mode", mode.key)
            .param("actions", actions?.joinToString(",") { it.key })
            .update()
    }

    /**
     * Gültiger Token von [userId], dessen Klartext niemand kennt; [projectIds] null heißt alle Projekte, eine leere Menge keines. Wirken
     * kann er erst mit [agentLimit].
     */
    fun token(
        userId: UUID,
        projectIds: Set<UUID>? = null,
        actions: Set<PermissionAction> = PermissionAction.entries.filterNot { it.agentBlocked }.toSet(),
    ): UUID {
        val id =
            insert(
                """
                INSERT INTO access_token (id, user_id, name, token_hash, all_projects, expires_at)
                VALUES (:id, :userId, 'token', sha256(uuid_send(:id)), :allProjects, now() + interval '720 hours')
                """.trimIndent(),
                "userId" to userId,
                "allProjects" to (projectIds == null),
            )
        actions.forEach {
            jdbc
                .sql("INSERT INTO access_token_action (token_id, action) VALUES (:id, :action)")
                .param("id", id)
                .param("action", it.key)
                .update()
        }
        projectIds?.forEach {
            jdbc
                .sql("INSERT INTO access_token_project (token_id, project_id) VALUES (:id, :projectId)")
                .param("id", id)
                .param("projectId", it)
                .update()
        }
        return id
    }

    /** Wie [token], mit dem Klartext für Anfragen über HTTP. Er folgt aus der ID und gilt nur in Tests. */
    fun usableToken(
        userId: UUID,
        projectIds: Set<UUID>? = null,
        actions: Set<PermissionAction> = PermissionAction.entries.filterNot { it.agentBlocked }.toSet(),
    ): Pair<UUID, String> {
        val id = token(userId, projectIds, actions)
        val secret = "ptk_" + Base64.getUrlEncoder().withoutPadding().encodeToString(sha256("$id"))
        jdbc
            .sql("UPDATE access_token SET token_hash = :hash WHERE id = :id")
            .param("hash", sha256(secret))
            .param("id", id)
            .update()
        return id to secret
    }

    private fun sha256(text: String) = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())

    /** Merkt vor, dass der Token im Projekt gewirkt hat. */
    fun tokenUse(
        projectId: UUID,
        tokenId: UUID,
        at: Instant = Instant.now(),
    ) {
        jdbc
            .sql("INSERT INTO project_token_use (project_id, token_id, last_used_at) VALUES (:projectId, :tokenId, :at)")
            .param("projectId", projectId)
            .param("tokenId", tokenId)
            .param("at", OffsetDateTime.ofInstant(at, ZoneOffset.UTC))
            .update()
    }

    /** Freier Typ, ohne [projectId] global; [parents] sind die erlaubten Eltern-Typen, `icon` ist `task`. */
    fun type(
        key: String,
        capabilities: Set<String> = emptySet(),
        parents: Set<UUID> = emptySet(),
        mayBeRoot: Boolean = "subitem" !in capabilities,
        projectId: UUID? = null,
    ): UUID {
        val id =
            insert(
                """
                INSERT INTO work_item_type (id, key, name, icon, capabilities, may_be_root, project_id)
                VALUES (:id, :key, :key, 'task', string_to_array(:capabilities, ','), :mayBeRoot, CAST(:projectId AS uuid))
                """.trimIndent(),
                "key" to key,
                "capabilities" to capabilities.joinToString(","),
                "mayBeRoot" to mayBeRoot,
                "projectId" to projectId,
            )
        parents.forEach { parentId ->
            jdbc
                .sql("INSERT INTO work_item_type_parent (type_id, parent_type_id) VALUES (:id, :parentId)")
                .param("id", id)
                .param("parentId", parentId)
                .update()
        }
        return id
    }

    /** Freies Feld, ohne [projectId] global; [validation] ist ein JSON-Objekt. */
    fun field(
        key: String,
        dataType: String,
        projectId: UUID? = null,
        validation: String = "{}",
    ): UUID =
        insert(
            """
            INSERT INTO field_definition (id, key, name, data_type, project_id, validation)
            VALUES (:id, :key, :key, :dataType, CAST(:projectId AS uuid), CAST(:validation AS jsonb))
            """.trimIndent(),
            "key" to key,
            "dataType" to dataType,
            "projectId" to projectId,
            "validation" to validation,
        )

    /** Auswahlwert eines Felds, nicht archiviert. */
    fun option(
        fieldId: UUID,
        name: String,
        position: Int,
    ): UUID =
        insert(
            "INSERT INTO field_option (id, field_id, name, position) VALUES (:id, :fieldId, :name, :position)",
            "fieldId" to fieldId,
            "name" to name,
            "position" to position,
        )

    /**
     * Bindet ein Feld an einen Typ. [projectId] wird unverändert übernommen: Bei einem Projektfeld oder Projekttyp muss der
     * Aufrufer dessen Projekt angeben, sonst weist der Trigger `field_binding_scope` sie ab. [defaultValue] ist JSON.
     */
    fun binding(
        typeId: UUID,
        fieldId: UUID,
        projectId: UUID? = null,
        required: Boolean = false,
        defaultValue: String? = null,
        position: Int = 0,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO field_binding (type_id, field_id, project_id, required, default_value, position)
                VALUES (:typeId, :fieldId, CAST(:projectId AS uuid), :required, CAST(:defaultValue AS jsonb), :position)
                """.trimIndent(),
            ).param("typeId", typeId)
            .param("fieldId", fieldId)
            .param("projectId", projectId)
            .param("required", required)
            .param("defaultValue", defaultValue)
            .param("position", position)
            .update()
    }

    /** Legt nur die Zeile in work_item an. number aus work_item_number_seq, path aus dem Pfad des Elternteils plus number. */
    fun workItem(
        projectId: UUID,
        typeId: UUID,
        securityLevelId: UUID,
        parentId: UUID? = null,
        title: String = "item",
        description: String? = null,
    ): UUID {
        val number =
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
        val parentPath =
            parentId?.let {
                jdbc
                    .sql("SELECT path::text FROM work_item WHERE id = :id")
                    .param("id", it)
                    .query(String::class.java)
                    .single()
            }
        val path = if (parentPath == null) "$number" else "$parentPath.$number"
        return insert(
            """
            INSERT INTO work_item (id, project_id, number, type_id, title, description, path, security_level_id, parent_id)
            VALUES (:id, :projectId, :number, :typeId, :title, :description, CAST(:path AS ltree), :securityLevelId, :parentId)
            """.trimIndent(),
            "projectId" to projectId,
            "number" to number,
            "typeId" to typeId,
            "title" to title,
            "description" to description,
            "path" to path,
            "securityLevelId" to securityLevelId,
            "parentId" to parentId,
        )
    }

    /** Kommentar eines Menschen; ohne [body] ein gelöschter. */
    fun comment(
        workItemId: UUID,
        principalId: UUID,
        body: String?,
    ): UUID =
        insert(
            """
            INSERT INTO work_item_comment (id, work_item_id, body, body_html, actor_kind, principal_id, deleted_at)
            VALUES (:id, :workItemId, CAST(:body AS text), CAST(:body AS text), 'human', :principalId,
                    CASE WHEN CAST(:body AS text) IS NULL THEN now() END)
            """.trimIndent(),
            "workItemId" to workItemId,
            "principalId" to principalId,
            "body" to body,
        )

    /** Eintrag der Historie zum Feld `title`: mit [tokenId] von einem Agenten, sonst von einem Menschen, ohne beide vom System. */
    fun activity(
        workItemId: UUID,
        principalId: UUID?,
        tokenId: UUID? = null,
    ): UUID =
        insert(
            """
            INSERT INTO activity (id, work_item_id, actor_kind, principal_id, token_id, field, cause_kind)
            VALUES (:id, :workItemId, :kind, CAST(:principalId AS uuid), CAST(:tokenId AS uuid), 'title', 'direct')
            """.trimIndent(),
            "workItemId" to workItemId,
            "kind" to
                if (tokenId != null) {
                    "agent"
                } else if (principalId != null) {
                    "human"
                } else {
                    "system"
                },
            "principalId" to principalId,
            "tokenId" to tokenId,
        )

    /** Die Vorgabe „Einfach“ mit den festen IDs aus V0026; `WorkflowDefinitionSchemaIT` vergleicht beide. */
    fun defaultWorkflow() {
        jdbc
            .sql("INSERT INTO workflow_definition (id, key, name, is_fixed) VALUES (:id, 'simple', 'Einfach', true)")
            .param("id", DEFAULT_WORKFLOW.definitionId)
            .update()
        for (status in DEFAULT_WORKFLOW.statuses) {
            jdbc
                .sql(
                    "INSERT INTO workflow_status (id, definition_id, key, name, category, is_end) " +
                        "VALUES (:id, :definitionId, :key, :name, :category, :isEnd)",
                ).param("id", status.id)
                .param("definitionId", DEFAULT_WORKFLOW.definitionId)
                .param("key", status.key.value)
                .param("name", status.name)
                .param("category", status.category.name.lowercase())
                .param("isEnd", status.isEnd)
                .update()
        }
        jdbc
            .sql(
                "INSERT INTO workflow_definition_version (id, definition_id, version, bpmn_xml, needs_engine) " +
                    "VALUES (:id, :definitionId, 1, :bpmn, false)",
            ).param("id", DEFAULT_WORKFLOW.definitionVersionId)
            .param("definitionId", DEFAULT_WORKFLOW.definitionId)
            .param("bpmn", DEFAULT_BPMN)
            .update()
    }

    /** Definition ohne Version und Status, ohne [projectId] global; `name` gleich dem Schlüssel. */
    fun workflowDefinition(
        key: String,
        projectId: UUID? = null,
        isFixed: Boolean = false,
    ): UUID =
        insert(
            "INSERT INTO workflow_definition (id, key, name, project_id, is_fixed) " +
                "VALUES (:id, :key, :key, CAST(:projectId AS uuid), :isFixed)",
            "key" to key,
            "projectId" to projectId,
            "isFixed" to isFixed,
        )

    fun workflowBinding(
        typeId: UUID,
        definitionId: UUID,
        projectId: UUID? = null,
    ) {
        jdbc
            .sql(
                "INSERT INTO workflow_binding (type_id, project_id, definition_id) " +
                    "VALUES (:typeId, CAST(:projectId AS uuid), :definitionId)",
            ).param("typeId", typeId)
            .param("projectId", projectId)
            .param("definitionId", definitionId)
            .update()
    }

    /** Legt die globale Definition und Version 1 an, falls sie fehlen, und dazu den Status; liefert (statusId, definitionVersionId). */
    fun workflowStatus(
        definitionKey: String = "default",
        statusKey: String = "open",
        category: String = "open",
        isEnd: Boolean = false,
    ): Pair<UUID, UUID> {
        jdbc
            .sql(
                "INSERT INTO workflow_definition (id, key, name) VALUES (:id, :key, :key) " +
                    "ON CONFLICT (key) WHERE project_id IS NULL DO NOTHING",
            ).param("id", UuidV7.generate())
            .param("key", definitionKey)
            .update()
        val definitionId =
            jdbc
                .sql("SELECT id FROM workflow_definition WHERE key = :key AND project_id IS NULL")
                .param("key", definitionKey)
                .query(UUID::class.java)
                .single()
        jdbc
            .sql(
                """
                INSERT INTO workflow_definition_version (id, definition_id, version, bpmn_xml, needs_engine)
                VALUES (:id, :definitionId, 1, '', false) ON CONFLICT (definition_id, version) DO NOTHING
                """.trimIndent(),
            ).param("id", UuidV7.generate())
            .param("definitionId", definitionId)
            .update()
        val versionId =
            jdbc
                .sql("SELECT id FROM workflow_definition_version WHERE definition_id = :definitionId AND version = 1")
                .param("definitionId", definitionId)
                .query(UUID::class.java)
                .single()
        val statusId =
            insert(
                "INSERT INTO workflow_status (id, definition_id, key, name, category, is_end) " +
                    "VALUES (:id, :definitionId, :key, :key, :category, :isEnd)",
                "definitionId" to definitionId,
                "key" to statusKey,
                "category" to category,
                "isEnd" to isEnd,
            )
        return statusId to versionId
    }

    /**
     * Workflow-Zeile mit dem Projekt des Tickets, direkt per SQL am `StatusProjector` vorbei: pflegt `status_key` in
     * `work_item_agile` nicht (ADR 0008). Deshalb vor [agileRow] aufrufen, die den Schlüssel aus dieser Zeile übernimmt.
     */
    fun workflowRow(
        workItemId: UUID,
        statusId: UUID,
        definitionVersionId: UUID,
    ) {
        jdbc
            .sql(
                "INSERT INTO work_item_workflow (work_item_id, project_id, status_id, definition_version_id) " +
                    "SELECT id, project_id, :statusId, :definitionVersionId FROM work_item WHERE id = :workItemId",
            ).param("workItemId", workItemId)
            .param("statusId", statusId)
            .param("definitionVersionId", definitionVersionId)
            .update()
    }

    fun scheduleRow(workItemId: UUID) {
        jdbc.sql("INSERT INTO work_item_schedule (work_item_id) VALUES (:workItemId)").param("workItemId", workItemId).update()
    }

    /** Agile-Zeile mit dem Projekt des Tickets; status_key aus der Workflow-Zeile, falls vorhanden, sonst NULL (ADR 0008). */
    fun agileRow(
        workItemId: UUID,
        rank: String,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO work_item_agile (work_item_id, project_id, status_key, rank)
                SELECT w.id, w.project_id, ws.key, :rank
                  FROM work_item w
                  LEFT JOIN work_item_workflow wiw ON wiw.work_item_id = w.id
                  LEFT JOIN workflow_status ws ON ws.id = wiw.status_id
                 WHERE w.id = :workItemId
                """.trimIndent(),
            ).param("workItemId", workItemId)
            .param("rank", rank)
            .update()
    }

    private fun insert(
        sql: String,
        vararg params: Pair<String, Any?>,
    ): UUID {
        val id = UuidV7.generate()
        params.fold(jdbc.sql(sql).param("id", id)) { spec, (name, value) -> spec.param(name, value) }.update()
        return id
    }

    companion object {
        private fun fixedId(suffix: Int) = UUID.fromString("00000000-0000-7000-8000-000000000$suffix")

        /** Version 1 der Vorgabe „Einfach“ (Vorlage `simple`), wie V0026 sie anlegt. */
        val DEFAULT_WORKFLOW =
            WorkflowTemplates.all.first { it.key == "simple" }.let { template ->
                val ids = template.statuses.mapIndexed { i, status -> status.key to fixedId(411 + i) }.toMap()
                template.toModel(fixedId(401), fixedId(402), ids::getValue)
            }
        private val DEFAULT_BPMN = BpmnGenerator.toBpmnXml(DEFAULT_WORKFLOW)
    }
}
