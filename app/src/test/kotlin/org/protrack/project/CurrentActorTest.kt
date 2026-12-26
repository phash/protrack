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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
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
        // Die Anmeldung eines Tokens trägt später einen Namen, der keine Konto-ID ist.
        signIn("token")
        assertThat(refusal()).isEqualTo(required)
        signIn("$id")
        assertThat(refusal()).isEqualTo(required)
        account(status = AccountStatus.LOCKED)
        assertThat(refusal()).isEqualTo(required)
    }

    @Test
    fun `the admin flag never counts for an agent or the system`() {
        for (actor in listOf(Actor.agent(id, UUID.randomUUID()), Actor.SYSTEM)) {
            assertThat(CurrentActor.Caller(actor, isAdmin = false).isAdmin).isFalse()
            assertThatThrownBy { CurrentActor.Caller(actor, isAdmin = true) }.isInstanceOf(IllegalArgumentException::class.java)
        }
    }
}
