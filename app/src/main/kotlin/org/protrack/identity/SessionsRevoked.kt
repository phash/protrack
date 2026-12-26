package org.protrack.identity

import java.util.UUID

/**
 * Ereignis: alle Sitzungen des Kontos [userId] müssen enden (Sperre, Passwortwechsel, Linkeinlösung).
 *
 * [keepCurrentSession] setzt nur der eigene Passwortwechsel ([Accounts.changePassword]): Dann bleibt die Sitzung der
 * laufenden Anfrage erhalten, sofern sie diesem Konto gehört, und der Aufrufer ersetzt sie danach durch eine neue. Alle anderen
 * Wege beenden jede Sitzung des Kontos, auch die der laufenden Anfrage.
 */
data class SessionsRevoked(
    val userId: UUID,
    val keepCurrentSession: Boolean = false,
)
