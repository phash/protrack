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
 * Einzige Ausnahme ist der eigene Passwortwechsel ([SessionsRevoked.keepCurrentSession]): Die Sitzung der laufenden
 * Anfrage bleibt, wenn sie demselben Konto gehört, und `SessionController` gibt ihr danach eine neue ID. Das Ereignis
 * kommt dort synchron nach dem Commit, also noch vor `changeSessionId()`; die Sitzung trägt hier daher noch ihre alte
 * ID, die auch in der Datenbank steht. Sperre und Linkeinlösung löschen jede Sitzung des Kontos, auch die laufende.
 */
@Component
internal class SessionRevocationListener(
    private val sessions: FindByIndexNameSessionRepository<out Session>,
) {
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    fun on(event: SessionsRevoked) {
        val principal = event.userId.toString()
        val keep =
            if (event.keepCurrentSession) {
                currentSessionId()?.takeIf { SecurityContextHolder.getContext().authentication?.name == principal }
            } else {
                null
            }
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
