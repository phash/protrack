package org.protrack.project.internal

import org.protrack.common.UuidV7
import org.protrack.project.AgentLimitMode
import org.protrack.project.PermissionAction
import org.protrack.project.PermissionScheme
import org.protrack.project.PermissionSchemes
import org.protrack.project.ProjectException
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Repository
@Transactional
class JdbcPermissionSchemes(
    private val jdbc: JdbcClient,
) : PermissionSchemes {
    @Transactional(readOnly = true)
    override fun list(): List<PermissionScheme> = load(null)

    @Transactional(readOnly = true)
    override fun find(id: UUID): PermissionScheme? = load(id).singleOrNull()

    override fun create(
        key: String,
        name: String,
    ): PermissionScheme {
        if (!KEY.matches(key)) throw ProjectException("scheme.keyInvalid", 400)
        val id = UuidV7.generate()
        try {
            jdbc
                .sql("INSERT INTO permission_scheme (id, key, name, agent_limit_default) VALUES (:id, :key, :name, :mode)")
                .param("id", id)
                .param("key", key)
                .param("name", name)
                .param("mode", AgentLimitMode.OFF.key)
                .update()
        } catch (e: DuplicateKeyException) {
            throw ProjectException("scheme.keyTaken", 409)
        }
        return PermissionScheme(id, key, name, AgentLimitMode.OFF, emptyMap())
    }

    override fun update(
        id: UUID,
        name: String,
        agentLimitDefault: AgentLimitMode,
    ): PermissionScheme {
        val updated =
            jdbc
                .sql("UPDATE permission_scheme SET name = :name, agent_limit_default = :mode WHERE id = :id")
                .param("name", name)
                .param("mode", agentLimitDefault.key)
                .param("id", id)
                .update()
        if (updated == 0) throw schemeNotFound()
        return reload(id)
    }

    override fun setGrants(
        id: UUID,
        roleId: UUID,
        actions: Set<PermissionAction>,
    ): PermissionScheme {
        // Sperrt die Schemazeile, damit zwei gleichzeitige Änderungen derselben Rolle nacheinander ersetzen.
        jdbc
            .sql("SELECT id FROM permission_scheme WHERE id = :id FOR UPDATE")
            .param("id", id)
            .query(UUID::class.java)
            .optional()
            .orElseThrow { schemeNotFound() }
        val roleExists =
            jdbc
                .sql("SELECT EXISTS (SELECT 1 FROM role WHERE id = :id)")
                .param("id", roleId)
                .query(Boolean::class.java)
                .single()
        if (!roleExists) throw ProjectException("role.notFound", 404)
        jdbc
            .sql("DELETE FROM permission_scheme_grant WHERE scheme_id = :id AND role_id = :roleId")
            .param("id", id)
            .param("roleId", roleId)
            .update()
        actions.forEach { action ->
            jdbc
                .sql("INSERT INTO permission_scheme_grant (scheme_id, role_id, action) VALUES (:id, :roleId, :action)")
                .param("id", id)
                .param("roleId", roleId)
                .param("action", action.key)
                .update()
        }
        return reload(id)
    }

    /** Projekte verweisen mit ON DELETE RESTRICT auf das Schema; die Rechte des Schemas fallen mit (ON DELETE CASCADE). */
    override fun delete(id: UUID) {
        val deleted =
            try {
                jdbc.sql("DELETE FROM permission_scheme WHERE id = :id").param("id", id).update()
            } catch (e: DataIntegrityViolationException) {
                throw ProjectException("scheme.inUse", 409)
            }
        if (deleted == 0) throw schemeNotFound()
    }

    private fun reload(id: UUID) = load(id).single()

    /** Alle Schemata nach Schlüssel oder nur das mit [id]. */
    private fun load(id: UUID?): List<PermissionScheme> {
        val grants =
            jdbc
                .sql("SELECT scheme_id, role_id, action FROM permission_scheme_grant" + filter(id, "scheme_id"))
                .apply { if (id != null) param("id", id) }
                .query { rs, _ ->
                    Triple(
                        rs.getObject("scheme_id", UUID::class.java),
                        rs.getObject("role_id", UUID::class.java),
                        PermissionAction.fromKey(rs.getString("action"))!!,
                    )
                }.list()
                .groupBy({ it.first }, { it.second to it.third })
                .mapValues { (_, pairs) -> pairs.groupBy({ it.first }, { it.second }).mapValues { it.value.toSet() } }
        return jdbc
            .sql("SELECT id, key, name, agent_limit_default FROM permission_scheme" + filter(id, "id") + " ORDER BY key")
            .apply { if (id != null) param("id", id) }
            .query { rs, _ ->
                val schemeId = rs.getObject("id", UUID::class.java)
                PermissionScheme(
                    schemeId,
                    rs.getString("key"),
                    rs.getString("name"),
                    AgentLimitMode.fromKey(rs.getString("agent_limit_default"))!!,
                    grants[schemeId].orEmpty(),
                )
            }.list()
    }

    private fun schemeNotFound() = ProjectException("scheme.notFound", 404)
}
