package org.protrack.planning.core

import io.kotest.property.Arb
import io.kotest.property.PropTestConfig
import io.kotest.property.arbitrary.arbitrary
import io.kotest.property.arbitrary.int
import io.kotest.property.arbitrary.list
import io.kotest.property.arbitrary.long
import org.protrack.planning.core.Calendars.berlin
import java.util.UUID

object PlanGenerators {
    val CONFIG = PropTestConfig(seed = 20261204, iterations = 300)

    private const val MAX_TASKS = 60
    private const val MAX_DURATION = 2_400L
    private const val MAX_LAG = 960L

    /** Kante zwischen zwei Indizes der Erzeugung, noch ohne Richtung. */
    private class RawEdge(
        val a: Int,
        val b: Int,
        val lag: Long,
    )

    private fun id(index: Int): UUID = UUID(0, index.toLong() + 1)

    /**
     * Calendars.office(), projectStart = berlin("2027-01-04T08:00"). 1 bis 60 Aufgaben, Dauer 0 bis 2 400,
     * Abhängigkeiten nur von kleinerem zu größerem Index, Versatz 0 bis 960, Reihenfolge der Aufgaben gemischt.
     */
    val acyclicNet: Arb<PlanInput> =
        arbitrary {
            val n = Arb.int(1..MAX_TASKS).bind()
            val durations = Arb.list(Arb.long(0L..MAX_DURATION), n..n).bind()
            val rawEdge = arbitrary { RawEdge(Arb.int(0 until n).bind(), Arb.int(0 until n).bind(), Arb.long(0L..MAX_LAG).bind()) }
            val edges = Arb.list(rawEdge, 0..2 * n).bind()
            val sortKeys = Arb.list(Arb.int(), n..n).bind()
            val tasks = (0 until n).sortedBy { sortKeys[it] }.map { PlanTask(id(it), durations[it]) }
            val dependencies =
                edges
                    .filter { it.a != it.b }
                    .map { PlanDependency(id(minOf(it.a, it.b)), id(maxOf(it.a, it.b)), DependencyType.FS, it.lag) }
            PlanInput(Calendars.office(), berlin("2027-01-04T08:00"), null, tasks, dependencies)
        }

    /** Ein acyclicNet mit mindestens zwei Aufgaben und einer zusätzlichen Abhängigkeit, die einen Zyklus schließt. */
    val cyclicNet: Arb<PlanInput> =
        arbitrary {
            val net = acyclicNet.bind()
            val n = net.tasks.size
            // Grundkette sorgt dafür, dass mindestens zwei Aufgaben und ein Weg existieren, den die Zusatzkante schließt.
            val tasks = if (n >= 2) net.tasks else net.tasks + PlanTask(id(n), Arb.long(0L..MAX_DURATION).bind())
            val dependencies = net.dependencies.ifEmpty { listOf(PlanDependency(id(0), id(1))) }
            // Von einer vorhandenen Abhängigkeit p -> s aus den Nachfolgern folgen und den Weg zurück zu p schließen.
            val first = dependencies[Arb.int(dependencies.indices).bind()]
            var current = first.successor
            repeat(Arb.int(0..tasks.size).bind()) {
                val next = dependencies.filter { it.predecessor == current }
                if (next.isNotEmpty()) current = next[Arb.int(next.indices).bind()].successor
            }
            val closing = PlanDependency(current, first.predecessor, DependencyType.FS, Arb.long(0L..MAX_LAG).bind())
            val position = Arb.int(0..dependencies.size).bind()
            val withCycle = dependencies.toMutableList().apply { add(position, closing) }
            net.copy(tasks = tasks, dependencies = withCycle)
        }
}
