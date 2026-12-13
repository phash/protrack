package org.protrack.agile.internal

import org.protrack.workflow.StatusProjected
import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component
import org.springframework.transaction.support.TransactionSynchronizationManager

/**
 * Führt die Kopie `work_item_agile.status_key` synchron in der Transaktion des Statuswechsels nach (ADR 0008).
 * Ändert `revision` nicht: `status_key` ist abgeleitet, `rerank` soll nicht an fremden Statuswechseln scheitern.
 * Ein Ticket ohne Agile-Zeile ist kein Fehler (0 Treffer).
 */
@Component
class AgileStatusKeyListener(
    private val jdbc: JdbcClient,
) {
    @EventListener
    fun on(event: StatusProjected) {
        check(TransactionSynchronizationManager.isActualTransactionActive()) {
            "AgileStatusKeyListener requires an active transaction"
        }
        jdbc
            .sql(
                """
                UPDATE work_item_agile SET status_key = :key
                WHERE work_item_id = :id AND status_key IS DISTINCT FROM :key
                """.trimIndent(),
            ).param("key", event.statusKey.value)
            .param("id", event.workItemId)
            .update()
    }
}
