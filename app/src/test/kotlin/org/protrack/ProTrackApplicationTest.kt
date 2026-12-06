package org.protrack

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.boot.autoconfigure.SpringBootApplication

class ProTrackApplicationTest {
    @Test
    fun `application class is the root of all modules`() {
        assertThat(ProTrackApplication::class.java.packageName).isEqualTo("org.protrack")
        assertThat(ProTrackApplication::class.java.isAnnotationPresent(SpringBootApplication::class.java)).isTrue()
    }
}
