package org.protrack.workflow

import org.junit.jupiter.api.BeforeEach
import org.protrack.common.Actor
import org.protrack.workitem.NewWorkItem
import org.protrack.workitem.WorkItem
import org.protrack.workitem.WorkItemException
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/** Tickets über den Dienst; `lead`, `deputy`, `editor` und `member` dürfen den Status ändern, `guest` nur ansehen. */
abstract class TicketWorkflowTestBase : WorkflowsTestBase() {
    @Autowired protected lateinit var tickets: TicketWorkflow

    protected val projectNotFound = "project.notFound" to 404
    protected val itemNotFound = "workItem.notFound" to 404
    protected val forbidden = "auth.forbidden" to 403
    protected val stale = "workflow.stateConflict" to 412

    @BeforeEach
    fun transitionRights() {
        jdbc
            .sql(
                "INSERT INTO permission_scheme_grant (scheme_id, role_id, action) SELECT s.id, r.id, 'transition' " +
                    "FROM permission_scheme s, role r WHERE s.key = 'std' AND r.key IN ('lead', 'deputy', 'editor', 'member')",
            ).update()
    }

    /** Schlüssel und Status eines Fehlers aus workflow oder workitem, null ohne Fehler. */
    protected fun refusal(block: () -> Unit): Pair<String, Int>? =
        try {
            block()
            null
        } catch (e: WorkflowException) {
            e.key to e.status
        } catch (e: WorkItemException) {
            e.key to e.status
        }

    protected fun newTicket(
        type: UUID = epic,
        new: NewWorkItem = NewWorkItem(type, "T"),
    ): WorkItem = items.create(lead, project.id, new)

    protected fun state(
        item: WorkItem,
        actor: Actor = lead,
    ) = tickets.state(actor, project.id, item.number)

    protected fun fire(
        item: WorkItem,
        transition: String,
        revision: Long = state(item).revision,
        actor: Actor = lead,
    ) = tickets.fire(actor, project.id, item.number, revision, TransitionKey(transition))

    protected fun reopen(
        item: WorkItem,
        target: String? = null,
        revision: Long = state(item).revision,
        actor: Actor = lead,
    ) = tickets.reopen(actor, project.id, item.number, revision, target?.let(::StatusKey))

    protected val TicketState.key get() = status.key.value

    protected fun TicketState.available() = transitions.filter { it.available }.map { it.key.value }

    /** Einträge `status` als Paare alter und neuer Name, in der Reihenfolge der Wechsel. */
    protected fun moves(item: WorkItem) =
        items
            .activity(lead, project.id, item.number, null, 100)
            .filter { it.field == "status" }
            .reversed()
            .map { (it.oldValue as Map<*, *>)["name"] to (it.newValue as Map<*, *>)["name"] }

    protected fun lastOpen(item: WorkItem): String? =
        jdbc
            .sql(
                "SELECT s.key FROM work_item_workflow w JOIN workflow_status s ON s.id = w.last_open_status_id WHERE w.work_item_id = :id",
            ).param("id", item.id)
            .query(String::class.java)
            .optional()
            .orElse(null)

    /** open → doing, ein Übergang `t0`, `t1`, … je Bedingung, dazu `finish` nach done. */
    protected fun guarded(
        vararg conditions: String,
        key: String = "guarded",
    ) = WorkflowDraft(
        key,
        "Bedingungen",
        StatusKey("open"),
        listOf(status("open"), status("doing", StatusCategory.IN_PROGRESS), status("done", StatusCategory.DONE)),
        listOf(step("plain", "open", "doing"), step("finish", "doing", "done")) +
            conditions.mapIndexed { i, condition -> step("t$i", "open", "doing", condition) },
    )

    /** Bedingungen aus [guarded], die am Ticket gerade gelten. */
    protected fun met(
        item: WorkItem,
        vararg conditions: String,
        actor: Actor = lead,
    ) = state(item, actor).available().filter { it.startsWith("t") }.map { conditions[it.drop(1).toInt()] }
}
