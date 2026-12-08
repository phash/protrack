package org.protrack.perf.load

import org.protrack.common.RevisionConflictException
import org.protrack.workflow.TransitionDef
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.TransitionNotAllowedException
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowRuntime
import org.protrack.workflow.expression.ConditionContext
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * The two workflow operations of the comparison measurement (plan, task 16). Only runtime.fire and runtime.start are timed;
 * reading the state, drawing the transition and creating the work item happen in [Operation.prepare].
 */
class WorkflowOperations(
    private val runtime: WorkflowRuntime,
    private val model: WorkflowModel,
    private val kernel: KernelOperations,
    private val workload: Workload,
) {
    /** "workflow.transition", "workflow.start". */
    fun all(): List<Operation> = listOf(Transition(), Start())

    /**
     * Draws an open work item of the user's project and one transition from its current status; `finish` is taken in only one
     * of 25 cases in which it is offered. A work item that has reached an end status offers no transition; then another one is
     * drawn. A revision conflict and NOT_FROM_CURRENT_STATUS (two users on the same ticket) count as a sample, not as an error.
     */
    private inner class Transition : Operation {
        override val name = "workflow.transition"
        private val pending = ConcurrentHashMap<Int, Triple<UUID, TransitionKey, Long>>()

        override fun prepare(user: VirtualUser) {
            repeat(MAX_DRAWS) {
                val id = workload.randomItem(user)
                val state = checkNotNull(runtime.state(id)) { "work item $id has no workflow state" }
                val offered = model.transitionsFrom(state.status.key)
                if (offered.isNotEmpty()) {
                    pending[user.index] = Triple(id, pick(offered, user).key, state.revision)
                    return
                }
            }
            throw IllegalStateException("no open work item with a transition found after $MAX_DRAWS draws")
        }

        private fun pick(
            offered: List<TransitionDef>,
            user: VirtualUser,
        ): TransitionDef {
            val others = offered.filter { it.key != FINISH }
            if (others.size == offered.size) return offered[user.random.nextInt(offered.size)]
            if (others.isEmpty() || user.random.nextInt(FINISH_ONE_IN) == 0) return offered.first { it.key == FINISH }
            return others[user.random.nextInt(others.size)]
        }

        override fun run(user: VirtualUser) {
            val (id, key, revision) = checkNotNull(pending.remove(user.index)) { "transition ran without prepare" }
            try {
                runtime.fire(id, key, revision, NoConditionContext())
            } catch (_: RevisionConflictException) {
                // another user changed the ticket first: a sample, not an error
            } catch (e: TransitionNotAllowedException) {
                if (e.reason != TransitionNotAllowedException.Reason.NOT_FROM_CURRENT_STATUS) throw e
            }
        }
    }

    /** Creates a work item without workflow row outside the timed part; timed is runtime.start(id, model). */
    private inner class Start : Operation {
        override val name = "workflow.start"
        private val pending = ConcurrentHashMap<Int, UUID>()

        override fun prepare(user: VirtualUser) {
            pending[user.index] = kernel.create(user, withWorkflowRow = false)
        }

        override fun run(user: VirtualUser) {
            val id = checkNotNull(pending.remove(user.index)) { "start ran without prepare" }
            runtime.start(id, model)
        }
    }

    private companion object {
        val FINISH = TransitionKey("finish")
        const val FINISH_ONE_IN = 25
        const val MAX_DRAWS = 20
    }
}

/** Conditions see no field and no role; the perf models have no conditions. */
class NoConditionContext : ConditionContext {
    override fun field(name: String): Any? = null

    override fun hasRole(roleKey: String): Boolean = false

    override val now: Instant = Instant.now()
    override val zone: ZoneId = ZoneOffset.UTC
}
