package org.protrack.project.internal

import org.protrack.identity.AccountSecured
import org.springframework.context.event.EventListener
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Component

/**
 * Widerruft alle Tokens eines Kontos endgültig, synchron in der Transaktion von `identity` (Spec S1-7 4.1). Das Konto ist dabei gesperrt,
 * also entsteht daneben kein weiterer Token; scheitert der Widerruf, bleibt auch das Konto, wie es war.
 */
@Component
internal class AccountSecuredListener(
    private val jdbc: JdbcClient,
) {
    @EventListener
    fun on(event: AccountSecured) {
        jdbc
            .sql("UPDATE access_token SET revoked_at = clock_timestamp() WHERE user_id = :userId AND revoked_at IS NULL")
            .param("userId", event.userId)
            .update()
    }
}
