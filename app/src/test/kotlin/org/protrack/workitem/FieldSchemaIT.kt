package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.protrack.common.UuidV7
import org.protrack.testsupport.FreshDatabase
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.TestData
import org.protrack.testsupport.assertSqlState
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.support.JdbcTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

/** Schema der freien Felder (V0025): Definition, Auswahlwerte, Bindung an Typen und der Auslöser `field_migration`. */
class FieldSchemaIT : PostgresTestBase() {
    @Test
    fun `key is unique among global fields and within a project`() {
        val a = data.projectWithLevels("AA").id
        val b = data.projectWithLevels("BB").id
        data.field("customer", "text", projectId = a)
        data.field("customer", "text", projectId = b)
        data.field("severity", "text")

        assertSqlState("23505") { data.field("customer", "number", projectId = a) }
        assertSqlState("23505") { data.field("severity", "number") }
    }

    @Test
    fun `key has the fixed form`() {
        listOf("ab", "a1-b", "a" + "x".repeat(31)).forEach { data.field(it, "text") }

        for (key in listOf("a", "1a", "Ab", "a_b", "a b", "ab\n", "a" + "x".repeat(32))) {
            assertSqlState("23514") { data.field(key, "text") }
        }
    }

    @Test
    fun `exactly the seven data types are accepted`() {
        val types = listOf("text", "number", "date", "boolean", "select", "multi_select", "user")
        types.forEachIndexed { index, type -> data.field("field-$index", type) }

        assertSqlState("23514") { data.field("other", "formula") }
        assertSqlState("23514") { data.field("other", "TEXT") }
    }

    @Test
    fun `a new field starts at revision 1 with an empty validation object`() {
        jdbc
            .sql("INSERT INTO field_definition (id, key, name, data_type) VALUES (:id, 'plain', 'Plain', 'text')")
            .param("id", UuidV7.generate())
            .update()

        val row = jdbc.sql("SELECT revision, validation::text AS validation FROM field_definition").query().singleRow()
        assertThat(row).containsEntry("revision", 1L).containsEntry("validation", "{}")
        assertSqlState("23514") { data.field("list", "text", validation = "[]") }
    }

    @Test
    fun `names of fields and options hold 1 to 100 characters`() {
        val field = data.field("customer", "select")
        val option = data.option(field, "A", 0)
        for ((table, id) in listOf("field_definition" to field, "field_option" to option)) {
            rename(table, id, "x".repeat(100))
            for (name in listOf("", " \t\n", "x".repeat(101))) assertSqlState("23514") { rename(table, id, name) }
        }
    }

    @Test
    fun `option name and position are unique within a field`() {
        val field = data.field("severity", "select")
        val other = data.field("color", "select")
        data.option(field, "high", 0)
        data.option(other, "high", 0)

        assertSqlState("23505") { data.option(field, "high", 1) }
        assertSqlState("23505") { data.option(field, "low", 0) }
        assertSqlState("23514") { data.option(field, "low", -1) }
        assertThat(jdbc.sql("SELECT bool_or(archived) FROM field_option").query(Boolean::class.java).single()).isFalse()
    }

    @Test
    fun `positions and names can be swapped within one transaction`() {
        val field = data.field("severity", "select")
        val first = data.option(field, "high", 0)
        val second = data.option(field, "low", 1)

        inTransaction {
            place(first, "low", 1)
            place(second, "high", 0)
        }

        assertThat(
            jdbc
                .sql("SELECT id FROM field_option WHERE field_id = :f ORDER BY position")
                .param("f", field)
                .query(UUID::class.java)
                .list(),
        ).containsExactly(second, first)
    }

    @Test
    fun `a position or name used twice fails at commit`() {
        val field = data.field("severity", "select")
        val first = data.option(field, "high", 0)
        data.option(field, "low", 1)

        assertSqlState("23505") { inTransaction { place(first, "high", 1) } }
        assertSqlState("23505") { inTransaction { place(first, "low", 0) } }
    }

    @Test
    fun `deleting a bound field or a bound type is refused`() {
        val type = data.type("task")
        val field = data.field("severity", "select")
        data.option(field, "high", 0)
        data.binding(type, field)

        assertSqlState("23001") { delete("field_definition", field) }
        assertSqlState("23001") { delete("work_item_type", type) }

        jdbc.sql("DELETE FROM field_binding").update()
        delete("field_definition", field)
        delete("work_item_type", type)
        assertThat(jdbc.sql("SELECT count(*) FROM field_option").query(Long::class.java).single()).isZero()
    }

    @Test
    fun `a project with own fields or bindings cannot be deleted`() {
        val withField = data.projectWithLevels("AA").id
        data.field("customer", "text", projectId = withField)
        val withBinding = data.projectWithLevels("BB").id
        data.binding(data.type("task", projectId = withBinding), data.field("severity", "text"), projectId = withBinding)
        jdbc.sql("DELETE FROM security_level").update()

        assertSqlState("23001") { delete("project", withField) }
        assertSqlState("23001") { delete("project", withBinding) }
    }

    @Test
    fun `a field is bound to a type only once`() {
        val type = data.type("task")
        val field = data.field("customer", "text")
        val project = data.projectWithLevels("PT").id
        val own = data.field("own", "text", projectId = project)
        data.binding(type, field)
        data.binding(type, own, projectId = project)

        assertSqlState("23505") { data.binding(type, field) }
        assertSqlState("23505") { data.binding(type, own, projectId = project) }
    }

    @Test
    fun `the scope of a binding follows from its field and its type`() {
        val a = data.projectWithLevels("AA").id
        val b = data.projectWithLevels("BB").id
        val globalType = data.type("task")
        val typeOfA = data.type("audit", projectId = a)
        val globalField = data.field("severity", "text")
        val fieldOfA = data.field("customer", "text", projectId = a)
        val fieldOfB = data.field("customer", "text", projectId = b)

        refusedScope { data.binding(globalType, fieldOfA) }
        refusedScope { data.binding(globalType, fieldOfA, projectId = b) }
        refusedScope { data.binding(globalType, globalField, projectId = a) }
        refusedScope { data.binding(typeOfA, globalField) }
        refusedScope { data.binding(typeOfA, globalField, projectId = b) }
        for (project in listOf(null, a, b)) refusedScope { data.binding(typeOfA, fieldOfB, projectId = project) }

        data.binding(globalType, globalField)
        data.binding(globalType, fieldOfA, projectId = a)
        data.binding(typeOfA, globalField, projectId = a)
        data.binding(typeOfA, fieldOfA, projectId = a)
        refusedScope { jdbc.sql("UPDATE field_binding SET project_id = NULL WHERE field_id = :id").param("id", fieldOfA).update() }
    }

    /** 23514 melden auch die CHECKs der Tabelle; der Name zeigt, dass es diese Regel war. */
    private fun refusedScope(block: () -> Unit) {
        assertThatThrownBy { block() }.hasStackTraceContaining("field_binding_scope")
        assertSqlState("23514", block)
    }

    @Test
    fun `a binding to an unknown field or type is reported by the foreign key`() {
        assertSqlState("23503") { data.binding(data.type("task"), UuidV7.generate()) }
        assertSqlState("23503") { data.binding(UuidV7.generate(), data.field("severity", "text")) }
    }

    @Test
    fun `a default value is absent or a real JSON value`() {
        val type = data.type("task")
        data.binding(type, data.field("without", "boolean"))
        data.binding(type, data.field("with", "boolean"), defaultValue = "false", required = true, position = 1)

        assertSqlState("23514") { data.binding(type, data.field("null-value", "boolean"), defaultValue = "null") }
        assertSqlState("23514") { data.binding(type, data.field("negative", "boolean"), position = -1) }
    }

    @Test
    fun `a field migration names no causing work item`() {
        val item = itemIn(data, data.type("task"))
        activity(jdbc, item, "field_migration", null)

        assertSqlState("23514") { activity(jdbc, item, "field_migration", item) }
        assertSqlState("23514") { activity(jdbc, item, "magic", item) }
    }

    @Test
    fun `migration keeps existing tickets, types and history`() {
        FreshDatabase.use(jdbc, postgres) { db ->
            db.migrate("0024")
            val old = TestData(db.jdbc)
            val item = itemIn(old, old.type("own"))
            activity(db.jdbc, item, "direct", null)
            activity(db.jdbc, item, "container_level", item)
            activity(db.jdbc, item, "move", item)
            val before = listOf("work_item", "work_item_type", "activity").map { rows(db.jdbc, it) }

            db.migrate()

            assertThat(listOf("work_item", "work_item_type", "activity").map { rows(db.jdbc, it) }).isEqualTo(before)
            activity(db.jdbc, item, "field_migration", null)
            assertSqlState("23514") { activity(db.jdbc, item, "direct", item) }
            assertSqlState("23514") { activity(db.jdbc, item, "move", null) }
        }
    }

    private fun itemIn(
        target: TestData,
        typeId: UUID,
    ): UUID {
        val project = target.projectWithLevels("PT")
        return target.workItem(project.id, typeId, project.securityLevelIds[0])
    }

    private fun rows(
        client: JdbcClient,
        table: String,
    ): List<String?> = client.sql("SELECT to_jsonb(t)::text FROM $table t ORDER BY id").query(String::class.java).list()

    private fun activity(
        client: JdbcClient,
        item: UUID,
        cause: String,
        causeItem: UUID?,
    ) {
        client
            .sql(
                """
                INSERT INTO activity (id, work_item_id, actor_kind, field, cause_kind, cause_work_item_id)
                VALUES (:id, :item, 'system', 'title', :cause, CAST(:causeItem AS uuid))
                """.trimIndent(),
            ).param("id", UuidV7.generate())
            .param("item", item)
            .param("cause", cause)
            .param("causeItem", causeItem)
            .update()
    }

    private fun inTransaction(block: () -> Unit) = TransactionTemplate(JdbcTransactionManager(dataSource)).executeWithoutResult { block() }

    private fun place(
        option: UUID,
        name: String,
        position: Int,
    ) = jdbc
        .sql("UPDATE field_option SET name = :name, position = :position WHERE id = :id")
        .param("name", name)
        .param("position", position)
        .param("id", option)
        .update()

    private fun rename(
        table: String,
        id: UUID,
        name: String,
    ) = jdbc
        .sql("UPDATE $table SET name = :name WHERE id = :id")
        .param("name", name)
        .param("id", id)
        .update()

    private fun delete(
        table: String,
        id: UUID,
    ) = jdbc.sql("DELETE FROM $table WHERE id = :id").param("id", id).update()
}
