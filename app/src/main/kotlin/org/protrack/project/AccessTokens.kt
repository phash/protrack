package org.protrack.project

import org.protrack.common.Actor
import java.security.Principal
import java.time.Instant
import java.util.UUID

/**
 * Projekte, in denen ein Token wirken kann; „alle“ ist immer eine eigene Angabe. Beim Anlegen ist eine leere Liste ein Fehler
 * (`token.projectsInvalid`). In einem gespeicherten Token kommt sie vor, wenn alle seine Projekte gelöscht sind; er wirkt dann nirgends.
 */
sealed interface TokenScope {
    /** Alle Projekte, in denen der Mensch Rechte hat, ausgewertet bei jedem Aufruf. */
    data object AllProjects : TokenScope

    data class Only(
        val projectIds: Set<UUID>,
    ) : TokenScope
}

/** Daten zum Anlegen (Spec S1-7 4.1). „Ansehen“ ist immer dabei, auch wenn [actions] es nicht nennt. */
data class NewToken(
    val name: String,
    val scope: TokenScope,
    val actions: Set<PermissionAction> = setOf(PermissionAction.VIEW),
    val validDays: Int = 30,
)

/** Token im Auftrag von [userId]; Zuschnitt und Ablauf ändern sich nie. [revokedAt] gesetzt heißt: endgültig widerrufen. */
data class AccessToken(
    val id: UUID,
    val userId: UUID,
    val name: String,
    val scope: TokenScope,
    val actions: Set<PermissionAction>,
    val createdAt: Instant,
    val expiresAt: Instant,
    val revokedAt: Instant?,
)

/**
 * Token in der Liste seines Kontos. [lastUsedAt] ist die späteste Nutzung über alle Projekte (siehe [AccessTokens.recordUse]), auch solche, die
 * der Mensch nicht mehr sieht. [isValid] heißt weder abgelaufen noch widerrufen, gemessen mit der Uhr der Datenbank. Beides fehlt in
 * [AccessToken]: Die Aufrufe eines Agenten sollen nicht warten, wenn jemand die Tabelle der Nutzung sperrt.
 */
data class ListedToken(
    val token: AccessToken,
    val lastUsedAt: Instant?,
    val isValid: Boolean,
)

/** Der Klartext [secret] existiert nur hier; gespeichert wird sein SHA-256-Hash. Absichtlich keine `data class`: [toString] nennt ihn nie. */
class CreatedToken(
    val token: AccessToken,
    val secret: String,
) {
    override fun toString() = "CreatedToken(token=$token)"
}

/**
 * Ergebnis einer gelungenen Prüfung: der Token und der Mensch, in dessen Auftrag er handelt. Zugleich Prinzipal der Anfrage; sein Name ist
 * absichtlich keine Konto-ID, damit `CurrentAccount` ihn nie für den Menschen hält.
 */
data class TokenPrincipal(
    val tokenId: UUID,
    val userId: UUID,
) : Principal {
    override fun getName() = "token:$tokenId"
}

/** Was [AccessTokens.create] höchstens annimmt; die Beschreibung der Schnittstelle nennt dieselben Werte. */
object TokenLimits {
    /** Zeichen im Namen. */
    const val NAME = 80
    const val DAYS = 90
    const val PROJECTS = 100
}

/** Token, der im Projekt gewirkt hat. */
data class UsedToken(
    val tokenId: UUID,
    val name: String,
    val userId: UUID,
    val createdAt: Instant,
    val lastUsedAt: Instant,
    val isBlocked: Boolean,
    val isValid: Boolean,
)

/**
 * Tokens im Auftrag eines Menschen (Spec S1-7 4.1, 4.2). Tokens verwaltet nur ein Mensch: Agenten und das System bekommen überall, wo ein
 * Handelnder steht, `auth.forbidden` 403. Was ein Token darf, entscheiden [ProjectAccess] und `query.AccessPredicate`.
 */
interface AccessTokens {
    /**
     * Legt einen Token für den Handelnden selbst an; für andere geht das nie. `token.nameInvalid` 400 (1 bis 80 Zeichen),
     * `token.validityInvalid` 400 (1 bis 90 Tage), `token.projectsInvalid` 400 (1 bis 100 Projekte), `token.actionBlocked` 400 (harte
     * Sperre), `project.notFound` 404 (er sieht ein Projekt nicht), `token.limitReached` 409 (höchstens 50 gültige). `auth.required` 401,
     * wenn das Konto nicht `ACTIVE` ist oder sich seine Anmeldedaten seit der Anmeldung geändert haben ([CurrentActor.Caller.credentialVersion]).
     * Kennt die Sitzung deren Stand nicht, weil sie älter ist als er, `token.loginOutdated` 409: Eine neue Anmeldung hilft.
     */
    fun create(
        caller: CurrentActor.Caller,
        token: NewToken,
    ): CreatedToken

    /**
     * Alle gültigen Tokens des Kontos, dann die jüngsten nicht mehr gültigen, zusammen höchstens 100. Für ein fremdes Konto nur mit
     * Admin-Kennzeichen, sonst wie für ein unbekanntes `user.notFound` 404.
     */
    fun list(
        caller: CurrentActor.Caller,
        userId: UUID,
    ): List<ListedToken>

    /**
     * Widerruft sofort und endgültig; ein schon widerrufener bleibt, wie er ist. Ein fremder Token ist ohne Admin-Kennzeichen
     * `token.notFound` 404 wie ein unbekannter.
     */
    fun revoke(
        caller: CurrentActor.Caller,
        id: UUID,
    )

    /** Prüft den Klartext eines Tokens. Unbekannt, falsch geformt, abgelaufen, widerrufen, Konto nicht `ACTIVE`: immer null. */
    fun authenticate(secret: String): TokenPrincipal?

    /** Der Token, mit dem [actor] gerade handelt. Gilt er nicht mehr oder handelt kein Agent, [TokenInvalidException]. */
    fun current(actor: Actor): AccessToken

    /** Namen dieser Tokens, auch der widerrufenen; unbekannte fehlen. Wer den Eintrag sieht, der sie nennt, darf sie wissen. */
    fun names(ids: Set<UUID>): Map<UUID, String>

    /**
     * Hält fest, dass der Token von [actor] in diesen Projekten gewirkt hat, je Projekt höchstens einmal je Minute. Der Aufrufer ruft es nach
     * der Anfrage auf, außerhalb jeder Transaktion. Ergebnis sind die Projekte, die jemand zu lange gesperrt hielt (etwa ein Schemawechsel);
     * dort fehlt die Nutzung, bis der nächste Aufruf sie nachholt. Ein Fehler heißt, dass sie überall fehlt.
     */
    fun recordUse(
        actor: Actor,
        projectIds: Set<UUID>,
    ): Set<UUID>

    /**
     * Tokens, die im Projekt gewirkt haben: gültige zuerst, dann beendete, in beiden Gruppen gesperrte zuerst, dann nach letzter
     * Nutzung; höchstens 100. Projektrechte prüft sie nicht; das macht der Aufrufer (`ProjectGuard`), wie bei [block].
     */
    fun usedIn(projectId: UUID): List<UsedToken>

    /**
     * Sperrt den Token für dieses Projekt; idempotent. Ob der Handelnde das Projekt verwaltet, prüft der Aufrufer (`ProjectGuard`), wie bei
     * [Projects.setAgentLimit]. Ein Token, der hier nie gewirkt hat, ist `token.notFound` 404 wie ein unbekannter.
     */
    fun block(
        actor: Actor,
        projectId: UUID,
        tokenId: UUID,
    )

    /** Hebt [block] auf; idempotent, sonst gleiche Regeln. */
    fun unblock(
        actor: Actor,
        projectId: UUID,
        tokenId: UUID,
    )
}
