package org.protrack.web

import org.protrack.identity.SessionsRevoked
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.session.FindByIndexNameSessionRepository
import org.springframework.session.Session
import org.springframework.stereotype.Component
import org.springframework.transaction.event.TransactionPhase
import org.springframework.transaction.event.TransactionalEventListener
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes

/**
 * Beendet nach dem Commit alle Sitzungen eines Kontos (Sperre, Passwortwechsel, Linkeinlösung), indem es die Zeilen
 * in `spring_session` löscht.
 *
 * Ausnahme ist die Sitzung der laufenden Anfrage, wenn sie demselben Konto gehört: Beim eigenen Passwortwechsel bleibt
 * der Aufrufer angemeldet und erhält danach eine neue Sitzungs-ID (`SessionController`). Das Ereignis kommt dort
 * synchron nach dem Commit, also noch vor `changeSessionId()`; die Sitzung trägt hier daher noch ihre alte ID, die auch
 * in der Datenbank steht. Sperrt sich ein Administrator selbst, beendet `ActiveAccountFilter` die verschonte Sitzung bei
 * der nächsten Anfrage.
 */
@Component
internal class SessionRevocationListener(
    private val sessions: FindByIndexNameSessionRepository<out Session>,
) {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: SessionsRevoked) {
        val principal = event.userId.toString()
        val keep = currentSessionId()?.takeIf { SecurityContextHolder.getContext().authentication?.name == principal }
        sessions
            .findByPrincipalName(principal)
            .keys
            .filter { it != keep }
            .forEach(sessions::deleteById)
    }

    private fun currentSessionId(): String? =
        (RequestContextHolder.getRequestAttributes() as? ServletRequestAttributes)
            ?.request
            ?.getSession(false)
            ?.id
}
