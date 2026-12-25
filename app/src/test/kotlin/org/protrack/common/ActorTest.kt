package org.protrack.common

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.lang.reflect.Modifier
import java.util.UUID

class ActorTest {
    private val user = UUID.randomUUID()
    private val token = UUID.randomUUID()

    private fun Actor.columns() = Triple(kind.key, principalId, tokenId)

    @Test
    fun `factories build the three allowed combinations`() {
        assertThat(Actor.human(user).columns()).isEqualTo(Triple("human", user, null))
        assertThat(Actor.agent(user, token).columns()).isEqualTo(Triple("agent", user, token))
        assertThat(Actor.SYSTEM.columns()).isEqualTo(Triple("system", null, null))
    }

    @Test
    fun `no other way to build an actor`() {
        // Der vom Compiler erzeugte öffentliche Konstruktor mit Marker-Parameter ist aus Kotlin nicht aufrufbar.
        assertThat(Actor::class.java.declaredConstructors.filter { Modifier.isPublic(it.modifiers) && !it.isSynthetic }).isEmpty()
        assertThat(Actor::class.java.methods.map { it.name }).doesNotContain("copy")
    }
}
