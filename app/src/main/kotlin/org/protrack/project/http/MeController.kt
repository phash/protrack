package org.protrack.project.http

import org.protrack.common.ActorKind
import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.Described
import org.protrack.common.http.TokenAccess
import org.protrack.identity.Accounts
import org.protrack.project.AccessToken
import org.protrack.project.AccessTokens
import org.protrack.project.CurrentActor
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.ProjectActions
import org.protrack.project.TokenScope
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.time.Instant
import java.util.UUID

/**
 * Wer gerade handelt und was er darf. [actorKind] ist `human` oder `agent`; [user] ist bei einem Agenten der Mensch, in dessen Auftrag er
 * handelt, [token] nur bei ihm gesetzt.
 */
data class MeResponse(
    @Described("Bei einem Token der Mensch, in dessen Auftrag er handelt.")
    val user: User,
    @Described("`human` oder `agent`.")
    val actorKind: String,
    @Described("Nur bei Aufrufen mit Token.")
    val token: Token?,
    val projects: List<InProject>,
) {
    data class User(
        val id: UUID,
        val login: String,
        val displayName: String,
    )

    /**
     * Zuschnitt des Tokens. Bei [allProjects] false stehen seine Projekte nur in [MeResponse.projects], und dort nur, soweit der Mensch sie
     * sieht. [actions] sind die des Tokens; was davon in einem Projekt wirkt, steht dort.
     */
    data class Token(
        val id: UUID,
        val name: String,
        val expiresAt: Instant,
        val allProjects: Boolean,
        val actions: List<String>,
    )

    /**
     * [actions] gelten an mindestens einer Stufe des Projekts, nicht an jedem Ticket. Leer heißt: Der Mensch sieht das Projekt, aber
     * die Agentengrenze oder eine Sperre lässt dem Token dort nichts.
     */
    data class InProject(
        val id: UUID,
        val key: String,
        val name: String,
        @Described("Was an mindestens einer Stufe des Projekts erlaubt ist, nicht an jedem Ticket.")
        val actions: List<String>,
    )

    companion object {
        fun token(t: AccessToken) = Token(t.id, t.name, t.expiresAt, t.scope == TokenScope.AllProjects, keys(t.actions))

        fun project(p: ProjectActions) = InProject(p.project.id, p.project.key, p.project.name, keys(p.actions))

        private fun keys(actions: Set<PermissionAction>) = actions.sorted().map { it.key }
    }
}

/** Auskunft über den Handelnden selbst (Spec S1-7 4.4), für Menschen und Tokens. Das Admin-Kennzeichen erweitert die Liste nicht. */
@RestController
@RequestMapping("/api/v1/me", produces = [MediaType.APPLICATION_JSON_VALUE])
class MeController(
    private val currentActor: CurrentActor,
    private val accounts: Accounts,
    private val tokens: AccessTokens,
    private val access: ProjectAccess,
) {
    @ApiDoc(
        "Wer gerade handelt und was er wo darf",
        description = "Einem Token nennt die Liste nur Projekte seines Zuschnitts, die sein Mensch sieht.",
    )
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping
    fun me(): MeResponse {
        val actor = currentActor.require()
        // Konten werden nie gelöscht.
        val account = accounts.find(actor.principalId!!)!!
        val token = if (actor.kind == ActorKind.AGENT) tokens.current(actor) else null
        return MeResponse(
            MeResponse.User(account.id, account.login, account.displayName),
            actor.kind.key,
            token?.let(MeResponse::token),
            access.effectiveActions(actor).map(MeResponse::project),
        )
    }
}
