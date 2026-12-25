package org.protrack.workflow

import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.BeforeEach
import org.protrack.common.Actor
import org.protrack.testsupport.TestData.Companion.DEFAULT_WORKFLOW
import org.protrack.workflow.StatusCategory.DONE
import org.protrack.workflow.StatusCategory.IN_PROGRESS
import org.protrack.workflow.StatusCategory.OPEN
import org.protrack.workitem.FieldMigrationTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

/** Projekt und Benutzer aus [FieldMigrationTestBase]; `lead` darf im Projekt auch Workflows deployen, `admin` ist ohne Rolle. */
abstract class WorkflowsTestBase : FieldMigrationTestBase() {
    @Autowired protected lateinit var workflows: Workflows

    @Autowired protected lateinit var transactions: PlatformTransactionManager

    protected val defaultId: UUID = DEFAULT_WORKFLOW.definitionId

    @BeforeEach
    fun deployRights() {
        grant("lead")
    }

    protected fun grant(role: String) {
        jdbc
            .sql(
                "INSERT INTO permission_scheme_grant (scheme_id, role_id, action) " +
                    "SELECT s.id, r.id, 'deploy_workflow' FROM permission_scheme s, role r WHERE s.key = 'std' AND r.key = :role",
            ).param("role", role)
            .update()
    }

    protected fun revokeDeploy() = jdbc.sql("DELETE FROM permission_scheme_grant WHERE action = 'deploy_workflow'").update()

    protected fun <T : Any> inTransaction(block: () -> T): T = TransactionTemplate(transactions).execute { block() }

    protected fun problem(block: () -> Unit) = catchThrowableOfType(WorkflowException::class.java) { block() }?.let { it.key to it.status }

    protected fun status(
        key: String,
        category: StatusCategory = OPEN,
        isEnd: Boolean = category == DONE,
        name: String = "Name $key",
    ) = StatusDraft(StatusKey(key), name, category, isEnd)

    protected fun step(
        key: String,
        from: String,
        to: String,
        condition: String? = null,
        name: String = "Name $key",
    ) = TransitionDraft(TransitionKey(key), name, StatusKey(from), StatusKey(to), condition)

    /** open → doing → done, zurück von doing nach open. */
    protected fun draft(
        key: String? = "own",
        name: String = "Eigener",
        condition: String? = null,
    ) = WorkflowDraft(
        key,
        name,
        StatusKey("open"),
        listOf(status("open"), status("doing", IN_PROGRESS), status("done", DONE)),
        listOf(step("start", "open", "doing"), step("finish", "doing", "done", condition), step("back", "doing", "open")),
    )

    /** Neuer Stand mit einem zusätzlichen Status `review` zwischen doing und done. */
    protected fun withReview(draft: WorkflowDraft = draft(key = null)) =
        draft.copy(
            statuses = draft.statuses + status("review", IN_PROGRESS),
            transitions = draft.transitions + step("ask", "doing", "review") + step("accept", "review", "done"),
        )

    protected fun WorkflowDraft.renamed(
        key: String,
        name: String,
        category: StatusCategory? = null,
    ) = copy(statuses = statuses.map { if (it.key.value == key) it.copy(name = name, category = category ?: it.category) else it })

    protected fun create(
        draft: WorkflowDraft = draft(),
        scope: UUID? = project.id,
        actor: Actor = if (scope == null) admin else lead,
    ) = workflows.create(actor, scope, draft)

    protected fun save(
        workflow: Workflow,
        draft: WorkflowDraft,
        revision: Long = workflow.revision,
        actor: Actor = if (workflow.projectId == null) admin else lead,
    ) = workflows.save(actor, workflow.projectId, workflow.id, revision, draft)

    protected fun delete(workflow: Workflow) =
        workflows.delete(if (workflow.projectId == null) admin else lead, workflow.projectId, workflow.id)

    protected fun bind(
        typeId: UUID,
        definitionId: UUID,
        scope: UUID? = project.id,
    ) = workflows.bind(if (scope == null) admin else lead, scope, typeId, definitionId)

    protected fun effective(
        typeId: UUID,
        scope: UUID? = project.id,
    ) = workflows.bindings(scope, withUsage = true).single { it.typeId == typeId }

    /** Ticket, das wie nach dem Anlegen im Startstatus von [model] steht, oder in [status]. */
    protected fun ticketOn(
        model: WorkflowModel,
        type: UUID = epic,
        status: String = model.initial.value,
        rank: Int = 0,
        projectId: UUID = project.id,
        levelId: UUID = level(rank),
    ): UUID =
        data.workItem(projectId, type, levelId).also {
            data.workflowRow(it, model.status(StatusKey(status))!!.id, model.definitionVersionId)
        }

    protected fun count(table: String) = jdbc.sql("SELECT count(*) FROM $table").query(Long::class.java).single()
}
