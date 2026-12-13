package org.protrack.perf.data

import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowRuntime
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.ExecutorCompletionService
import java.util.concurrent.Executors
import javax.sql.DataSource

/**
 * Ruft je offenem Ticket WorkflowRuntime.start, in Stapeln von 500 je Transaktion auf 4 Threads (plan, task 16). Every open
 * ticket starts in the initial status `open` of its model; the drawn status of the item is not used. The writer never touches
 * act_* or flw_* itself. The first failing batch ends the run with its exception.
 */
class RuntimeOpenWorkflowWriter(
    private val runtime: WorkflowRuntime,
    private val models: RegisteredPerfModels,
    private val tx: TransactionTemplate,
) : OpenWorkflowWriter {
    override fun write(
        items: Sequence<OpenWorkflowItem>,
        dataSource: DataSource,
    ) {
        val pool = Executors.newFixedThreadPool(THREADS) { r -> Thread(r, "perf-open-workflow").apply { isDaemon = true } }
        try {
            val done = ExecutorCompletionService<Unit>(pool)
            var inFlight = 0
            for (batch in items.chunked(BATCH)) {
                // At most two batches per thread wait or run, so the sequence is never held in memory.
                if (inFlight == 2 * THREADS) {
                    done.take().get()
                    inFlight--
                }
                val resolved = batch.map { it.workItemId to modelOf(it.definitionKey) }
                done.submit {
                    tx.executeWithoutResult { resolved.forEach { (id, model) -> runtime.start(id, model) } }
                }
                inFlight++
            }
            repeat(inFlight) { done.take().get() }
        } catch (e: java.util.concurrent.ExecutionException) {
            throw IllegalStateException("starting the workflows of the open work items failed", e.cause)
        } finally {
            pool.shutdownNow()
        }
    }

    /** start leaves every open ticket in the initial status of its model, not in the drawn status. */
    override fun storedStatusKey(item: OpenWorkflowItem): String = modelOf(item.definitionKey).initial.value

    private fun modelOf(definitionKey: String): WorkflowModel =
        if (definitionKey == PerfWorkflowCatalog.SIMPLE_KEY) {
            models.simple()
        } else {
            models.migration(definitionKey.removePrefix("perf_mig_").toInt(), 1)
        }

    private companion object {
        const val BATCH = 500
        const val THREADS = 4
    }
}
