package org.protrack.perf.load

import org.protrack.perf.result.LatencyRecorder
import org.protrack.perf.result.OperationStats
import java.util.SplittableRandom
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport

/** Ein virtueller Benutzer: Identität, Projekt, eigener Zufall, Folgeseite der letzten Liste. */
class VirtualUser(
    val index: Int,
    val userId: UUID,
    val projectId: UUID,
    val random: SplittableRandom,
) {
    var listCursor: String? = null
}

interface Operation {
    val name: String

    /** Untimed preparation before [run], for example reading the expected revision. Errors count like errors of [run]. */
    fun prepare(user: VirtualUser) {}

    /** Wirft bei einem unerwarteten Fehler. Ein Revisionskonflikt ist kein Fehler. */
    fun run(user: VirtualUser)
}

/**
 * Closed loop: every virtual user runs in its own thread and starts an operation every pacingMs; if an operation takes
 * longer, the next one follows at once. Time is measured with System.nanoTime() around [Operation.run].
 */
class LoadDriver(
    private val operations: List<Operation>,
    private val users: List<VirtualUser>,
    private val profile: LoadProfile,
    private val seed: Long,
) {
    private val byName = operations.associateBy { it.name }

    init {
        require(users.isNotEmpty()) { "at least one virtual user is required" }
        require(profile.mix.isNotEmpty()) { "operation mix must not be empty" }
        profile.mix.keys.forEach { require(it in byName) { "operation mix names unknown operation $it" } }
    }

    /** warm = true: profile.warmupSec Vorlauf derselben Last, dessen Stichproben verworfen werden. */
    fun run(warm: Boolean): List<OperationStats> {
        val names = profile.mix.keys.toList()
        val recorders = names.associateWith { LatencyRecorder(it) }
        val samples = names.associateWith { AtomicLong() }
        val errors = names.associateWith { AtomicLong() }
        val reported = ConcurrentHashMap.newKeySet<String>()
        val pacing = profile.pacingMs * 1_000_000
        val start = System.nanoTime()
        val measureStart = start + if (warm) profile.warmupSec * 1_000_000_000L else 0L
        val end = measureStart + profile.measureSec * 1_000_000_000L

        val threads =
            users.map { user ->
                Thread.ofPlatform().name("perf-vu-${user.index}").start {
                    val picker = OperationPicker(profile.mix, seed + user.index)
                    var next = start
                    while (true) {
                        val now = System.nanoTime()
                        if (now < next) {
                            if (next >= end) break
                            LockSupport.parkNanos(next - now)
                            continue
                        }
                        if (now >= end) break
                        val name = picker.next()
                        val operation = byName.getValue(name)
                        next = now + pacing
                        var began = now
                        try {
                            operation.prepare(user)
                            began = System.nanoTime()
                            operation.run(user)
                            val took = System.nanoTime() - began
                            if (began >= measureStart) {
                                recorders.getValue(name).record(took)
                                samples.getValue(name).incrementAndGet()
                            }
                        } catch (e: Exception) {
                            if (began >= measureStart) {
                                recorders.getValue(name).recordError()
                                errors.getValue(name).incrementAndGet()
                            }
                            if (reported.add(name)) System.err.println("perf: operation $name failed: $e")
                        }
                    }
                }
            }
        threads.forEach { it.join() }

        names.firstOrNull { samples.getValue(it).get() == 0L && errors.getValue(it).get() > 0 }?.let {
            throw IllegalStateException("operation $it has errors only")
        }
        names.firstOrNull { samples.getValue(it).get() == 0L }?.let { throw IllegalStateException("operation $it has no samples") }
        return names.map { recorders.getValue(it).stats() }
    }
}
