package org.protrack.perf.data

import java.time.Instant
import java.util.SplittableRandom
import java.util.UUID

/** UUID in the form of version 7 with the fixed time part 2026-01-01T00:00:00Z plus a counter; the random part comes from the seed. */
class DeterministicIds(
    seed: Long,
) {
    private val random = SplittableRandom(seed).split()
    private var counter = 0L

    fun next(): UUID {
        val millis = BASE_MILLIS + counter++
        val randA = random.nextInt(1 shl 12).toLong()
        val randB = random.nextLong() ushr 2
        val msb = (millis shl 16) or (7L shl 12) or randA
        val lsb = (2L shl 62) or randB
        return UUID(msb, lsb)
    }

    private companion object {
        val BASE_MILLIS = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli()
    }
}
