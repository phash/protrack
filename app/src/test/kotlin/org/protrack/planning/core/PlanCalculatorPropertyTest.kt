package org.protrack.planning.core

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class PlanCalculatorPropertyTest {
    private val real: Calculator = ::computePlan

    private val ignoresDependencies: Calculator = { computePlan(it.copy(dependencies = emptyList())) }
    private val neverSeesCycles: Calculator = { PlanResult.Planned(emptyList(), it.projectStart) }

    private fun driftsOnSecondCall(): Calculator {
        var calls = 0
        return { input ->
            if (calls++ % 2 == 0) {
                computePlan(input)
            } else {
                computePlan(input.copy(tasks = input.tasks.map { it.copy(durationMin = it.durationMin + 1) }))
            }
        }
    }

    @Test
    fun `each property fails for a calculator with the matching defect`() =
        runBlocking<Unit> {
            assertThrows<AssertionError> { PlanProperties.cyclesAreReportedWithAValidPath(neverSeesCycles) }
            assertThrows<AssertionError> { PlanProperties.predecessorsComeBeforeSuccessors(ignoresDependencies) }
            assertThrows<AssertionError> { PlanProperties.recalculationIsIdempotent(driftsOnSecondCall()) }
        }

    @Test
    fun `cycles are reported with a valid path`() = runBlocking { PlanProperties.cyclesAreReportedWithAValidPath(real) }

    @Test
    fun `predecessors come before successors`() = runBlocking { PlanProperties.predecessorsComeBeforeSuccessors(real) }

    @Test
    fun `recalculation is idempotent`() = runBlocking { PlanProperties.recalculationIsIdempotent(real) }
}
