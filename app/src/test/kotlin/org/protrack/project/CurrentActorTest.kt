package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.identity.Account
import org.protrack.identity.AccountStatus
import org.protrack.identity.Accounts
import org.protrack.identity.CurrentAccount
import org.protrack.identity.IdentityException
import org.springframework.mock.web.MockHttpServletRequest
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.web.context.request.RequestContextHolder
import org.springframework.web.context.request.ServletRequestAttributes
import java.util.UUID

class CurrentActorTest {
    private val id = UUID.randomUUID()
    private val accounts = mock(Accounts::class.java)
    private val current = CurrentActor(CurrentAccount(accounts))

    private fun account(
        isAdmin: Boolean = false,
        status: AccountStatus = AccountStatus.ACTIVE,
    ) = `when`(accounts.find(id)).thenReturn(Account(id, "ada", "Ada", status, isAdmin))

    private fun signIn(name: String) {
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken.authenticated(name, null, emptyList())
    }

    private fun refusal() = catchThrowableOfType(IdentityException::class.java) { current.require() }.let { it.key to it.status }

    @AfterEach
    fun signOut() = SecurityContextHolder.clearContext()

    @Test
    fun `a signed-in account acts as a human`() {
        account()
        signIn("$id")

        val actor = current.require()

        assertThat(Triple(actor.kind, actor.principalId, actor.tokenId)).isEqualTo(Triple(ActorKind.HUMAN, id, null))
        assertThat(current.caller().isAdmin).isFalse()
    }

    @Test
    fun `the admin flag comes from the account`() {
        account(isAdmin = true)
        signIn("$id")

        assertThat(current.caller().isAdmin).isTrue()
    }

    @Test
    fun `without an active account nobody acts`() {
        val required = "auth.required" to 401
        assertThat(refusal()).isEqualTo(required)
        signIn("token")
        assertThat(refusal()).isEqualTo(required)
        signIn("$id")
        assertThat(refusal()).isEqualTo(required)
        account(status = AccountStatus.LOCKED)
        assertThat(refusal()).isEqualTo(required)
    }

    /** Auch ein Administrator handelt mit einem Token nur als Agent; als Konto gilt die Anmeldung nirgends. */
    @Test
    fun `a token acts as an agent of its human and is not an account`() {
        account(isAdmin = true)
        val token = TokenPrincipal(UUID.randomUUID(), id)
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken.authenticated(token, null, emptyList())

        val caller = current.caller()

        assertThat(
            Triple(caller.actor.kind, caller.actor.principalId, caller.actor.tokenId),
        ).isEqualTo(Triple(ActorKind.AGENT, id, token.tokenId))
        assertThat(caller.isAdmin).isFalse()
        assertThat(caller.credentialVersion).isNull()
        val refused = catchThrowableOfType(IdentityException::class.java) { CurrentAccount(accounts).require() }
        assertThat(refused.key to refused.status).isEqualTo("auth.required" to 401)
    }

    @Test
    fun `an unauthenticated token acts for nobody`() {
        val token = TokenPrincipal(UUID.randomUUID(), id)
        SecurityContextHolder.getContext().authentication = UsernamePasswordAuthenticationToken.unauthenticated(token, null)

        assertThat(refusal()).isEqualTo("auth.required" to 401)
    }

    /** Sonst fehlte die Aufzeichnung, und niemand merkte es (Spec S1-7 4.9). */
    @Test
    fun `the use of an agent without a request is an error, a human leaves none`() {
        val agent = Actor.agent(id, UUID.randomUUID())
        assertThatThrownBy { current.entered(agent, id) }.isInstanceOf(IllegalStateException::class.java)
        assertThatThrownBy { current.entered(agent, setOf(id)) }.isInstanceOf(IllegalStateException::class.java)
        current.entered(Actor.human(id), id)

        val request = MockHttpServletRequest()
        RequestContextHolder.setRequestAttributes(ServletRequestAttributes(request))
        try {
            current.entered(Actor.human(id), id)
            current.entered(agent, emptySet())
            assertThat(request.getAttribute(TokenUse.ATTRIBUTE)).isNull()
            current.entered(agent, setOf(id))
            assertThat(request.getAttribute(TokenUse.ATTRIBUTE)).isEqualTo(TokenUse(agent, setOf(id)))
        } finally {
            RequestContextHolder.resetRequestAttributes()
        }
    }

    @Test
    fun `the admin flag never counts for an agent or the system`() {
        for (actor in listOf(Actor.agent(id, UUID.randomUUID()), Actor.SYSTEM)) {
            assertThat(CurrentActor.Caller(actor, isAdmin = false).isAdmin).isFalse()
            assertThatThrownBy { CurrentActor.Caller(actor, isAdmin = true) }.isInstanceOf(IllegalArgumentException::class.java)
        }
    }
}
