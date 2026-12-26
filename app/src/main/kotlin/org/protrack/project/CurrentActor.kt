package org.protrack.project

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.identity.CurrentAccount
import org.springframework.stereotype.Component
import org.springframework.web.context.request.RequestAttributes.SCOPE_REQUEST
import org.springframework.web.context.request.RequestContextHolder
import java.util.UUID

/** Dieser Agent wirkte in diesen Projekten; steht nach [CurrentActor.entered] unter [ATTRIBUTE] an der Anfrage. */
data class TokenUse(
    val actor: Actor,
    val projectIds: Set<UUID>,
) {
    companion object {
        val ATTRIBUTE: String = TokenUse::class.java.name
    }
}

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

    /**
     * Der Handelnde darf im Projekt „ansehen“; jeder Weg in ein Projekt ruft es nach dieser Prüfung auf. Für einen Agenten zählt das als
     * Nutzung, gleich wie die Anfrage endet: Sonst könnte er schreiben, ohne dass das Projekt ihn kennt und sperren kann (Spec S1-7 4.9).
     */
    fun entered(
        actor: Actor,
        projectId: UUID,
    ) = entered(actor, setOf(projectId))

    /**
     * Wie oben, für einen Weg über alle Projekte: [projectIds] sind alle, die der Handelnde dabei lesen darf, auch wenn er dort nichts findet.
     * Schon eine Zahl verrät Inhalte. Der Aufruf steht vor dem Lesen der Inhalte, damit auch ein Fehler danach zählt.
     */
    fun entered(
        actor: Actor,
        projectIds: Set<UUID>,
    ) {
        if (actor.kind != ActorKind.AGENT || projectIds.isEmpty()) return
        // Ohne Anfrage am Thread ein Fehler: Sonst fehlte die Nutzung, ohne dass es jemand merkt.
        RequestContextHolder.currentRequestAttributes().setAttribute(TokenUse.ATTRIBUTE, TokenUse(actor, projectIds), SCOPE_REQUEST)
    }

    /** Wie [require], für die Wege, auf denen auch das Admin-Kennzeichen zählt. Mit einem Token handelt immer der Agent, nie sein Mensch. */
    fun caller(): Caller {
        val token = currentAccount.principal() as? TokenPrincipal
        if (token != null) return Caller(Actor.agent(token.userId, token.tokenId), isAdmin = false)
        return currentAccount.require().let { Caller(Actor.human(it.id), it.isAdmin, currentAccount.credentialVersion()) }
    }
}
