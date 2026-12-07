package org.protrack.workflow.internal

import org.protrack.workflow.InvalidWorkflowModelException
import org.protrack.workflow.ModelRule
import org.protrack.workflow.ModelViolation
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.expression.CheckResult
import org.protrack.workflow.expression.ExpressionChecker
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.annotation.Transactional
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Hält Modelle nur im Speicher dieses Prozesses; vorhandene Zeilen (gleiche id) bleiben unverändert. */
@Component
class JdbcWorkflowModelRegistry(
    private val jdbc: JdbcClient,
    private val checker: ExpressionChecker,
) : WorkflowModelRegistry {
    private val models = ConcurrentHashMap<UUID, WorkflowModel>()

    @Transactional
    override fun register(
        model: WorkflowModel,
        bpmnXml: String,
    ) {
        val existing =
            jdbc
                .sql("SELECT key, id FROM workflow_status WHERE definition_id = :definitionId")
                .param("definitionId", model.definitionId)
                .query { rs, _ -> rs.getString("key") to rs.getObject("id", UUID::class.java) }
                .list()
                .toMap()
        val rejectedConditions =
            model.transitions
                .filter { t -> t.condition?.let { checker.check(it) is CheckResult.Rejected } ?: false }
                .map { ModelViolation(ModelRule.CONDITION_REJECTED, it.key.value) }
        val changedStatusIds =
            model.statuses
                .filter { s -> existing[s.key.value]?.let { it != s.id } ?: false }
                .map { ModelViolation(ModelRule.STATUS_ID_CHANGED, it.key.value) }
        val violations = rejectedConditions + changedStatusIds
        if (violations.isNotEmpty()) throw InvalidWorkflowModelException(violations)

        jdbc
            .sql("INSERT INTO workflow_definition (id, key) VALUES (:id, :key) ON CONFLICT (id) DO NOTHING")
            .param("id", model.definitionId)
            .param("key", "wf_" + model.definitionId.toString().replace("-", ""))
            .update()
        jdbc
            .sql(
                """
                INSERT INTO workflow_definition_version (id, definition_id, version, bpmn_xml, needs_engine)
                VALUES (:id, :definitionId, :version, :bpmnXml, :needsEngine)
                ON CONFLICT (id) DO NOTHING
                """.trimIndent(),
            ).param("id", model.definitionVersionId)
            .param("definitionId", model.definitionId)
            .param("version", model.version)
            .param("bpmnXml", bpmnXml)
            .param("needsEngine", model.needsEngine)
            .update()
        model.statuses.forEach { s ->
            jdbc
                .sql(
                    """
                    INSERT INTO workflow_status (id, definition_id, key, category, is_end)
                    VALUES (:id, :definitionId, :key, :category, :isEnd)
                    ON CONFLICT (id) DO NOTHING
                    """.trimIndent(),
                ).param("id", s.id)
                .param("definitionId", model.definitionId)
                .param("key", s.key.value)
                .param("category", s.category.name.lowercase())
                .param("isEnd", s.isEnd)
                .update()
        }
        models[model.definitionVersionId] = model
    }

    override fun byVersion(definitionVersionId: UUID): WorkflowModel =
        models[definitionVersionId]
            ?: throw IllegalStateException("Workflow model version $definitionVersionId is not registered in this process")
}
