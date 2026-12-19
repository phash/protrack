package org.protrack.project.internal

import org.protrack.common.UuidV7
import org.protrack.project.ProjectException
import org.protrack.project.Role
import org.protrack.project.Roles
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Repository
@Transactional
class JdbcRoles(
    private val jdbc: JdbcClient,
) : Roles {
    @Transactional(readOnly = true)
    override fun list(): List<Role> =
        jdbc
            .sql("SELECT id, key, name FROM role ORDER BY key")
            .query { rs, _ -> Role(rs.getObject("id", UUID::class.java), rs.getString("key"), rs.getString("name")) }
            .list()

    override fun create(
        key: String,
        name: String,
    ): Role {
        if (!KEY.matches(key)) throw ProjectException("role.keyInvalid", 400)
        val id = UuidV7.generate()
        try {
            jdbc
                .sql("INSERT INTO role (id, key, name) VALUES (:id, :key, :name)")
                .param("id", id)
                .param("key", key)
                .param("name", name)
                .update()
        } catch (e: DuplicateKeyException) {
            throw ProjectException("role.keyTaken", 409)
        }
        return Role(id, key, name)
    }

    override fun rename(
        id: UUID,
        name: String,
    ): Role =
        jdbc
            .sql("UPDATE role SET name = :name WHERE id = :id RETURNING id, key, name")
            .param("name", name)
            .param("id", id)
            .query { rs, _ -> Role(rs.getObject("id", UUID::class.java), rs.getString("key"), rs.getString("name")) }
            .optional()
            .orElseThrow { roleNotFound() }

    /** Rechte, Freigaben und Mitgliedschaften verweisen mit ON DELETE RESTRICT auf die Rolle; der Fremdschlüssel meldet sie. */
    override fun delete(id: UUID) {
        val deleted =
            try {
                jdbc.sql("DELETE FROM role WHERE id = :id").param("id", id).update()
            } catch (e: DataIntegrityViolationException) {
                throw ProjectException("role.inUse", 409)
            }
        if (deleted == 0) throw roleNotFound()
    }

    private fun roleNotFound() = ProjectException("role.notFound", 404)
}
