package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.assertSqlState
import org.protrack.testsupport.withLockTimeout
import java.sql.SQLException
import java.util.UUID

class SecurityInheritanceIT : PostgresTestBase() {
    private lateinit var p: UUID
    private lateinit var t: UUID
    private lateinit var public: UUID
    private lateinit var internal: UUID
    private lateinit var secret: UUID

    @BeforeEach
    fun levels() {
        val project = data.projectWithLevels("PT", listOf("public", "internal", "secret"))
        p = project.id
        t = data.type("task")
        public = project.securityLevelIds[0]
        internal = project.securityLevelIds[1]
        secret = project.securityLevelIds[2]
    }

    private fun setLevel(
        item: UUID,
        level: UUID,
    ) = jdbc
        .sql("UPDATE work_item SET security_level_id = :l WHERE id = :id")
        .param("l", level)
        .param("id", item)
        .update()

    private fun assertRejected(block: () -> Unit) {
        assertThatThrownBy { block() }.hasStackTraceContaining("work_item_security_inheritance")
        assertSqlState("23514", block)
    }

    @Test fun `a root item may carry any level`() {
        data.workItem(p, t, secret)
    }

    @Test fun `a child may be as restrictive as its parent or more open`() {
        val parent = data.workItem(p, t, internal)
        data.workItem(p, t, internal, parentId = parent)
        data.workItem(p, t, public, parentId = parent)
    }

    @Test fun `a child more restrictive than its parent is rejected on insert`() {
        val parent = data.workItem(p, t, internal)
        assertRejected { data.workItem(p, t, secret, parentId = parent) }
    }

    @Test fun `raising the level of a child above its parent is rejected on update`() {
        val parent = data.workItem(p, t, internal)
        val child = data.workItem(p, t, public, parentId = parent)
        assertRejected { setLevel(child, secret) }
    }

    @Test fun `lowering the level of a parent below a child is rejected`() {
        val parent = data.workItem(p, t, secret)
        data.workItem(p, t, internal, parentId = parent)
        assertRejected { setLevel(parent, public) }
        setLevel(parent, internal) // gleich dem Kind: erlaubt
    }

    @Test fun `moving a child under a more open parent is rejected`() {
        val open = data.workItem(p, t, public)
        val child = data.workItem(p, t, internal)
        assertRejected {
            jdbc
                .sql("UPDATE work_item SET parent_id = :n WHERE id = :id")
                .param("n", open)
                .param("id", child)
                .update()
        }
    }

    @Test fun `a level of another project is rejected`() {
        val foreign = data.projectWithLevels("QQ").securityLevelIds[0]
        assertRejected { data.workItem(p, t, foreign) }
    }

    @Test fun `changing only the title does not run into the check`() {
        val parent = data.workItem(p, t, internal)
        val child = data.workItem(p, t, public, parentId = parent)
        assertThat(jdbc.sql("UPDATE work_item SET title = 'new' WHERE id = :id").param("id", child).update()).isEqualTo(1)
    }

    @Test fun `a child insert waits for an uncommitted change of the parent level`() {
        val parent = data.workItem(p, t, secret)
        dataSource.connection.use { c1 ->
            c1.autoCommit = false
            c1.prepareStatement("UPDATE work_item SET security_level_id = ? WHERE id = ?").use {
                it.setObject(1, public)
                it.setObject(2, parent)
                it.executeUpdate()
            }
            dataSource.connection.use { c2 ->
                val ex =
                    c2.withLockTimeout(500) {
                        catchThrowableOfType(SQLException::class.java) {
                            c2
                                .prepareStatement(
                                    "INSERT INTO work_item (id, project_id, number, type_id, title, path, security_level_id, parent_id) " +
                                        "VALUES (?, ?, 99, ?, 'x', '1.99', ?, ?)",
                                ).use {
                                    it.setObject(1, UuidV7.generate())
                                    it.setObject(2, p)
                                    it.setObject(3, t)
                                    it.setObject(4, secret)
                                    it.setObject(5, parent)
                                    it.executeUpdate()
                                }
                        }
                    }
                assertThat(ex.sqlState).isEqualTo("55P03") // lock_not_available
            }
            c1.rollback()
        }
    }
}
