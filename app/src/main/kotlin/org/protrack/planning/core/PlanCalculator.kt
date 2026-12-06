package org.protrack.planning.core

import org.protrack.planning.core.PlanResult.Invalid.Reason
import java.time.Instant

/**
 * Rechnet das Netz vorwärts und rückwärts nach dem Projektkalender (Konzept 6.1, 6.2).
 * Reine Funktion: gleiche Eingabe ergibt gleiche Ausgabe; die Reihenfolge der Ausgabe folgt `input.tasks`.
 */
fun computePlan(input: PlanInput): PlanResult {
    val calendar = input.calendar
    val tasks = input.tasks
    validate(input)?.let { return it }
    if (tasks.isEmpty()) return PlanResult.Planned(emptyList(), input.projectStart)

    val net = Network(input)
    val order = net.topologicalOrder()
    if (order.size < tasks.size) return PlanResult.Cycle(net.firstCycle(order).map { tasks[it].id })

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

    val planned =
        tasks.indices.map { i ->
            val float = calendar.workMinutesBetween(start[i]!!, lateStart[i]!!)
            PlannedTask(tasks[i].id, start[i]!!, end[i]!!, lateStart[i]!!, lateEnd[i]!!, float, float <= 0)
        }
    return PlanResult.Planned(planned, projectEnd)
}

/** Eingabeprüfung in fester Reihenfolge; die erste Verletzung gewinnt, innerhalb einer Regel die Eingabereihenfolge. */
private fun validate(input: PlanInput): PlanResult.Invalid? {
    val seen = HashSet<java.util.UUID>()
    input.tasks.firstOrNull { !seen.add(it.id) }?.let { return PlanResult.Invalid(Reason.DUPLICATE_TASK, it.id) }
    input.tasks.firstOrNull { it.durationMin < 0 }?.let { return PlanResult.Invalid(Reason.NEGATIVE_DURATION, it.id) }
    for (d in input.dependencies) {
        if (d.predecessor !in seen) return PlanResult.Invalid(Reason.UNKNOWN_TASK, d.predecessor)
        if (d.successor !in seen) return PlanResult.Invalid(Reason.UNKNOWN_TASK, d.successor)
    }
    input.dependencies
        .firstOrNull { it.type != DependencyType.FS }
        ?.let { return PlanResult.Invalid(Reason.UNSUPPORTED_DEPENDENCY_TYPE, it.successor) }
    input.dependencies
        .firstOrNull { it.lagMin < 0 }
        ?.let { return PlanResult.Invalid(Reason.NEGATIVE_LAG, it.successor) }
    if (!input.calendar.hasWorkTime()) return PlanResult.Invalid(Reason.CALENDAR_WITHOUT_WORK_TIME, null)
    return null
}

private fun ProjectCalendar.hasWorkTime(): Boolean = week.values.any { it.isNotEmpty() }

/** Kante aus Sicht einer Aufgabe: Index der Gegenseite und Versatz. */
private class Edge(
    val other: Int,
    val lagMin: Long,
)

/** Netz über Indizes der Eingabe; Vorgänger- und Nachfolgerlisten in Eingabereihenfolge. */
private class Network(
    input: PlanInput,
) {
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

    /**
     * Zyklus, der beim Zyklusmitglied mit dem kleinsten Eingabeindex beginnt. Iterativ: starke
     * Zusammenhangskomponenten nach Tarjan über die Aufgaben, die die topologische Sortierung nicht erreicht hat,
     * dann kürzester Rückweg per Breitensuche innerhalb der Komponente.
     */
    fun firstCycle(order: List<Int>): List<Int> {
        val size = outgoing.size
        val residual = BooleanArray(size) { true }
        for (i in order) residual[i] = false
        val component = strongComponents(residual)
        val componentSize = HashMap<Int, Int>()
        for (i in 0 until size) if (residual[i]) componentSize.merge(component[i], 1, Int::plus)
        val start =
            (0 until size).first { i ->
                residual[i] && (componentSize.getValue(component[i]) > 1 || outgoing[i].any { it.other == i })
            }
        return shortestLoop(start) { component[it] == component[start] }
    }

    private fun strongComponents(residual: BooleanArray): IntArray {
        val size = outgoing.size
        val index = IntArray(size) { -1 }
        val low = IntArray(size)
        val onStack = BooleanArray(size)
        val component = IntArray(size) { -1 }
        val stack = ArrayDeque<Int>()
        val frames = ArrayDeque<IntArray>() // [Knoten, nächste Kante]
        var counter = 0
        var components = 0
        for (root in 0 until size) {
            if (!residual[root] || index[root] != -1) continue
            index[root] = counter
            low[root] = counter
            counter++
            stack.addLast(root)
            onStack[root] = true
            frames.addLast(intArrayOf(root, 0))
            while (frames.isNotEmpty()) {
                val frame = frames.last()
                val node = frame[0]
                if (frame[1] < outgoing[node].size) {
                    val next = outgoing[node][frame[1]++].other
                    if (!residual[next]) continue
                    if (index[next] == -1) {
                        index[next] = counter
                        low[next] = counter
                        counter++
                        stack.addLast(next)
                        onStack[next] = true
                        frames.addLast(intArrayOf(next, 0))
                    } else if (onStack[next]) {
                        low[node] = minOf(low[node], index[next])
                    }
                } else {
                    frames.removeLast()
                    frames.lastOrNull()?.let { parent -> low[parent[0]] = minOf(low[parent[0]], low[node]) }
                    if (low[node] == index[node]) {
                        do {
                            val member = stack.removeLast()
                            onStack[member] = false
                            component[member] = components
                        } while (member != node)
                        components++
                    }
                }
            }
        }
        return component
    }

    /** Kürzester Weg von [start] zurück zu [start] über Knoten, die [inside] erfüllen. */
    private fun shortestLoop(
        start: Int,
        inside: (Int) -> Boolean,
    ): List<Int> {
        val parent = IntArray(outgoing.size) { -1 }
        val queue = ArrayDeque<Int>()
        queue.addLast(start)
        while (queue.isNotEmpty()) {
            val node = queue.removeFirst()
            for (edge in outgoing[node]) {
                val next = edge.other
                if (next == start) {
                    val path = ArrayList<Int>()
                    var current = node
                    while (current != start) {
                        path.add(current)
                        current = parent[current]
                    }
                    path.add(start)
                    return path.asReversed()
                }
                if (inside(next) && parent[next] == -1 && next != start) {
                    parent[next] = node
                    queue.addLast(next)
                }
            }
        }
        error("No loop through task index $start")
    }
}
