package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState
import java.util.UUID

/** Schema von `activity` und `work_item_comment`: Anfüge-Protokoll, Handelnder, Auslöser, gelöschte Kommentare. */
class ActivitySchemaIT : PostgresTestBase() {
    private lateinit var item: UUID
    private lateinit var user: UUID

    @BeforeEach
    fun itemAndUser() {
        val p = data.projectWithLevels("PT")
        item = data.workItem(p.id, data.type("task"), p.securityLevelIds[0])
        user = data.user("author")
    }

    @Test
    fun `activity rejects update and delete`() {
        activity("human", user, null)

        assertSqlState("23514") { jdbc.sql("UPDATE activity SET field = 'other'").update() }
        assertSqlState("23514") { jdbc.sql("DELETE FROM activity").update() }

        assertThat(jdbc.sql("SELECT field FROM activity").query(String::class.java).list()).containsExactly("title")
    }

    @Test
    fun `activity can be truncated`() {
        activity("system", null, null)

        jdbc.sql("TRUNCATE activity").update()

        assertThat(jdbc.sql("SELECT count(*) FROM activity").query(Long::class.java).single()).isZero()
    }

    @Test
    fun `actor columns accept exactly the allowed combinations`() {
        val token = UuidV7.generate()
        val allowed = setOf(Triple("human", true, false), Triple("agent", true, true), Triple("system", false, false))
        for (kind in listOf("human", "agent", "system", "robot")) {
            for (withPrincipal in listOf(true, false)) {
                for (withToken in listOf(true, false)) {
                    val principalId = if (withPrincipal) user else null
                    val tokenId = if (withToken) token else null
                    if (Triple(kind, withPrincipal, withToken) in allowed) {
                        activity(kind, principalId, tokenId)
                        comment(kind, principalId, tokenId)
                    } else {
                        assertSqlState("23514") { activity(kind, principalId, tokenId) }
                        assertSqlState("23514") { comment(kind, principalId, tokenId) }
                    }
                }
            }
        }
        assertThat(jdbc.sql("SELECT count(*) FROM activity").query(Long::class.java).single()).isEqualTo(3)
        assertThat(jdbc.sql("SELECT count(*) FROM work_item_comment").query(Long::class.java).single()).isEqualTo(3)
    }

    @Test
    fun `a cascade names the causing work item, a direct change does not`() {
        activity("system", null, null, "container_level", item)
        activity("system", null, null, "move", item)

        assertSqlState("23514") { activity("system", null, null, "direct", item) }
        assertSqlState("23514") { activity("system", null, null, "container_level", null) }
        assertSqlState("23514") { activity("system", null, null, "move", null) }
        assertSqlState("23514") { activity("system", null, null, "magic", item) }
    }

    @Test
    fun `an entry names only a comment of its own work item`() {
        val own = comment("human", user, null)
        val p = data.projectWithLevels("QQ")
        val foreign = comment("human", user, null, workItem = data.workItem(p.id, data.type("bug"), p.securityLevelIds[0]))

        activity("human", user, null, commentId = own)
        assertSqlState("23503") { activity("human", user, null, commentId = foreign) }
    }

    @Test
    fun `comment body holds at most 50000 characters`() {
        comment("human", user, null, "x".repeat(50_000))
        assertSqlState("23514") { comment("human", user, null, "x".repeat(50_001)) }
    }

    @Test
    fun `a deleted comment keeps its row without text`() {
        comment("human", user, null)

        assertSqlState("23514") { jdbc.sql("UPDATE work_item_comment SET deleted_at = now()").update() }
        assertSqlState("23514") { jdbc.sql("UPDATE work_item_comment SET body = NULL, body_html = NULL").update() }
        assertSqlState("23514") {
            jdbc.sql("UPDATE work_item_comment SET deleted_by_principal_id = :u").param("u", user).update()
        }

        jdbc
            .sql("UPDATE work_item_comment SET body = NULL, body_html = NULL, deleted_at = now(), deleted_by_principal_id = :u")
            .param("u", user)
            .update()
    }

    private fun activity(
        kind: String,
        principalId: UUID?,
        tokenId: UUID?,
        cause: String = "direct",
        causeItem: UUID? = null,
        commentId: UUID? = null,
    ) {
        jdbc
            .sql(
                """
                INSERT INTO activity (id, work_item_id, actor_kind, principal_id, token_id, field, new_value, cause_kind,
                                      cause_work_item_id, comment_id)
                VALUES (:id, :item, :kind, CAST(:principal AS uuid), CAST(:token AS uuid), 'title', '"x"', :cause,
                        CAST(:causeItem AS uuid), CAST(:comment AS uuid))
                """.trimIndent(),
            ).param("id", UuidV7.generate())
            .param("item", item)
            .param("kind", kind)
            .param("principal", principalId)
            .param("token", tokenId)
            .param("cause", cause)
            .param("causeItem", causeItem)
            .param("comment", commentId)
            .update()
    }

    private fun comment(
        kind: String,
        principalId: UUID?,
        tokenId: UUID?,
        body: String = "x",
        workItem: UUID = item,
    ): UUID {
        val id = UuidV7.generate()
        jdbc
            .sql(
                """
                INSERT INTO work_item_comment (id, work_item_id, body, body_html, actor_kind, principal_id, token_id)
                VALUES (:id, :item, :body, '<p>x</p>', :kind, CAST(:principal AS uuid), CAST(:token AS uuid))
                """.trimIndent(),
            ).param("id", id)
            .param("item", workItem)
            .param("body", body)
            .param("kind", kind)
            .param("principal", principalId)
            .param("token", tokenId)
            .update()
        return id
    }
}
