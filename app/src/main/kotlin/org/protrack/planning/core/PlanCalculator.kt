package org.protrack.planning.core

import java.time.Instant

/**
 * Rechnet das Netz vorwärts und rückwärts nach dem Projektkalender (Konzept 6.1, 6.2).
 * Reine Funktion: gleiche Eingabe ergibt gleiche Ausgabe; die Reihenfolge der Ausgabe folgt `input.tasks`.
 */
fun computePlan(input: PlanInput): PlanResult {
    val calendar = input.calendar
    val tasks = input.tasks
    if (tasks.isEmpty()) return PlanResult.Planned(emptyList(), input.projectStart)

    val net = Network(input)
    val order = net.topologicalOrder()

    val start = arrayOfNulls<Instant>(tasks.size)
    val end = arrayOfNulls<Instant>(tasks.size)
    for (i in order) {
        var driven = input.projectStart
        for (edge in net.incoming[i]) {
            val candidate = calendar.addWorkMinutes(end[edge.other]!!, edge.lagMin)
            if (candidate > driven) driven = candidate
        }
        val duration = tasks[i].durationMin
        val s = if (duration > 0) calendar.nextWorkStart(driven) else driven
        start[i] = s
        end[i] = calendar.addWorkMinutes(s, duration)
    }
    val projectEnd = end.maxOf { it!! }

    val reference = input.projectEnd ?: projectEnd
    val lateStart = arrayOfNulls<Instant>(tasks.size)
    val lateEnd = arrayOfNulls<Instant>(tasks.size)
    for (i in order.asReversed()) {
        var latest = reference
        var first = true
        for (edge in net.outgoing[i]) {
            val candidate = calendar.subtractWorkMinutes(lateStart[edge.other]!!, edge.lagMin)
            if (first || candidate < latest) latest = candidate
            first = false
        }
        lateEnd[i] = latest
        lateStart[i] = calendar.subtractWorkMinutes(latest, tasks[i].durationMin)
    }

    val planned = tasks.indices.map { i ->
        val float = calendar.workMinutesBetween(start[i]!!, lateStart[i]!!)
        PlannedTask(tasks[i].id, start[i]!!, end[i]!!, lateStart[i]!!, lateEnd[i]!!, float, float <= 0)
    }
    return PlanResult.Planned(planned, projectEnd)
}

/** Kante aus Sicht einer Aufgabe: Index der Gegenseite und Versatz. */
private class Edge(val other: Int, val lagMin: Long)

/** Netz über Indizes der Eingabe; Vorgänger- und Nachfolgerlisten in Eingabereihenfolge. */
private class Network(input: PlanInput) {
    val incoming: List<MutableList<Edge>> = List(input.tasks.size) { mutableListOf() }
    val outgoing: List<MutableList<Edge>> = List(input.tasks.size) { mutableListOf() }

    init {
        val index = input.tasks.withIndex().associate { (i, t) -> t.id to i }
        for (d in input.dependencies) {
            val p = index.getValue(d.predecessor)
            val s = index.getValue(d.successor)
            incoming[s].add(Edge(p, d.lagMin))
            outgoing[p].add(Edge(s, d.lagMin))
        }
    }

    /** Iterative topologische Sortierung (Kahn); Aufgaben in Zyklen fehlen im Ergebnis. */
    fun topologicalOrder(): List<Int> {
        val remaining = IntArray(incoming.size) { incoming[it].size }
        val queue = ArrayDeque<Int>()
        for (i in remaining.indices) if (remaining[i] == 0) queue.addLast(i)
        val order = ArrayList<Int>(incoming.size)
        while (queue.isNotEmpty()) {
            val i = queue.removeFirst()
            order.add(i)
            for (edge in outgoing[i]) {
                if (--remaining[edge.other] == 0) queue.addLast(edge.other)
            }
        }
        return order
    }
}
