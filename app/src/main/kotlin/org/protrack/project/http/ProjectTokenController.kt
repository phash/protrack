package org.protrack.project.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.Described
import org.protrack.common.http.PlainId
import org.protrack.identity.Accounts
import org.protrack.project.AccessTokens
import org.protrack.project.CurrentActor
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

data class TokenUserResponse(
    val id: UUID,
    val displayName: String,
)

/**
 * Token, der im Projekt gewirkt hat, mit dem Menschen, in dessen Auftrag er handelt. Wann er abläuft und warum er nicht mehr gilt, geht den
 * Verwalter des Projekts nichts an.
 */
data class UsedTokenResponse(
    val id: UUID,
    val name: String,
    val user: TokenUserResponse,
    val createdAt: Instant,
    val lastUsedAt: Instant,
    val isBlocked: Boolean,
    @Described("Weder abgelaufen noch widerrufen, gemessen mit der Uhr des Servers.")
    val valid: Boolean,
)

/**
 * Tokens, die im Projekt gewirkt haben (Spec S1-7 4.2): ansehen, für dieses Projekt sperren und freigeben. Alles braucht „verwalten“ oder das
 * Admin-Kennzeichen; das prüft [ProjectGuard], nicht der Dienst.
 */
@RestController
@RequestMapping("/api/v1/projects/{key}/tokens", produces = [MediaType.APPLICATION_JSON_VALUE])
class ProjectTokenController(
    private val tokens: AccessTokens,
    private val accounts: Accounts,
    private val guard: ProjectGuard,
    private val currentActor: CurrentActor,
) {
    /** Gültige zuerst, dann beendete; in beiden Gruppen gesperrte zuerst, dann nach letzter Nutzung. Höchstens 100. */
    @ApiDoc(
        "Tokens, die im Projekt gewirkt haben",
        description = "Gültige zuerst, dann beendete; in beiden Gruppen gesperrte zuerst, dann nach letzter Nutzung. Höchstens 100.",
    )
    @ApiErrors("auth.forbidden")
    @GetMapping
    fun list(
        @PathVariable key: String,
    ): List<UsedTokenResponse> {
        val used = tokens.usedIn(guard.administrable(key).id)
        // Konten werden nie gelöscht, jeder Token hat eines.
        val names = accounts.displayNames(used.map { it.userId }.toSet())
        return used.map {
            val user = TokenUserResponse(it.userId, names.getValue(it.userId))
            UsedTokenResponse(it.tokenId, it.name, user, it.createdAt, it.lastUsedAt, it.isBlocked, it.isValid)
        }
    }

    @ApiDoc("Token für dieses Projekt sperren")
    @ApiErrors("auth.forbidden", "token.notFound")
    @PutMapping("/{id}/block")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun block(
        @PathVariable key: String,
        @PathVariable id: PlainId,
    ) = tokens.block(currentActor.require(), guard.administrable(key).id, id.value)

    @ApiDoc("Token für dieses Projekt freigeben")
    @ApiErrors("auth.forbidden", "token.notFound")
    @DeleteMapping("/{id}/block")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun unblock(
        @PathVariable key: String,
        @PathVariable id: PlainId,
    ) = tokens.unblock(currentActor.require(), guard.administrable(key).id, id.value)
}
