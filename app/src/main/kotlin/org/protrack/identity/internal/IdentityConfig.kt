package org.protrack.identity.internal

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.security.crypto.factory.PasswordEncoderFactories
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.Clock

@Configuration(proxyBeanMethods = false)
class IdentityConfig {
    /** Delegierender Encoder: neue Hashes tragen das Präfix `{bcrypt}`, spätere Umstellung bricht alte Hashes nicht. */
    @Bean
    fun passwordEncoder(): PasswordEncoder = PasswordEncoderFactories.createDelegatingPasswordEncoder()

    /** Zeitquelle für Linkablauf; Tests ersetzen sie. */
    @Bean
    @ConditionalOnMissingBean(Clock::class)
    fun clock(): Clock = Clock.systemUTC()
}
