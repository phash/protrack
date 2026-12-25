package org.protrack.workflow.internal

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workflow.InvalidWorkflowModelException
import org.protrack.workflow.ModelRule
import org.protrack.workflow.ModelViolation
import org.protrack.workflow.StatusKey
import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.WorkflowTestModels
import org.protrack.workflow.expression.ExpressionChecker
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.UUID

class JdbcWorkflowModelRegistryTest : PostgresTestBase() {
    @Autowired private lateinit var registry: WorkflowModelRegistry

    @Autowired private lateinit var checker: ExpressionChecker

    private fun count(
        tail: String,
        arg: Any,
    ): Long =
        jdbc
            .sql("SELECT count(*) FROM $tail")
            .param(arg)
            .query(Long::class.java)
            .single()

    private fun keyOf(definitionId: UUID) = "wf_" + definitionId.toString().replace("-", "")

    @Test
    fun `register writes definition, version and statuses and is repeatable`() {
        val m = WorkflowTestModels.simple()
        registry.register(m, "<definitions/>")
        registry.register(m, "<definitions/>")

        assertThat(count("workflow_definition WHERE id = ? AND key = '${keyOf(m.definitionId)}'", m.definitionId)).isEqualTo(1L)
        assertThat(
            count("workflow_definition_version WHERE id = ? AND version = 1 AND needs_engine = false", m.definitionVersionId),
        ).isEqualTo(1L)
        assertThat(count("workflow_status WHERE definition_id = ?", m.definitionId)).isEqualTo(4L)
        assertThat(
            count("workflow_status WHERE definition_id = ? AND key = 'done' AND category = 'done' AND is_end", m.definitionId),
        ).isEqualTo(1L)
        assertThat(registry.byVersion(m.definitionVersionId)).isEqualTo(m)
    }

    @Test
    fun `second version reuses status rows and adds new ones`() {
        val v1 = WorkflowTestModels.simple()
        val v3 = WorkflowTestModels.withTimer(v1)
        registry.register(v1, "<definitions/>")
        registry.register(v3, "<definitions/>")

        assertThat(count("workflow_status WHERE definition_id = ?", v1.definitionId)).isEqualTo(5L)
        assertThat(count("workflow_definition_version WHERE id = ? AND needs_engine", v3.definitionVersionId)).isEqualTo(1L)
    }

    @Test
    fun `register rejects a version that changes the id of an existing status`() {
        val v1 = WorkflowTestModels.simple()
        registry.register(v1, "<definitions/>")
        val v2 = WorkflowTestModels.simpleV2(v1)
        val changed =
            v2.copy(statuses = v2.statuses.map { if (it.key == StatusKey("open")) it.copy(id = UUID.randomUUID()) else it })

        val e = assertThrows<InvalidWorkflowModelException> { registry.register(changed, "<definitions/>") }

        assertThat(e.violations).containsExactly(ModelViolation(ModelRule.STATUS_ID_CHANGED, "open"))
        assertThat(count("workflow_definition_version WHERE id = ?", changed.definitionVersionId)).isEqualTo(0L)
    }

    @Test
    fun `register adopts rows that exist already and leaves key and bpmn_xml untouched`() {
        val m = WorkflowTestModels.simple()
        jdbc
            .sql("INSERT INTO workflow_definition (id, key, name) VALUES (?, 'perf_simple', 'perf_simple')")
            .param(m.definitionId)
            .update()
        jdbc
            .sql("INSERT INTO workflow_definition_version (id, definition_id, version, bpmn_xml, needs_engine) VALUES (?, ?, 1, '', false)")
            .param(m.definitionVersionId)
            .param(m.definitionId)
            .update()
        m.statuses.forEach { s ->
            jdbc
                .sql("INSERT INTO workflow_status (id, definition_id, key, name, category, is_end) VALUES (?, ?, ?, ?, ?, ?)")
                .param(s.id)
                .param(m.definitionId)
                .param(s.key.value)
                .param(s.name)
                .param(s.category.name.lowercase())
                .param(s.isEnd)
                .update()
        }

        registry.register(m, "<definitions/>")

        assertThat(
            jdbc
                .sql("SELECT key FROM workflow_definition WHERE id = ?")
                .param(m.definitionId)
                .query(String::class.java)
                .single(),
        ).isEqualTo("perf_simple")
        assertThat(
            jdbc
                .sql("SELECT bpmn_xml FROM workflow_definition_version WHERE id = ?")
                .param(m.definitionVersionId)
                .query(String::class.java)
                .single(),
        ).isEqualTo("")
        assertThat(count("workflow_status WHERE definition_id = ?", m.definitionId)).isEqualTo(4L)
        assertThat(registry.byVersion(m.definitionVersionId)).isEqualTo(m)
    }

    @Test fun `register rejects a model whose condition is outside the allowlist`() {
        val m =
            WorkflowTestModels.simple().let { s ->
                s.copy(
                    transitions =
                        s.transitions.map {
                            if (it.key.value == "to_review") it.copy(condition = "\${runtimeService.deleteDeployment('x')}") else it
                        },
                )
            }
        val e = assertThrows<InvalidWorkflowModelException> { registry.register(m, "<definitions/>") }
        assertThat(e.violations).containsExactly(ModelViolation(ModelRule.CONDITION_REJECTED, "to_review"))
        assertThat(count("workflow_definition WHERE id = ?", m.definitionId)).isEqualTo(0)
    }

    /** Zählt die Anweisungen: Der Messweg liest eine bekannte Version nie aus der Datenbank. */
    private class CountingJdbc(
        private val delegate: JdbcClient,
    ) : JdbcClient by delegate {
        var statements = 0

        override fun sql(sql: String): JdbcClient.StatementSpec {
            statements++
            return delegate.sql(sql)
        }
    }

    @Test
    fun `a new process reads a stored version once from the database`() {
        val v1 = WorkflowTestModels.withTimer(WorkflowTestModels.simple())
        registry.register(v1, BpmnGenerator.toBpmnXml(v1))
        val counting = CountingJdbc(jdbc)
        val fresh = JdbcWorkflowModelRegistry(counting, checker)

        assertThat(fresh.byVersion(v1.definitionVersionId)).isEqualTo(v1)
        val statements = counting.statements
        assertThat(statements).isPositive()
        repeat(3) { assertThat(fresh.byVersion(v1.definitionVersionId)).isEqualTo(v1) }
        assertThat(counting.statements).isEqualTo(statements)
    }

    @Test
    fun `a registered version is never read`() {
        val counting = CountingJdbc(jdbc)
        val fresh = JdbcWorkflowModelRegistry(counting, checker)
        val m = WorkflowTestModels.simple()
        fresh.register(m, "")
        val statements = counting.statements

        assertThat(fresh.byVersion(m.definitionVersionId)).isEqualTo(m)
        assertThat(counting.statements).isEqualTo(statements)
    }

    @Test
    fun `a stored version without readable BPMN cannot be loaded`() {
        val m = WorkflowTestModels.simple()
        for (bpmn in listOf("", "<definitions/>")) {
            val broken = m.copy(definitionVersionId = UUID.randomUUID(), version = if (bpmn.isEmpty()) 1 else 2)
            registry.register(broken, bpmn)
            assertThrows<IllegalStateException> { JdbcWorkflowModelRegistry(jdbc, checker).byVersion(broken.definitionVersionId) }
        }
    }

    @Test
    fun `byVersion fails for an unknown version`() {
        assertThrows<IllegalStateException> { registry.byVersion(UUID.randomUUID()) }
    }
}
