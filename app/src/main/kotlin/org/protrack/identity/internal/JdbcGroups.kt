package org.protrack.identity.internal

import org.protrack.common.UuidV7
import org.protrack.identity.Group
import org.protrack.identity.GroupDeleting
import org.protrack.identity.Groups
import org.protrack.identity.IdentityException
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

@Repository
@Transactional
class JdbcGroups(
    private val jdbc: JdbcClient,
    private val events: ApplicationEventPublisher,
) : Groups {
    @Transactional(readOnly = true)
    override fun list(): List<Group> {
        val members =
            jdbc
                .sql("SELECT group_id, user_id FROM group_member ORDER BY user_id")
                .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getObject(2, UUID::class.java) }
                .list()
                .groupBy({ it.first }, { it.second })
        return jdbc
            .sql("SELECT id, key, name FROM user_group ORDER BY key")
            .query { rs, _ ->
                val id = rs.getObject("id", UUID::class.java)
                Group(id, rs.getString("key"), rs.getString("name"), members[id].orEmpty())
            }.list()
    }

    override fun create(
        key: String,
        name: String,
    ): Group {
        if (!KEY.matches(key)) throw IdentityException("group.keyInvalid", 400)
        val id = UuidV7.generate()
        try {
            jdbc
                .sql("INSERT INTO user_group (id, key, name) VALUES (:id, :key, :name)")
                .param("id", id)
                .param("key", key)
                .param("name", name)
                .update()
        } catch (e: DuplicateKeyException) {
            throw IdentityException("group.keyTaken", 409)
        }
        return Group(id, key, name, emptyList())
    }

    override fun rename(
        id: UUID,
        name: String,
    ): Group {
        val updated =
            jdbc
                .sql("UPDATE user_group SET name = :name WHERE id = :id")
                .param("name", name)
                .param("id", id)
                .update()
        if (updated == 0) throw groupNotFound()
        return list().single { it.id == id }
    }

    /**
     * Veröffentlicht vorher [GroupDeleting] synchron in dieser Transaktion; Zuhörer entfernen ihre Verweise auf die Gruppe
     * (z. B. Projektmitgliedschaften) und rollen bei einem Fehler mit zurück.
     */
    override fun delete(id: UUID) {
        // Sperrt die Gruppenzeile zuerst: ein gleichzeitiges Einfügen mit Verweis auf die Gruppe (Fremdschlüsselprüfung)
        // wartet bis zum Ende dieser Transaktion, ein schon eingefügter Verweis wird vor dem Ereignis bestätigt.
        val locked =
            jdbc
                .sql("SELECT id FROM user_group WHERE id = :id FOR UPDATE")
                .param("id", id)
                .query(UUID::class.java)
                .optional()
        if (locked.isEmpty) throw groupNotFound()
        events.publishEvent(GroupDeleting(id))
        jdbc.sql("DELETE FROM group_member WHERE group_id = :id").param("id", id).update()
        jdbc.sql("DELETE FROM user_group WHERE id = :id").param("id", id).update()
    }

    override fun addMember(
        id: UUID,
        userId: UUID,
    ) {
        if (!exists("user_group", id)) throw groupNotFound()
        if (!exists("app_user", userId)) throw IdentityException("user.notFound", 404)
        jdbc
            .sql("INSERT INTO group_member (group_id, user_id) VALUES (:g, :u) ON CONFLICT DO NOTHING")
            .param("g", id)
            .param("u", userId)
            .update()
    }

    override fun removeMember(
        id: UUID,
        userId: UUID,
    ) {
        jdbc
            .sql("DELETE FROM group_member WHERE group_id = :g AND user_id = :u")
            .param("g", id)
            .param("u", userId)
            .update()
    }

    private fun exists(
        table: String,
        id: UUID,
    ): Boolean =
        jdbc
            .sql("SELECT EXISTS (SELECT 1 FROM $table WHERE id = :id)")
            .param("id", id)
            .query(Boolean::class.java)
            .single()

    private fun groupNotFound() = IdentityException("group.notFound", 404)

    private companion object {
        val KEY = Regex("^[a-z][a-z0-9-]{1,31}$")
    }
}
