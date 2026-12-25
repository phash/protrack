package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.protrack.workflow.StatusCategory.DONE
import org.protrack.workflow.StatusCategory.IN_PROGRESS
import org.protrack.workflow.StatusCategory.OPEN
import org.protrack.workflow.WorkflowRule.END_STATUS_NOT_DONE
import org.protrack.workflow.WorkflowRule.END_UNREACHABLE
import org.protrack.workflow.WorkflowRule.INITIAL_STATUS_IS_END
import org.protrack.workflow.WorkflowRule.INITIAL_STATUS_UNKNOWN
import org.protrack.workflow.WorkflowRule.NO_END_STATUS
import org.protrack.workflow.WorkflowRule.OPEN_STATUS_DONE
import org.protrack.workflow.WorkflowRule.STATUS_KEY_DUPLICATE
import org.protrack.workflow.WorkflowRule.STATUS_NAME_CHARACTERS
import org.protrack.workflow.WorkflowRule.STATUS_NAME_INVALID
import org.protrack.workflow.WorkflowRule.STATUS_UNREACHABLE
import org.protrack.workflow.WorkflowRule.TOO_FEW_STATUSES
import org.protrack.workflow.WorkflowRule.TOO_MANY_STATUSES
import org.protrack.workflow.WorkflowRule.TOO_MANY_TRANSITIONS
import org.protrack.workflow.WorkflowRule.TRANSITION_FROM_END_STATUS
import org.protrack.workflow.WorkflowRule.TRANSITION_KEY_DUPLICATE
import org.protrack.workflow.WorkflowRule.TRANSITION_NAME_CHARACTERS
import org.protrack.workflow.WorkflowRule.TRANSITION_NAME_INVALID
import org.protrack.workflow.WorkflowRule.TRANSITION_STATUS_UNKNOWN
import org.protrack.workflow.WorkflowRule.TRANSITION_TO_SAME_STATUS
import java.util.UUID

/** Jede Regel aus Spec S1-3, 6.1, mit Treffer und Gegenbeispiel. Ein Treffer meldet genau die verletzte Regel. */
class WorkflowRulesTest {
    private val open = status("open", OPEN)
    private val work = status("work", IN_PROGRESS)
    private val done = status("done", DONE, isEnd = true)
    private val statuses = listOf(open, work, done)
    private val begin = transition("begin", "open", "work")
    private val finish = transition("finish", "work", "done")
    private val transitions = listOf(begin, finish)

    @Test fun `a valid model has no violations`() {
        assertThat(check()).isEmpty()
        assertThat(WorkflowRules.check(WorkflowTestModels.simple())).isEmpty()
    }

    @Test fun `check of a model reports the same as check of its parts`() {
        val model = WorkflowTestModels.simple()
        val broken = model.copy(transitions = model.transitions + transition("loop", "open", "open"))

        assertThat(WorkflowRules.check(broken)).containsExactly(RuleViolation(TRANSITION_TO_SAME_STATUS, "loop"))
    }

    @Test fun `at least 2 statuses`() {
        assertThat(check(statuses = listOf(open), transitions = emptyList()))
            .containsExactly(RuleViolation(TOO_FEW_STATUSES, null), RuleViolation(NO_END_STATUS, null))
        assertThat(check(statuses = listOf(open, done), transitions = listOf(transition("finish", "open", "done")))).isEmpty()
    }

    @Test fun `at most 50 statuses`() {
        assertThat(chain(50)).isEmpty()
        assertThat(chain(51)).containsExactly(RuleViolation(TOO_MANY_STATUSES, null))
    }

    @Test fun `at most 200 transitions`() {
        fun extra(n: Int) = transitions + (1..n - 2).map { transition("t$it", "open", "work") }

        assertThat(check(transitions = extra(200))).isEmpty()
        assertThat(check(transitions = extra(201))).containsExactly(RuleViolation(TOO_MANY_TRANSITIONS, null))
    }

    @Test fun `status keys are unique`() {
        assertThat(check(statuses = statuses + work.copy(id = UUID.randomUUID()) + work.copy(id = UUID.randomUUID())))
            .containsExactly(RuleViolation(STATUS_KEY_DUPLICATE, "work"))
    }

    @Test fun `transition keys are unique`() {
        assertThat(check(transitions = transitions + transition("begin", "work", "open")))
            .containsExactly(RuleViolation(TRANSITION_KEY_DUPLICATE, "begin"))
    }

    @Test fun `the initial status exists`() {
        assertThat(check(initial = "missing")).containsExactly(RuleViolation(INITIAL_STATUS_UNKNOWN, "missing"))
    }

    @Test fun `the initial status is no end status`() {
        assertThat(check(initial = "done", statuses = listOf(done, status("closed", DONE, isEnd = true)), transitions = emptyList()))
            .containsExactly(RuleViolation(INITIAL_STATUS_IS_END, "done"), RuleViolation(STATUS_UNREACHABLE, "closed"))
    }

    @Test fun `there is an end status`() {
        assertThat(check(statuses = listOf(open, work), transitions = listOf(begin))).containsExactly(RuleViolation(NO_END_STATUS, null))
    }

    @Test fun `an end status is reachable from every status`() {
        val trap = status("trap", OPEN)
        val into = transition("into", "open", "trap")

        assertThat(check(statuses = statuses + trap, transitions = transitions + into))
            .containsExactly(RuleViolation(END_UNREACHABLE, "trap"))
        assertThat(check(statuses = statuses + trap, transitions = transitions + into + transition("out", "trap", "open"))).isEmpty()
    }

    @Test fun `a cycle without an exit does not reach an end status`() {
        val more = listOf(status("a", OPEN), status("b", OPEN))
        val cycle = listOf(transition("t1", "open", "a"), transition("t2", "a", "b"), transition("t3", "b", "a"))

        assertThat(check(statuses = statuses + more, transitions = transitions + cycle))
            .containsExactly(RuleViolation(END_UNREACHABLE, "a"), RuleViolation(END_UNREACHABLE, "b"))
    }

    @Test fun `every status is reachable from the initial status`() {
        val island = status("island", OPEN)
        val out = transition("out", "island", "done")

        assertThat(check(statuses = statuses + island, transitions = transitions + out))
            .containsExactly(RuleViolation(STATUS_UNREACHABLE, "island"))
        assertThat(check(statuses = statuses + island, transitions = transitions + out + transition("in", "open", "island"))).isEmpty()
    }

    @Test fun `conditions count as satisfiable`() {
        assertThat(check(transitions = listOf(begin, finish.copy(condition = "field.priority > 9")))).isEmpty()
    }

    @Test fun `no transition leaves an end status, and none counts as a way`() {
        val late = status("late", OPEN)
        val more = listOf(transition("revive", "done", "late"), transition("again", "late", "done"))

        assertThat(check(statuses = statuses + late, transitions = transitions + more))
            .containsExactly(RuleViolation(TRANSITION_FROM_END_STATUS, "revive"), RuleViolation(STATUS_UNREACHABLE, "late"))
    }

    @Test fun `an end status belongs to done and any other status does not`() {
        assertThat(check(statuses = listOf(open, work, done.copy(category = IN_PROGRESS))))
            .containsExactly(RuleViolation(END_STATUS_NOT_DONE, "done"))
        assertThat(check(statuses = listOf(open, work.copy(category = DONE), done)))
            .containsExactly(RuleViolation(OPEN_STATUS_DONE, "work"))
    }

    @Test fun `several transitions between two statuses are fine, one to the same status is not`() {
        assertThat(check(transitions = transitions + transition("begin_urgent", "open", "work"))).isEmpty()
        assertThat(check(transitions = transitions + transition("stay", "work", "work")))
            .containsExactly(RuleViolation(TRANSITION_TO_SAME_STATUS, "stay"))
    }

    @Test fun `transitions use known statuses`() {
        assertThat(check(transitions = transitions + transition("lost", "open", "nowhere") + transition("found", "nowhere", "work")))
            .containsExactly(RuleViolation(TRANSITION_STATUS_UNKNOWN, "lost"), RuleViolation(TRANSITION_STATUS_UNKNOWN, "found"))
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "\u0000", "\u0001a", "a\u0000b", "a\u000bb", "a\u001fb", "a\ud800b", "a\udc00", "\udc00\ud800", "a\ufffe", "a\uffff",
        ],
    )
    fun `names with characters XML cannot carry are refused by a rule of their own`(name: String) {
        assertThat(check(statuses = listOf(open, work.copy(name = name), done)))
            .containsExactly(RuleViolation(STATUS_NAME_CHARACTERS, "work"))
        assertThat(check(transitions = listOf(begin, finish.copy(name = name))))
            .containsExactly(RuleViolation(TRANSITION_NAME_CHARACTERS, "finish"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["", "   ", "\u00a0\t\n", "\u007f"])
    fun `empty names are refused`(name: String) {
        assertThat(check(statuses = listOf(open, work.copy(name = name), done)))
            .containsExactly(RuleViolation(STATUS_NAME_INVALID, "work"))
        assertThat(check(transitions = listOf(begin, finish.copy(name = name))))
            .containsExactly(RuleViolation(TRANSITION_NAME_INVALID, "finish"))
    }

    @ParameterizedTest
    @ValueSource(strings = ["x", " Prüfung ", "a <b> & \"c\" 'd'", "a\nb\tc\rd", "a\u007f\u0085\u2028\ufffd", "😀", "\${x} #{y}"])
    fun `other names are allowed`(name: String) {
        assertThat(check(statuses = listOf(open, work.copy(name = name), done), transitions = listOf(begin, finish.copy(name = name))))
            .isEmpty()
    }

    @Test fun `names have up to 100 characters after trim, counted as code points`() {
        for (unit in listOf("x", "😀")) {
            assertThat(check(statuses = listOf(open, work.copy(name = " " + unit.repeat(100) + " "), done))).isEmpty()
            assertThat(check(statuses = listOf(open, work.copy(name = unit.repeat(101)), done)))
                .containsExactly(RuleViolation(STATUS_NAME_INVALID, "work"))
        }
    }

    @Test fun `all violations are reported at once`() {
        val violations =
            check(
                statuses = listOf(open.copy(name = ""), work, done.copy(category = OPEN)),
                transitions = transitions + transition("stay", "work", "work"),
            )

        assertThat(violations.map { it.rule })
            .containsExactlyInAnyOrder(STATUS_NAME_INVALID, END_STATUS_NOT_DONE, TRANSITION_TO_SAME_STATUS)
    }

    private fun check(
        initial: String = "open",
        statuses: List<StatusDef> = this.statuses,
        transitions: List<TransitionDef> = this.transitions,
    ) = WorkflowRules.check(StatusKey(initial), statuses, transitions)

    /** open -> s1 -> ... -> done mit zusammen [size] Status. */
    private fun chain(size: Int): List<RuleViolation> {
        val keys = listOf("open") + (1..size - 2).map { "s$it" } + "done"
        return check(
            statuses = keys.map { status(it, if (it == "done") DONE else OPEN, isEnd = it == "done") },
            transitions = keys.zipWithNext().mapIndexed { i, (from, to) -> transition("t$i", from, to) },
        )
    }

    private fun status(
        key: String,
        category: StatusCategory,
        isEnd: Boolean = false,
    ) = StatusDef(UUID.randomUUID(), StatusKey(key), category, isEnd)

    private fun transition(
        key: String,
        from: String,
        to: String,
    ) = TransitionDef(TransitionKey(key), StatusKey(from), StatusKey(to))
}
