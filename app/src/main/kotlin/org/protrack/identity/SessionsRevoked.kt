package org.protrack.identity

import java.util.UUID

/** Ereignis: alle Sitzungen des Kontos [userId] müssen enden (Sperre, Passwortwechsel, Linkeinlösung). */
data class SessionsRevoked(
    val userId: UUID,
)
