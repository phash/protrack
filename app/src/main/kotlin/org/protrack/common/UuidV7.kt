package org.protrack.common

import java.nio.ByteBuffer
import java.security.SecureRandom
import java.time.Clock
import java.util.UUID
import java.util.random.RandomGenerator

/** UUID version 7 after RFC 9562: 48 bits of Unix milliseconds, then randomness. */
object UuidV7 {
    private const val RANDOM_BYTES = 10

    fun generate(
        clock: Clock = Clock.systemUTC(),
        random: RandomGenerator = SecureRandom(),
    ): UUID {
        val bytes = ByteArray(RANDOM_BYTES)
        random.nextBytes(bytes)
        val buffer = ByteBuffer.wrap(bytes)
        val randA = buffer.short.toLong() and 0x0FFF
        val randB = buffer.long
        val most = (clock.millis() shl 16) or 0x7000L or randA
        val least = (randB and 0x3FFF_FFFF_FFFF_FFFFL) or Long.MIN_VALUE
        return UUID(most, least)
    }
}
