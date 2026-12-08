package org.protrack.perf.eval

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDate

class BudgetFreezeTest {
    private val day = LocalDate.parse("2026-12-20")
    private val b = "1".repeat(64)
    private val r = "2".repeat(64)
    private val other = "3".repeat(64)
    private val accepted = AdrHead("angenommen", day, "A. Prüfer")

    private fun run(
        suite: String,
        at: String,
        budgets: String? = b,
        rule: String? = r,
    ) = RunStamp("$suite-S-warm-1.json", suite, Instant.parse(at), budgets, rule)

    private fun check(
        adr: AdrHead = accepted,
        decidedAt: LocalDate = day,
        rule: String? = r,
        vararg runs: RunStamp,
    ) = BudgetFreeze.violations(adr, decidedAt, b, rule, runs.toList())

    @Test
    fun `accepted ADR with runs under today's hashes is fine`() {
        assertThat(check()).isEmpty()
        assertThat(
            check(
                accepted,
                day,
                r,
                run("baseline", "2026-12-18T10:00:00Z", null, null),
                run("runtime-a", "2026-12-20T00:00:00Z"),
                run("rechenkern", "2026-12-21T10:00:00Z", b, null),
            ),
        ).isEmpty()
    }

    @Test
    fun `ADR must be accepted and name a reviewer`() {
        assertThat(check(adr = accepted.copy(status = "vorgeschlagen"))).anyMatch { it.contains("Status") }
        assertThat(check(adr = accepted.copy(reviewer = ""))).anyMatch { it.contains("Geprüft von") }
        assertThat(check(adr = accepted.copy(reviewer = "(Name des menschlichen Prüfers)"))).anyMatch { it.contains("Geprüft von") }
    }

    @Test
    fun `ADR date must equal decidedAt`() {
        assertThat(check(adr = accepted.copy(date = LocalDate.parse("2026-12-21")))).anyMatch { it.contains("decidedAt") }
    }

    @Test
    fun `a dependent run dated before decidedAt breaks`() {
        for (suite in listOf("runtime-b", "rechenkern")) {
            assertThat(check(accepted, day, r, run(suite, "2026-12-19T23:59:59Z")))
                .anyMatch { it.contains("$suite-S-warm-1.json") && it.contains("before decidedAt") }
        }
    }

    @Test
    fun `a run under another or no budgets hash breaks`() {
        assertThat(check(accepted, day, r, run("runtime-a", "2026-12-20T12:00:00Z", budgets = other)))
            .anyMatch { it.contains("runtime-a-S-warm-1.json") && it.contains("budgetsSha256") }
        assertThat(check(accepted, day, r, run("rechenkern", "2026-12-20T12:00:00Z", budgets = null, rule = null)))
            .anyMatch { it.contains("budgetsSha256") }
    }

    @Test
    fun `the rule hash binds runtime runs only`() {
        assertThat(check(accepted, day, r, run("runtime-a", "2026-12-20T12:00:00Z", rule = other))).anyMatch { it.contains("ruleSha256") }
        assertThat(check(accepted, day, r, run("runtime-b", "2026-12-20T12:00:00Z", rule = null))).anyMatch { it.contains("ruleSha256") }
        assertThat(check(accepted, day, null, run("runtime-a", "2026-12-20T12:00:00Z"))).anyMatch { it.contains("RuntimeRule") }
        assertThat(check(accepted, day, null, run("rechenkern", "2026-12-20T12:00:00Z", b, null))).isEmpty()
    }
}
