package org.protrack.project.http

import org.protrack.common.http.JsonBody
import org.protrack.common.http.PlainId
import org.protrack.common.http.invalidRequest
import org.protrack.project.AccessToken
import org.protrack.project.AccessTokens
import org.protrack.project.CreatedToken
import org.protrack.project.CurrentActor
import org.protrack.project.NewToken
import org.protrack.project.PermissionAction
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
import tools.jackson.databind.JsonNode
import java.time.Instant
import java.util.UUID

/** Token in der API; [projectIds] ist null, wenn [allProjects] gilt. Gültig ist er bis [expiresAt], solange [revokedAt] null ist. */
data class AccessTokenResponse(
    val id: UUID,
    val name: String,
    val allProjects: Boolean,
    val projectIds: List<UUID>?,
    val actions: List<String>,
    val createdAt: Instant,
    val expiresAt: Instant,
    val revokedAt: Instant?,
) {
    companion object {
        fun of(t: AccessToken): AccessTokenResponse {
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
            )
        }
    }
}

/** Den Klartext [secret] gibt es nur in dieser Antwort. Keine `data class`: Spring protokolliert Antworten auf DEBUG mit [toString]. */
class CreatedTokenResponse(
    val token: AccessTokenResponse,
    val secret: String,
) {
    override fun toString() = "CreatedTokenResponse(token=$token)"

    companion object {
        fun of(c: CreatedToken) = CreatedTokenResponse(AccessTokenResponse.of(c.token), c.secret)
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
    @GetMapping
    fun list(): List<AccessTokenResponse> {
        val caller = currentActor.caller()
        return tokens.list(caller, caller.actor.principalId!!).map(AccessTokenResponse::of)
    }

    /**
     * Felder: `name`; entweder `allProjects: true` oder `projectIds`; `actions` (Vorgabe nur „ansehen“, das immer dabei ist); `validDays`
     * (Vorgabe 30).
     */
    @PostMapping
    fun create(
        @RequestBody node: JsonNode,
    ): ResponseEntity<CreatedTokenResponse> {
        val created = tokens.create(currentActor.caller(), newToken(node))
        return ResponseEntity
            .status(HttpStatus.CREATED)
            .cacheControl(CacheControl.noStore())
            .body(CreatedTokenResponse.of(created))
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun revoke(
        @PathVariable id: PlainId,
    ) = tokens.revoke(currentActor.caller().copy(isAdmin = false), id.value)

    private fun newToken(node: JsonNode): NewToken {
        val body = JsonBody(node, setOf("name", "allProjects", "projectIds", "actions", "validDays"))
        val name = body.text("name")
        val isForAll = body.json("allProjects") != null && body.boolean("allProjects")
        val projectIds = body.json("projectIds")?.let { body.uuids("projectIds").toSet() }
        if (isForAll && projectIds != null) throw invalidRequest()
        val scope = if (isForAll) TokenScope.AllProjects else TokenScope.Only(projectIds.orEmpty())
        val actions = body.json("actions")?.let { actions(body.texts("actions")) } ?: setOf(PermissionAction.VIEW)
        return NewToken(name, scope, actions, body.optionalInt("validDays") ?: DEFAULT_DAYS)
    }

    private companion object {
        const val DEFAULT_DAYS = 30
    }
}

/** Tokens jedes Kontos (Spec S1-7 4.1); den Zugriff nur für Administratoren regelt die Sicherheitskonfiguration im Modul `web`. */
@RestController
@RequestMapping("/api/v1/admin", produces = [MediaType.APPLICATION_JSON_VALUE])
class AdminAccessTokenController(
    private val tokens: AccessTokens,
    private val currentActor: CurrentActor,
) {
    @GetMapping("/users/{id}/tokens")
    fun list(
        @PathVariable id: PlainId,
    ): List<AccessTokenResponse> = tokens.list(currentActor.caller(), id.value).map(AccessTokenResponse::of)

    @DeleteMapping("/tokens/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun revoke(
        @PathVariable id: PlainId,
    ) = tokens.revoke(currentActor.caller(), id.value)
}
