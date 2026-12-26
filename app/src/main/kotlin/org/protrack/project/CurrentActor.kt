package org.protrack.project

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.identity.CurrentAccount
import org.springframework.stereotype.Component

/**
 * Der Handelnde der laufenden Anfrage (Spec S1-7 4.2, 4.3). Nur hier wird aus der Anmeldung ein [Actor]; wer ihn anderswo aus einer
 * Konto-ID baute, gäbe einem Token die Rechte seines Menschen (`ActorRuleTest`).
 */
@Component
class CurrentActor(
    private val currentAccount: CurrentAccount,
) {
    /**
     * [isAdmin] ist das Admin-Kennzeichen, frisch aus der Datenbank; es zählt nur, wenn der Mensch selbst handelt. [credentialVersion] ist der
     * Stand der Anmeldedaten, mit denen die Sitzung entstand (`identity.Credentials.version`); ohne ihn entsteht kein Token.
     */
    data class Caller(
        val actor: Actor,
        val isAdmin: Boolean,
        val credentialVersion: Long? = null,
    ) {
        init {
            require(!isAdmin || actor.kind == ActorKind.HUMAN) { "The admin flag counts for humans only" }
        }
    }

    /** Fehlt die Anmeldung, das Konto oder ist es nicht `ACTIVE`: `auth.required` (401). */
    fun require(): Actor = caller().actor

    /** Wie [require], für die Wege, auf denen auch das Admin-Kennzeichen zählt. Mit einem Token handelt immer der Agent, nie sein Mensch. */
    fun caller(): Caller {
        val token = currentAccount.principal() as? TokenPrincipal
        if (token != null) return Caller(Actor.agent(token.userId, token.tokenId), isAdmin = false)
        return currentAccount.require().let { Caller(Actor.human(it.id), it.isAdmin, currentAccount.credentialVersion()) }
    }
}
