package org.protrack.planning.core

import io.kotest.property.checkAll
import org.assertj.core.api.Assertions.assertThat

typealias Calculator = (PlanInput) -> PlanResult

/** Eigenschaften des Rechenkerns (Konzept 14); jede Verletzung erscheint als AssertionError. */
object PlanProperties {
    suspend fun cyclesAreReportedWithAValidPath(calc: Calculator) {
        checkAll(PlanGenerators.CONFIG, PlanGenerators.cyclicNet) { input ->
            val result = calc(input)
            assertThat(result).isInstanceOf(PlanResult.Cycle::class.java)
            val path = (result as PlanResult.Cycle).path
            assertThat(path).isNotEmpty().doesNotHaveDuplicates()
            val edges = input.dependencies.map { it.predecessor to it.successor }.toSet()
            for (i in path.indices) {
                assertThat(edges).contains(path[i] to path[(i + 1) % path.size])
            }
        }
    }

    suspend fun predecessorsComeBeforeSuccessors(calc: Calculator) {
        checkAll(PlanGenerators.CONFIG, PlanGenerators.acyclicNet) { input ->
            val result = calc(input)
            assertThat(result).isInstanceOf(PlanResult.Planned::class.java)
            val planned = (result as PlanResult.Planned).tasks
            assertThat(planned.map { it.id }).containsExactlyElementsOf(input.tasks.map { it.id })
            val byId = planned.associateBy { it.id }
            for (task in input.tasks) {
                val p = byId.getValue(task.id)
                assertThat(input.calendar.workMinutesBetween(p.start, p.end)).isEqualTo(task.durationMin)
                assertThat(p.start).isAfterOrEqualTo(input.projectStart)
            }
            for (d in input.dependencies) {
                val gap = input.calendar.workMinutesBetween(byId.getValue(d.predecessor).end, byId.getValue(d.successor).start)
                assertThat(gap).isGreaterThanOrEqualTo(d.lagMin)
            }
        }
    }

    suspend fun recalculationIsIdempotent(calc: Calculator) {
        checkAll(PlanGenerators.CONFIG, PlanGenerators.acyclicNet) { input ->
            assertThat(calc(input)).isEqualTo(calc(input))
        }
    }
}
