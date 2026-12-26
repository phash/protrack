package org.protrack.project

import org.junit.jupiter.api.BeforeEach
import org.protrack.common.Actor
import org.protrack.identity.Accounts
import org.protrack.identity.IdentityException
import org.protrack.identity.PasswordLinks
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.TestData
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.security.crypto.password.PasswordEncoder
import java.util.UUID

/** Projekt PT mit Agentengrenze „lesen und schreiben“; `anna` hat dort jede Aktion, `bert` keine, `admin` nur das Admin-Kennzeichen. */
abstract class AccessTokensTestBase : PostgresTestBase() {
    @Autowired protected lateinit var tokens: AccessTokens

    @Autowired protected lateinit var access: ProjectAccess

    @Autowired protected lateinit var accounts: Accounts

    @Autowired protected lateinit var links: PasswordLinks

    @Autowired protected lateinit var encoder: PasswordEncoder

    protected lateinit var project: TestData.ProjectIds
    protected lateinit var anna: Actor
    protected lateinit var bert: Actor
    protected lateinit var admin: Actor

    protected val everything = NewToken("Alles", TokenScope.AllProjects, PermissionAction.entries.filterNot { it.agentBlocked }.toSet())

    @BeforeEach
    fun people() {
        val role = data.role("lead")
        project =
            data.project(
                "PT",
                data.permissionScheme("std", mapOf(role to PermissionAction.entries.toSet())),
                data.securityScheme("std", listOf("public")).id,
            )
        data.agentLimit(project.id)
        anna = active("anna")
        bert = active("bert")
        admin = active("admin")
        jdbc.sql("UPDATE app_user SET is_admin = true WHERE id = :id").param("id", admin.id).update()
        val group = data.group("g")
        data.groupMember(group, anna.id)
        data.member(project.id, role, group)
    }

    private fun active(login: String): Actor {
        val id = data.user(login)
        jdbc
            .sql("UPDATE app_user SET status = 'active', password_hash = :hash WHERE id = :id")
            .param("hash", encoder.encode(PASSWORD))
            .param("id", id)
            .update()
        return Actor.human(id)
    }

    protected val Actor.id: UUID get() = principalId!!

    /** Eine Sitzung, die gerade eben entstand. Wer eine ältere braucht, hebt sie vor der Änderung am Konto auf. */
    protected fun caller(
        actor: Actor,
        isAdmin: Boolean = false,
    ) = CurrentActor.Caller(actor, isAdmin, actor.principalId?.let(accounts::credentials)?.version)

    protected fun AccessToken.actor() = Actor.agent(userId, id)

    protected fun AccessToken.canView() = access.can(actor(), project.id, PermissionAction.VIEW)

    protected fun expire(tokenId: UUID) =
        jdbc
            .sql(
                "UPDATE access_token SET created_at = now() - interval '2 hours', expires_at = now() - interval '1 second' WHERE id = :id",
            ).param("id", tokenId)
            .update()

    protected fun tokenCount() = jdbc.sql("SELECT count(*) FROM access_token").query(Int::class.java).single()

    protected fun failure(block: () -> Unit): Pair<String, Int>? =
        try {
            block()
            null
        } catch (e: ProjectException) {
            e.key to e.status
        } catch (e: IdentityException) {
            e.key to e.status
        }

    protected companion object {
        const val PASSWORD = "old password 123"
    }
}
