package org.protrack.common

import java.util.UUID

/** Art des Handelnden; [key] ist der Wert in den Spalten `actor_kind`. */
enum class ActorKind(
    val key: String,
) {
    HUMAN("human"),
    AGENT("agent"),
    SYSTEM("system"),
}

/**
 * Handelnder eines Aufrufs (Spec S1-2a 7.1). [principalId] ist der Auftraggeber: bei [ActorKind.HUMAN] der Mensch selbst, bei
 * [ActorKind.AGENT] der Benutzer, in dessen Auftrag der Agent mit [tokenId] handelt. Nur die Fabriken erzeugen einen
 * Handelnden; andere Kombinationen gibt es nicht (gleiche Regel wie die CHECKs auf `actor_kind`).
 */
class Actor private constructor(
    val kind: ActorKind,
    val principalId: UUID?,
    val tokenId: UUID?,
) {
    companion object {
        /** Das System selbst; ohne Auftraggeber hat es keine Rechte an Tickets. */
        val SYSTEM = Actor(ActorKind.SYSTEM, null, null)

        fun human(principalId: UUID) = Actor(ActorKind.HUMAN, principalId, null)

        fun agent(
            principalId: UUID,
            tokenId: UUID,
        ) = Actor(ActorKind.AGENT, principalId, tokenId)
    }
}
