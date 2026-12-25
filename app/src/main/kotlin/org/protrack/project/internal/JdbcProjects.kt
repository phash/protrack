package org.protrack.project.internal

import org.protrack.common.UuidV7
import org.protrack.identity.Groups
import org.protrack.identity.IdentityException
import org.protrack.project.AgentLimit
import org.protrack.project.AgentLimitMode
import org.protrack.project.Membership
import org.protrack.project.NewProject
import org.protrack.project.PermissionAction
import org.protrack.project.Project
import org.protrack.project.ProjectException
import org.protrack.project.Projects
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.time.ZoneId
import java.util.UUID

/**
 * Projekte, Mitglieder, Vorgabestufe und Agentengrenze (Spec S1-1b 7.1, 7.3).
 *
 * Sperren: Wer die Stufen eines Sichtbarkeitsschemas liest, um Projektstufen anzulegen oder eine Vorgabestufe zu wählen,
 * sperrt zuerst die Schemazeile `FOR SHARE`. `SecuritySchemes.addLevel` und `deleteLevel` sperren sie `FOR UPDATE`; so legt
 * keine gleichzeitige Stufenänderung ein Projekt ohne Projektstufe an oder scheitert am Fremdschlüssel. Projektzeilen
 * sperren erst danach, damit die Reihenfolge Schema vor Projekt gleich ist. Einzige Ausnahme beim Lesen ist
 * [lockSecurityScheme], wenn ein Schemawechsel dazwischenkam; die Begründung steht dort.
 */
@Repository
@Transactional
class JdbcProjects(
    private val jdbc: JdbcClient,
    private val groups: Groups,
) : Projects {
    @Transactional(readOnly = true)
    override fun list(): List<Project> =
        jdbc
            .sql("SELECT $COLUMNS FROM project ORDER BY key")
            .query { rs, _ -> project(rs) }
            .list()

    @Transactional(readOnly = true)
    override fun findByKey(key: String): Project? =
        jdbc
            .sql("SELECT $COLUMNS FROM project WHERE key = :key")
            .param("key", key)
            .query { rs, _ -> project(rs) }
            .optional()
            .orElse(null)

    @Transactional(readOnly = true)
    override fun find(id: UUID): Project {
        requireProject(id)
        return reload(id)
    }

    override fun create(p: NewProject): Project {
        if (!PROJECT_KEY.matches(p.key)) throw ProjectException("project.keyInvalid", 400)
        checkTimeZone(p.timeZone)
        val agentLimitDefault =
            jdbc
                .sql("SELECT agent_limit_default FROM permission_scheme WHERE id = :id FOR SHARE")
                .param("id", p.permissionSchemeId)
                .query(String::class.java)
                .optional()
                .orElseThrow { schemeNotFound() }
        val levels = lockSecuritySchemeLevels(p.securitySchemeId)
        p.lead?.let { lead ->
            if (ADMINISTER !in actionsOf(p.permissionSchemeId, lead.roleId)) throw ProjectException("project.leadRoleNotAdmin", 400)
            requireGroup(lead.groupId)
        }
        val id = UuidV7.generate()
        try {
            jdbc
                .sql(
                    """
                    INSERT INTO project (id, key, name, time_zone, permission_scheme_id, security_scheme_id, default_level_id)
                    VALUES (:id, :key, :name, :timeZone, :permissionSchemeId, :securitySchemeId, :defaultLevelId)
                    """.trimIndent(),
                ).param("id", id)
                .param("key", p.key)
                .param("name", p.name)
                .param("timeZone", p.timeZone)
                .param("permissionSchemeId", p.permissionSchemeId)
                .param("securitySchemeId", p.securitySchemeId)
                .param("defaultLevelId", levels.first())
                .update()
        } catch (e: DuplicateKeyException) {
            throw ProjectException("project.keyTaken", 409)
        }
        insertProjectLevels(id, p.securitySchemeId, levels)
        // Kopie des Vorgabewerts; spätere Änderungen am Schema ändern sie nicht (Spec 7.1).
        jdbc
            .sql("INSERT INTO project_agent_limit (project_id, mode, actions) VALUES (:id, :mode, NULL)")
            .param("id", id)
            .param("mode", agentLimitDefault)
            .update()
        p.lead?.let { insertMember(id, it) }
        return reload(id)
    }

    override fun update(
        id: UUID,
        name: String,
        timeZone: String,
    ): Project {
        checkTimeZone(timeZone)
        val updated =
            jdbc
                .sql("UPDATE project SET name = :name, time_zone = :timeZone, updated_at = now() WHERE id = :id")
                .param("name", name)
                .param("timeZone", timeZone)
                .param("id", id)
                .update()
        if (updated == 0) throw projectNotFound()
        return reload(id)
    }

    override fun assignPermissionScheme(
        id: UUID,
        schemeId: UUID,
    ): Project {
        requireProject(id)
        val schemeExists =
            jdbc
                .sql("SELECT EXISTS (SELECT 1 FROM permission_scheme WHERE id = :id)")
                .param("id", schemeId)
                .query(Boolean::class.java)
                .single()
        if (!schemeExists) throw schemeNotFound()
        // project_agent_limit bleibt unverändert (Spec 7.1).
        try {
            jdbc
                .sql("UPDATE project SET permission_scheme_id = :schemeId, updated_at = now() WHERE id = :id")
                .param("schemeId", schemeId)
                .param("id", id)
                .update()
        } catch (e: DataIntegrityViolationException) {
            // Das Schema wurde zwischen Prüfung und Änderung gelöscht.
            throw schemeNotFound()
        }
        return reload(id)
    }

    override fun assignSecurityScheme(
        id: UUID,
        schemeId: UUID,
        defaultLevelId: UUID,
    ): Project {
        while (true) {
            val oldSchemeId = securitySchemeOf(id)
            // Beide Schemata in fester Reihenfolge sperren: das alte gegen eine neue Projektstufe aus addLevel, das neue gegen
            // Stufenänderungen, solange seine Stufen kopiert werden.
            val newLevels =
                listOf(oldSchemeId, schemeId).distinct().sorted().let { ids ->
                    ids.map { it to lockSecuritySchemeLevels(it) }.toMap().getValue(schemeId)
                }
            if (defaultLevelId !in newLevels) throw ProjectException("project.levelNotInScheme", 400)
            val current =
                jdbc
                    .sql("SELECT security_scheme_id FROM project WHERE id = :id FOR UPDATE")
                    .param("id", id)
                    .query(UUID::class.java)
                    .optional()
                    .orElseThrow { projectNotFound() }
            // Ein gleichzeitiger Wechsel kam dazwischen: mit dem dann gültigen alten Schema neu sperren.
            if (current != oldSchemeId) continue
            // Arbeitspakete verweisen mit ON DELETE RESTRICT auf ihre Projektstufe; der Fremdschlüssel meldet sie, ohne dass
            // project die Tabelle work_item liest (Modulregel).
            try {
                jdbc.sql("DELETE FROM security_level WHERE project_id = :id").param("id", id).update()
            } catch (e: DataIntegrityViolationException) {
                throw ProjectException("project.hasWorkItems", 409)
            }
            jdbc
                .sql(
                    "UPDATE project SET security_scheme_id = :schemeId, default_level_id = :levelId, updated_at = now() WHERE id = :id",
                ).param("schemeId", schemeId)
                .param("levelId", defaultLevelId)
                .param("id", id)
                .update()
            insertProjectLevels(id, schemeId, newLevels)
            return reload(id)
        }
    }

    override fun setDefaultLevel(
        id: UUID,
        levelId: UUID,
    ): Project {
        val schemeId = securitySchemeOf(id)
        if (levelId !in lockSecuritySchemeLevels(schemeId)) throw ProjectException("project.levelNotInScheme", 400)
        // Der zusammengesetzte Fremdschlüssel bindet die Vorgabestufe an das Schema des Projekts; wechselte das Schema
        // gleichzeitig, meldet er das.
        val updated =
            try {
                jdbc
                    .sql("UPDATE project SET default_level_id = :levelId, updated_at = now() WHERE id = :id")
                    .param("levelId", levelId)
                    .param("id", id)
                    .update()
            } catch (e: DataIntegrityViolationException) {
                throw ProjectException("project.levelNotInScheme", 400)
            }
        if (updated == 0) throw projectNotFound()
        return reload(id)
    }

    override fun defaultProjectLevel(id: UUID): UUID {
        val levelId =
            jdbc
                .sql("SELECT default_level_id FROM project WHERE id = :id FOR SHARE")
                .param("id", id)
                .query(UUID::class.java)
                .optional()
                .orElseThrow { projectNotFound() }
        // Eigene Anweisung: Nur sie sieht die Projektstufen eines Wechsels, auf den die Sperre gewartet hat.
        return jdbc
            .sql("SELECT id FROM security_level WHERE project_id = :id AND scheme_level_id = :levelId")
            .param("id", id)
            .param("levelId", levelId)
            .query(UUID::class.java)
            .single()
    }

    override fun lockSecurityScheme(id: UUID) {
        val expected = securitySchemeOf(id)
        shareSecurityScheme(expected)
        val current =
            jdbc
                .sql("SELECT security_scheme_id FROM project WHERE id = :id FOR SHARE")
                .param("id", id)
                .query(UUID::class.java)
                .optional()
                .orElseThrow { projectNotFound() }
        // Ein gleichzeitiger Wechsel kam dazwischen. Jetzt steht das Schema fest; hier erst nach dem Projekt zu sperren,
        // verklemmt nicht: Wer ein Schema exklusiv hält, braucht Projektzeilen höchstens `FOR KEY SHARE`.
        if (current != expected) shareSecurityScheme(current)
    }

    /** Sperrt die Schemazeile `FOR SHARE`; false, wenn es das Schema nicht gibt. */
    private fun shareSecurityScheme(schemeId: UUID): Boolean =
        jdbc
            .sql("SELECT id FROM security_scheme WHERE id = :id FOR SHARE")
            .param("id", schemeId)
            .query(UUID::class.java)
            .optional()
            .isPresent

    override fun projectLevel(
        id: UUID,
        schemeLevelId: UUID,
    ): UUID? =
        jdbc
            // Dieselbe Sperre, die ein Arbeitspaket mit dieser Stufe über seinen Fremdschlüssel nimmt.
            .sql("SELECT id FROM security_level WHERE project_id = :id AND scheme_level_id = :levelId FOR KEY SHARE")
            .param("id", id)
            .param("levelId", schemeLevelId)
            .query(UUID::class.java)
            .optional()
            .orElse(null)

    @Transactional(readOnly = true)
    override fun schemeLevelIds(id: UUID): Map<UUID, UUID> =
        jdbc
            .sql("SELECT id, scheme_level_id FROM security_level WHERE project_id = :id")
            .param("id", id)
            .query { rs, _ -> rs.getObject("id", UUID::class.java) to rs.getObject("scheme_level_id", UUID::class.java) }
            .list()
            .toMap()

    @Transactional(readOnly = true)
    override fun members(id: UUID): List<Membership> {
        requireProject(id)
        return jdbc
            .sql("SELECT role_id, group_id FROM project_member WHERE project_id = :id ORDER BY role_id, group_id")
            .param("id", id)
            .query { rs, _ -> Membership(rs.getObject("role_id", UUID::class.java), rs.getObject("group_id", UUID::class.java)) }
            .list()
    }

    override fun addMember(
        id: UUID,
        m: Membership,
    ) {
        val permissionSchemeId =
            jdbc
                .sql("SELECT permission_scheme_id FROM project WHERE id = :id")
                .param("id", id)
                .query(UUID::class.java)
                .optional()
                .orElseThrow { projectNotFound() }
        if (actionsOf(permissionSchemeId, m.roleId).isEmpty()) throw ProjectException("member.roleNotInScheme", 400)
        requireGroup(m.groupId)
        insertMember(id, m)
    }

    override fun removeMember(
        id: UUID,
        m: Membership,
    ) {
        requireProject(id)
        jdbc
            .sql("DELETE FROM project_member WHERE project_id = :id AND role_id = :roleId AND group_id = :groupId")
            .param("id", id)
            .param("roleId", m.roleId)
            .param("groupId", m.groupId)
            .update()
    }

    @Transactional(readOnly = true)
    override fun agentLimit(id: UUID): AgentLimit =
        jdbc
            .sql("SELECT mode, array_to_string(actions, ',') AS actions FROM project_agent_limit WHERE project_id = :id")
            .param("id", id)
            .query { rs, _ ->
                AgentLimit(
                    AgentLimitMode.fromKey(rs.getString("mode"))!!,
                    rs
                        .getString("actions")
                        ?.split(',')
                        ?.map { PermissionAction.fromKey(it)!! }
                        ?.toSet(),
                )
            }.optional()
            .orElseThrow { projectNotFound() }

    override fun setAgentLimit(
        id: UUID,
        limit: AgentLimit,
    ): AgentLimit {
        val actions = limit.actions
        if (actions != null && actions.any { it.agentBlocked }) throw ProjectException("agentLimit.actionBlocked", 400)
        val stored =
            when {
                actions.isNullOrEmpty() && limit.mode != AgentLimitMode.READ_WRITE -> null
                actions != null && limit.mode != AgentLimitMode.READ_WRITE -> throw ProjectException("agentLimit.actionsOnlyReadWrite", 400)
                actions != null && actions.isEmpty() -> throw ProjectException("agentLimit.actionsEmpty", 400)
                else -> actions
            }
        val updated =
            jdbc
                .sql(
                    "UPDATE project_agent_limit SET mode = :mode, actions = string_to_array(:actions, ',') WHERE project_id = :id",
                ).param("mode", limit.mode.key)
                .param("actions", stored?.sortedBy { it.ordinal }?.joinToString(",") { it.key })
                .param("id", id)
                .update()
        if (updated == 0) throw projectNotFound()
        return agentLimit(id)
    }

    /** Sperrt die Schemazeile `FOR SHARE` und liefert die Stufen nach Rang; `scheme.notFound`, wenn es fehlt. */
    private fun lockSecuritySchemeLevels(schemeId: UUID): List<UUID> {
        if (!shareSecurityScheme(schemeId)) throw schemeNotFound()
        return jdbc
            .sql("SELECT id FROM security_scheme_level WHERE scheme_id = :id ORDER BY rank")
            .param("id", schemeId)
            .query(UUID::class.java)
            .list()
            .filterNotNull()
    }

    /** Je Stufe des Schemas eine Projektstufe (Spec 7.1). */
    private fun insertProjectLevels(
        projectId: UUID,
        schemeId: UUID,
        levels: List<UUID>,
    ) {
        levels.forEach { levelId ->
            jdbc
                .sql(
                    "INSERT INTO security_level (id, project_id, scheme_id, scheme_level_id) VALUES (:id, :projectId, :schemeId, :levelId)",
                ).param("id", UuidV7.generate())
                .param("projectId", projectId)
                .param("schemeId", schemeId)
                .param("levelId", levelId)
                .update()
        }
    }

    private fun insertMember(
        projectId: UUID,
        m: Membership,
    ) {
        try {
            jdbc
                .sql(
                    "INSERT INTO project_member (project_id, role_id, group_id) VALUES (:projectId, :roleId, :groupId) ON CONFLICT DO NOTHING",
                ).param("projectId", projectId)
                .param("roleId", m.roleId)
                .param("groupId", m.groupId)
                .update()
        } catch (e: DataIntegrityViolationException) {
            // Die Gruppe wurde zwischen requireGroup und dem Einfügen gelöscht (Fremdschlüssel auf user_group).
            if (e.mostSpecificCause.message?.contains(MEMBER_GROUP_FK) == true) throw ProjectException("group.notFound", 404)
            throw e
        }
    }

    private fun actionsOf(
        permissionSchemeId: UUID,
        roleId: UUID,
    ): Set<PermissionAction> =
        jdbc
            .sql("SELECT action FROM permission_scheme_grant WHERE scheme_id = :schemeId AND role_id = :roleId")
            .param("schemeId", permissionSchemeId)
            .param("roleId", roleId)
            .query(String::class.java)
            .list()
            .map { PermissionAction.fromKey(it!!)!! }
            .toSet()

    /** Gruppen gehören identity; geprüft über dessen öffentliche API, der Fehlerschlüssel bleibt `group.notFound`. */
    private fun requireGroup(groupId: UUID) {
        if (groups.list().none { it.id == groupId }) throw IdentityException("group.notFound", 404)
    }

    private fun securitySchemeOf(id: UUID): UUID =
        jdbc
            .sql("SELECT security_scheme_id FROM project WHERE id = :id")
            .param("id", id)
            .query(UUID::class.java)
            .optional()
            .orElseThrow { projectNotFound() }

    private fun requireProject(id: UUID) {
        val exists =
            jdbc
                .sql("SELECT EXISTS (SELECT 1 FROM project WHERE id = :id)")
                .param("id", id)
                .query(Boolean::class.java)
                .single()
        if (!exists) throw projectNotFound()
    }

    /** Nur IANA-Kennungen (Spec 7.3); `ZoneId.of` nähme auch `Z`, `+01:00` oder `UTC+1` an. */
    private fun checkTimeZone(timeZone: String) {
        if (timeZone !in ZoneId.getAvailableZoneIds()) throw ProjectException("project.timeZoneInvalid", 400)
    }

    private fun reload(id: UUID): Project =
        jdbc
            .sql("SELECT $COLUMNS FROM project WHERE id = :id")
            .param("id", id)
            .query { rs, _ -> project(rs) }
            .single()

    private fun projectNotFound() = ProjectException("project.notFound", 404)

    private fun schemeNotFound() = ProjectException("scheme.notFound", 404)

    internal companion object {
        /** Projektschlüssel (Global Constraints S1-1b): nur hier geprüft, kein CHECK in der Datenbank. */
        val PROJECT_KEY = Regex("^[A-Z][A-Z0-9]{1,9}$")

        /** Name des Fremdschlüssels `project_member.group_id` (Vorgabename von PostgreSQL, V0023). */
        private const val MEMBER_GROUP_FK = "project_member_group_id_fkey"

        const val COLUMNS = "id, key, name, time_zone, permission_scheme_id, security_scheme_id, default_level_id"

        private val ADMINISTER = PermissionAction.ADMINISTER

        fun project(rs: ResultSet) =
            Project(
                rs.getObject("id", UUID::class.java),
                rs.getString("key"),
                rs.getString("name"),
                rs.getString("time_zone"),
                rs.getObject("permission_scheme_id", UUID::class.java),
                rs.getObject("security_scheme_id", UUID::class.java),
                rs.getObject("default_level_id", UUID::class.java),
            )
    }
}
