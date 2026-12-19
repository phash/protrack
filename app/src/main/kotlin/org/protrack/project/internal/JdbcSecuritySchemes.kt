package org.protrack.project.internal

import org.protrack.common.UuidV7
import org.protrack.project.ProjectException
import org.protrack.project.SchemeLevel
import org.protrack.project.SecurityScheme
import org.protrack.project.SecuritySchemes
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.util.UUID

/**
 * Sichtbarkeitsschemata (Spec S1-1b 7.1, 7.3). Jede Änderung an den Stufen sperrt zuerst die Schemazeile (`FOR UPDATE`):
 * So nummerieren gleichzeitige Änderungen am selben Schema nacheinander, und jede liest die Ränge erst nach dem Commit der
 * vorigen.
 */
@Repository
@Transactional
class JdbcSecuritySchemes(
    private val jdbc: JdbcClient,
) : SecuritySchemes {
    @Transactional(readOnly = true)
    override fun list(): List<SecurityScheme> = load(null)

    @Transactional(readOnly = true)
    override fun find(id: UUID): SecurityScheme? = load(id).singleOrNull()

    override fun create(
        key: String,
        name: String,
        firstLevelKey: String,
        firstLevelName: String,
    ): SecurityScheme {
        if (!KEY.matches(key)) throw ProjectException("scheme.keyInvalid", 400)
        checkLevelKey(firstLevelKey)
        val id = UuidV7.generate()
        try {
            jdbc
                .sql("INSERT INTO security_scheme (id, key, name) VALUES (:id, :key, :name)")
                .param("id", id)
                .param("key", key)
                .param("name", name)
                .update()
        } catch (e: DuplicateKeyException) {
            throw ProjectException("scheme.keyTaken", 409)
        }
        insertLevel(id, firstLevelKey, firstLevelName, 0)
        return reload(id)
    }

    override fun rename(
        id: UUID,
        name: String,
    ): SecurityScheme {
        val updated =
            jdbc
                .sql("UPDATE security_scheme SET name = :name WHERE id = :id")
                .param("name", name)
                .param("id", id)
                .update()
        if (updated == 0) throw schemeNotFound()
        return reload(id)
    }

    override fun addLevel(
        id: UUID,
        key: String,
        name: String,
        afterLevelId: UUID,
    ): SecurityScheme {
        checkLevelKey(key)
        lockScheme(id)
        val afterRank = rankOf(id, afterLevelId)
        // Die Eindeutigkeit des Rangs gilt erst am Ende der Transaktion; dazwischen darf ein Rang kurz doppelt sein.
        jdbc.sql("SET CONSTRAINTS security_scheme_level_rank_uq DEFERRED").update()
        jdbc
            .sql("UPDATE security_scheme_level SET rank = rank + 1 WHERE scheme_id = :id AND rank > :rank")
            .param("id", id)
            .param("rank", afterRank)
            .update()
        val levelId = insertLevel(id, key, name, afterRank + 1)
        rankConstraintImmediate()
        // Je Projekt und Stufe seines Schemas genau eine Projektstufe (Spec 7.1).
        jdbc
            .sql("SELECT id FROM project WHERE security_scheme_id = :id")
            .param("id", id)
            .query(UUID::class.java)
            .list()
            .forEach { projectId ->
                jdbc
                    .sql(
                        "INSERT INTO security_level (id, project_id, scheme_id, scheme_level_id) " +
                            "VALUES (:id, :projectId, :schemeId, :levelId)",
                    ).param("id", UuidV7.generate())
                    .param("projectId", projectId)
                    .param("schemeId", id)
                    .param("levelId", levelId)
                    .update()
            }
        return reload(id)
    }

    override fun renameLevel(
        id: UUID,
        levelId: UUID,
        name: String,
    ): SecurityScheme {
        val updated =
            jdbc
                .sql("UPDATE security_scheme_level SET name = :name WHERE id = :levelId AND scheme_id = :id")
                .param("name", name)
                .param("levelId", levelId)
                .param("id", id)
                .update()
        if (updated == 0) throw levelNotFound()
        return reload(id)
    }

    override fun deleteLevel(
        id: UUID,
        levelId: UUID,
    ): SecurityScheme {
        lockScheme(id)
        val rank = rankOf(id, levelId)
        if (rank == 0) throw ProjectException("level.firstFixed", 409)
        val referenced =
            jdbc
                .sql(
                    """
                    SELECT EXISTS (SELECT 1 FROM security_scheme_clearance WHERE level_id = :levelId)
                        OR EXISTS (SELECT 1 FROM project WHERE default_level_id = :levelId)
                    """.trimIndent(),
                ).param("levelId", levelId)
                .query(Boolean::class.java)
                .single()
        if (referenced) throw levelInUse()
        // Arbeitspakete verweisen mit ON DELETE RESTRICT auf ihre Projektstufe; der Fremdschlüssel meldet sie, ohne dass
        // project die Tabelle work_item liest (Modulregel).
        try {
            jdbc.sql("DELETE FROM security_level WHERE scheme_level_id = :levelId").param("levelId", levelId).update()
        } catch (e: DataIntegrityViolationException) {
            throw levelInUse()
        }
        jdbc.sql("DELETE FROM security_scheme_level WHERE id = :levelId").param("levelId", levelId).update()
        jdbc.sql("SET CONSTRAINTS security_scheme_level_rank_uq DEFERRED").update()
        jdbc
            .sql("UPDATE security_scheme_level SET rank = rank - 1 WHERE scheme_id = :id AND rank > :rank")
            .param("id", id)
            .param("rank", rank)
            .update()
        rankConstraintImmediate()
        return reload(id)
    }

    override fun setClearance(
        id: UUID,
        roleId: UUID,
        levelId: UUID?,
    ): SecurityScheme {
        lockScheme(id)
        val roleExists =
            jdbc
                .sql("SELECT EXISTS (SELECT 1 FROM role WHERE id = :id)")
                .param("id", roleId)
                .query(Boolean::class.java)
                .single()
        if (!roleExists) throw ProjectException("role.notFound", 404)
        if (levelId == null) {
            // Ohne Freigabe-Zeile sieht die Rolle genau Rang 0 (Spec 7.1).
            jdbc
                .sql("DELETE FROM security_scheme_clearance WHERE scheme_id = :id AND role_id = :roleId")
                .param("id", id)
                .param("roleId", roleId)
                .update()
        } else {
            rankOf(id, levelId)
            jdbc
                .sql(
                    """
                    INSERT INTO security_scheme_clearance (scheme_id, role_id, level_id) VALUES (:id, :roleId, :levelId)
                    ON CONFLICT (scheme_id, role_id) DO UPDATE SET level_id = EXCLUDED.level_id
                    """.trimIndent(),
                ).param("id", id)
                .param("roleId", roleId)
                .param("levelId", levelId)
                .update()
        }
        return reload(id)
    }

    /** Projekte verweisen mit ON DELETE RESTRICT auf das Schema; Stufen und Freigaben fallen mit (ON DELETE CASCADE). */
    override fun delete(id: UUID) {
        val deleted =
            try {
                jdbc.sql("DELETE FROM security_scheme WHERE id = :id").param("id", id).update()
            } catch (e: DataIntegrityViolationException) {
                throw ProjectException("scheme.inUse", 409)
            }
        if (deleted == 0) throw schemeNotFound()
    }

    /**
     * Prüft die aufgeschobene Eindeutigkeit des Rangs sofort nach dem Neunummerieren, statt erst beim Commit; ein Fehler
     * fällt so in dieser Methode auf und nicht in einer späteren Anweisung derselben Transaktion.
     */
    private fun rankConstraintImmediate() {
        jdbc.sql("SET CONSTRAINTS security_scheme_level_rank_uq IMMEDIATE").update()
    }

    /** Stufenschlüssel nach derselben Regel wie Rollen- und Schemaschlüssel; `level.keyInvalid` 400. */
    private fun checkLevelKey(key: String) {
        if (!KEY.matches(key)) throw ProjectException("level.keyInvalid", 400)
    }

    private fun lockScheme(id: UUID) {
        jdbc
            .sql("SELECT id FROM security_scheme WHERE id = :id FOR UPDATE")
            .param("id", id)
            .query(UUID::class.java)
            .optional()
            .orElseThrow { schemeNotFound() }
    }

    /** Rang der Stufe [levelId] im Schema [id]; `level.notFound`, wenn sie nicht zu diesem Schema gehört. */
    private fun rankOf(
        id: UUID,
        levelId: UUID,
    ): Int =
        jdbc
            .sql("SELECT rank FROM security_scheme_level WHERE id = :levelId AND scheme_id = :id")
            .param("levelId", levelId)
            .param("id", id)
            .query(Int::class.java)
            .optional()
            .orElseThrow { levelNotFound() }

    private fun insertLevel(
        schemeId: UUID,
        key: String,
        name: String,
        rank: Int,
    ): UUID {
        val levelId = UuidV7.generate()
        try {
            jdbc
                .sql("INSERT INTO security_scheme_level (id, scheme_id, key, name, rank) VALUES (:id, :schemeId, :key, :name, :rank)")
                .param("id", levelId)
                .param("schemeId", schemeId)
                .param("key", key)
                .param("name", name)
                .param("rank", rank)
                .update()
        } catch (e: DuplicateKeyException) {
            throw ProjectException("level.keyTaken", 409)
        }
        return levelId
    }

    private fun reload(id: UUID) = load(id).single()

    /** Alle Schemata nach Schlüssel oder nur das mit [id]; Stufen nach Rang aufsteigend. */
    private fun load(id: UUID?): List<SecurityScheme> {
        val levels =
            jdbc
                .sql("SELECT id, scheme_id, key, name, rank FROM security_scheme_level" + filter(id, "scheme_id") + " ORDER BY rank")
                .apply { if (id != null) param("id", id) }
                .query { rs, _ ->
                    rs.getObject("scheme_id", UUID::class.java) to
                        SchemeLevel(rs.getObject("id", UUID::class.java), rs.getString("key"), rs.getString("name"), rs.getInt("rank"))
                }.list()
                .groupBy({ it.first }, { it.second })
        val clearances =
            jdbc
                .sql("SELECT scheme_id, role_id, level_id FROM security_scheme_clearance" + filter(id, "scheme_id"))
                .apply { if (id != null) param("id", id) }
                .query { rs, _ ->
                    Triple(
                        rs.getObject("scheme_id", UUID::class.java),
                        rs.getObject("role_id", UUID::class.java),
                        rs.getObject("level_id", UUID::class.java),
                    )
                }.list()
                .groupBy({ it.first }, { it.second to it.third })
                .mapValues { (_, pairs) -> pairs.toMap() }
        return jdbc
            .sql("SELECT id, key, name FROM security_scheme" + filter(id, "id") + " ORDER BY key")
            .apply { if (id != null) param("id", id) }
            .query { rs, _ ->
                val schemeId = rs.getObject("id", UUID::class.java)
                SecurityScheme(
                    schemeId,
                    rs.getString("key"),
                    rs.getString("name"),
                    levels[schemeId].orEmpty(),
                    clearances[schemeId].orEmpty(),
                )
            }.list()
    }

    private fun levelNotFound() = ProjectException("level.notFound", 404)

    private fun levelInUse() = ProjectException("level.inUse", 409)

    private fun schemeNotFound() = ProjectException("scheme.notFound", 404)
}
