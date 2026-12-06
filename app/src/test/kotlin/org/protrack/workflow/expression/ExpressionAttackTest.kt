package org.protrack.workflow.expression

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.Arguments
import org.junit.jupiter.params.provider.MethodSource

/** Attack corpus against the allowlist checker (concept 5.2, S0-7, acceptance criterion 4). */
class ExpressionAttackTest {
    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("attacks")
    fun `every attack form is rejected with its reason`(
        reason: RejectionReason,
        source: String,
    ) {
        val r = AllowlistExpressionChecker().check(source)
        assertThat(r).isInstanceOf(CheckResult.Rejected::class.java)
        assertThat((r as CheckResult.Rejected).reason).isEqualTo(reason)
    }

    @Test fun `the corpus covers every rejection reason at least twice except EMPTY and TOO_LONG`() {
        val counts = attacks().groupingBy { it.reason }.eachCount()
        (RejectionReason.entries - setOf(RejectionReason.EMPTY, RejectionReason.TOO_LONG)).forEach {
            assertThat(counts[it] ?: 0).describedAs(it.name).isGreaterThanOrEqualTo(2)
        }
        assertThat(counts.keys).isEqualTo(RejectionReason.entries.toSet())
    }

    /** One corpus line; implements [Arguments] so that it feeds the parameterized test directly. */
    data class Attack(
        val reason: RejectionReason,
        val source: String,
    ) : Arguments {
        override fun get(): Array<Any?> = arrayOf(reason, source)
    }

    companion object {
        private const val CORPUS = "/expression-attacks.tsv"
        private const val PAD_MARKER = "{501}"
        private const val PAD_LENGTH = 501

        @JvmStatic
        fun attacks(): List<Attack> {
            val stream = checkNotNull(ExpressionAttackTest::class.java.getResourceAsStream(CORPUS)) { "$CORPUS missing" }
            return stream
                .bufferedReader(Charsets.UTF_8)
                .readLines()
                .filter { it.isNotEmpty() && !it.startsWith("#") }
                .map { line ->
                    val tab = line.indexOf('\t')
                    check(tab > 0) { "corpus line without tab: $line" }
                    Attack(RejectionReason.valueOf(line.substring(0, tab)), decode(line.substring(tab + 1)))
                }
        }

        private fun decode(raw: String): String {
            var s = raw.replace("\\t", "\t").replace("\\u0000", "\u0000")
            if (s.endsWith(PAD_MARKER)) s = s.removeSuffix(PAD_MARKER).padEnd(PAD_LENGTH, 'x')
            return s
        }
    }
}
