package org.protrack.identity

import java.util.UUID

/**
 * Ereignis: Das Konto [userId] wurde gesperrt oder sein Passwort über einen Link neu gesetzt; alles, was in seinem Auftrag weiterhandeln
 * könnte, muss enden (Spec S1-7 4.1). `identity` veröffentlicht es synchron in derselben Transaktion und hält dabei die Kontozeile
 * gesperrt. Scheitert ein Zuhörer, rollt alles gemeinsam zurück. Der eigene Passwortwechsel meldet es nicht, dafür [SessionsRevoked].
 */
data class AccountSecured(
    val userId: UUID,
)
