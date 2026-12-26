package org.protrack.project.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.Described
import org.protrack.common.http.PlainId
import org.protrack.common.http.UnreadBody
import org.protrack.common.http.invalidRequest
import org.protrack.project.AccessToken
import org.protrack.project.AccessTokens
import org.protrack.project.CreatedToken
import org.protrack.project.CurrentActor
import org.protrack.project.ListedToken
import org.protrack.project.NewToken
import org.protrack.project.TokenScope
import org.springframework.http.CacheControl
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

/** Token in der API; [projectIds] ist null, wenn [allProjects] gilt. Ob er gilt, sagt [valid], nicht die Uhr des Aufrufers. */
data class AccessTokenResponse(
    val id: UUID,
    val name: String,
    val allProjects: Boolean,
    @Described("`null`, wenn `allProjects` gilt.")
    val projectIds: List<UUID>?,
    val actions: List<String>,
    val createdAt: Instant,
    val expiresAt: Instant,
    val revokedAt: Instant?,
    @Described(
        "Späteste Nutzung über alle Projekte, auf eine Minute genau; `null` ohne Nutzung. Die Liste der Projekte (`GET /projects`) und " +
            "Aufrufe ohne Projekt (`me`, `openapi.json`) zählen nicht.",
    )
    val lastUsedAt: Instant?,
    @Described("Weder abgelaufen noch widerrufen, gemessen mit der Uhr des Servers.")
    val valid: Boolean,
) {
    companion object {
        fun of(listed: ListedToken) = of(listed.token, listed.lastUsedAt, listed.isValid)

        /** Gerade angelegt: gültig und noch nie benutzt. */
        fun ofNew(token: AccessToken) = of(token, lastUsedAt = null, isValid = true)

        private fun of(
            t: AccessToken,
            lastUsedAt: Instant?,
            isValid: Boolean,
        ): AccessTokenResponse {
            val projectIds = (t.scope as? TokenScope.Only)?.projectIds?.sorted()
            return AccessTokenResponse(
                t.id,
                t.name,
                projectIds == null,
                projectIds,
                actionKeys(t.actions)!!,
                t.createdAt,
                t.expiresAt,
                t.revokedAt,
                lastUsedAt,
                isValid,
            )
        }
    }
}

/** Den Klartext [secret] gibt es nur in dieser Antwort. Keine `data class`: Spring protokolliert Antworten auf DEBUG mit [toString]. */
class CreatedTokenResponse(
    val token: AccessTokenResponse,
    @Described("Klartext, nur in dieser Antwort.")
    val secret: String,
) {
    override fun toString() = "CreatedTokenResponse(token=$token)"

    companion object {
        fun of(c: CreatedToken) = CreatedTokenResponse(AccessTokenResponse.ofNew(c.token), c.secret)
    }
}

/**
 * Eigene Tokens im Auftrag (Spec S1-7 4.1). Tokens erreichen diese Pfade nie. Auch ein Administrator sieht und widerruft hier nur seine
 * eigenen; für fremde gibt es [AdminAccessTokenController].
 */
@RestController
@RequestMapping("/api/v1/tokens", produces = [MediaType.APPLICATION_JSON_VALUE])
class AccessTokenController(
    private val tokens: AccessTokens,
    private val currentActor: CurrentActor,
) {
    /** Gültige zuerst, dann die jüngsten ungültigen; höchstens 100. */
    @ApiDoc("Eigene Tokens im Auftrag", description = "Gültige zuerst, dann die jüngsten ungültigen; höchstens 100.")
    @ApiErrors()
    @GetMapping
    fun list(): List<AccessTokenResponse> {
        val caller = currentActor.caller()
        return tokens.list(caller, caller.actor.principalId!!).map(AccessTokenResponse::of)
    }

    @ApiDoc(
        "Token im Auftrag anlegen",
        description = "Der Klartext `secret` steht nur in dieser Antwort. Zuschnitt und Ablauf ändern sich nie.",
        status = 201,
    )
    @ApiErrors(
        "token.nameInvalid",
        "token.validityInvalid",
        "token.projectsInvalid",
        "token.actionBlocked",
        "token.limitReached",
        "token.loginOutdated",
        "project.notFound",
    )
    @PostMapping
    fun create(
        @RequestBody body: UnreadBody<NewTokenBody>,
    ): ResponseEntity<CreatedTokenResponse> {
        val created = tokens.create(currentActor.caller(), newToken(body))
        return ResponseEntity
            .status(HttpStatus.CREATED)
            .cacheControl(CacheControl.noStore())
            .body(CreatedTokenResponse.of(created))
    }

    @ApiDoc("Eigenen Token widerrufen", description = "Sofort und endgültig.")
    @ApiErrors("token.notFound")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun revoke(
        @PathVariable id: PlainId,
    ) = tokens.revoke(currentActor.caller().copy(isAdmin = false), id.value)

    private fun newToken(unread: UnreadBody<NewTokenBody>): NewToken {
        val body = unread.read(NewTokenBody)
        val name = body[NewTokenBody.name]
        val isForAll = body[NewTokenBody.allProjects]
        val projectIds = body[NewTokenBody.projectIds]?.toSet()
        if (isForAll && projectIds != null) throw invalidRequest()
        val scope = if (isForAll) TokenScope.AllProjects else TokenScope.Only(projectIds.orEmpty())
        return NewToken(name, scope, body[NewTokenBody.actions].toSet(), body[NewTokenBody.validDays])
    }
}

/** Tokens jedes Kontos (Spec S1-7 4.1); den Zugriff nur für Administratoren regelt die Sicherheitskonfiguration im Modul `web`. */
@RestController
@RequestMapping("/api/v1/admin", produces = [MediaType.APPLICATION_JSON_VALUE])
class AdminAccessTokenController(
    private val tokens: AccessTokens,
    private val currentActor: CurrentActor,
) {
    @ApiDoc("Tokens eines Kontos")
    @ApiErrors("user.notFound")
    @GetMapping("/users/{id}/tokens")
    fun list(
        @PathVariable id: PlainId,
    ): List<AccessTokenResponse> = tokens.list(currentActor.caller(), id.value).map(AccessTokenResponse::of)

    @ApiDoc("Token eines beliebigen Kontos widerrufen")
    @ApiErrors("token.notFound")
    @DeleteMapping("/tokens/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun revoke(
        @PathVariable id: PlainId,
    ) = tokens.revoke(currentActor.caller(), id.value)
}
