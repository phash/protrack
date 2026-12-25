package org.protrack.workflow.internal

import org.protrack.workflow.StatusCategory
import org.protrack.workflow.StatusDef
import org.protrack.workflow.StatusKey
import org.protrack.workflow.TransitionDef
import org.protrack.workflow.TransitionKey
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.WorkflowTestModels
import java.time.Duration
import java.util.UUID
import kotlin.random.Random

/** Modelle für die Prüfung von BPMN hin und zurück. */
object RandomWorkflows {
    private val nasty =
        listOf(
            "<",
            ">",
            "&",
            "\"",
            "'",
            "\n",
            "\r",
            "\r\n",
            "\t",
            " ",
            "  ",
            "ä",
            "ß",
            "€",
            "😀",
            "]]>",
            "<!--",
            "&lt;",
            "&#10;",
            "\${x}",
            "#{y}",
            "\\",
            "\u007f",
            "\u0085",
            "\u2028",
            "\ufffd",
            "</protrack:status>",
            "xmlns=",
            "a",
            "Z",
            "0",
        )

    /** Erfüllt alle Regeln aus Spec 6.1; Reihenfolge, Namen, Bedingungen und Timer sind zufällig. */
    fun valid(random: Random): WorkflowModel {
        val openCount = random.nextInt(1, 9)
        val open = (0 until openCount).map { status(random, "o${it}_${random.nextInt(100)}", false) }
        val ends = (0 until random.nextInt(1, 4)).map { status(random, "e$it", true) }
        val transitions = mutableListOf<TransitionDef>()

        fun add(
            from: StatusDef,
            to: StatusDef,
        ) {
            transitions += transition(random, "t${transitions.size}", from.key, to.key)
        }
        (1 until openCount).forEach { add(open[random.nextInt(it)], open[it]) }
        ends.forEach { add(open.random(random), it) }
        open.forEach { add(it, ends.random(random)) }
        repeat(random.nextInt(10)) {
            val from = open.random(random)
            add(from, (open + ends - from).random(random))
        }
        return model(open.first().key, (open + ends).shuffled(random), transitions.shuffled(random), random.nextInt(1, 1000))
    }

    /**
     * 50 Status, 200 Übergänge, jeder Text so lang wie erlaubt. [nameUnit] füllt die Namen, [literalUnit] die Bedingungen, am
     * besten mit Zeichen, die in XML viel Platz brauchen.
     */
    fun largest(
        nameUnit: String,
        literalUnit: Char,
    ): WorkflowModel {
        val name = nameUnit.repeat(100)
        val condition = "field.a == '" + literalUnit.toString().repeat(487) + "'"
        val key = "k".repeat(36)
        val statuses =
            (0 until 50).map {
                val isEnd = it == 49
                val category = if (isEnd) StatusCategory.DONE else StatusCategory.IN_PROGRESS
                StatusDef(UUID.randomUUID(), StatusKey("$key$it"), category, isEnd, name)
            }
        val transitions =
            (0 until 200).map {
                val from = it % 49
                TransitionDef(TransitionKey("$key$it"), statuses[from].key, statuses[from + 1].key, condition, name = name)
            }
        return model(statuses.first().key, statuses, transitions, Int.MAX_VALUE)
    }

    /** Das Beispielmodell; alle Namen sind [name], jede vorhandene Bedingung ist [condition]. */
    fun withTexts(
        name: String,
        condition: String,
    ): WorkflowModel {
        val m = WorkflowTestModels.withTimer(WorkflowTestModels.simple())
        return m.copy(
            statuses = m.statuses.map { it.copy(name = name) },
            transitions = m.transitions.map { it.copy(name = name, condition = it.condition?.let { condition }) },
        )
    }

    fun model(
        initial: StatusKey,
        statuses: List<StatusDef>,
        transitions: List<TransitionDef>,
        version: Int,
    ) = WorkflowModel(UUID.randomUUID(), UUID.randomUUID(), version, initial, statuses, transitions)

    private fun status(
        random: Random,
        key: String,
        isEnd: Boolean,
    ): StatusDef {
        val category = if (isEnd) StatusCategory.DONE else listOf(StatusCategory.OPEN, StatusCategory.IN_PROGRESS).random(random)
        return StatusDef(UUID.randomUUID(), StatusKey(key), category, isEnd, text(random))
    }

    private fun transition(
        random: Random,
        key: String,
        from: StatusKey,
        to: StatusKey,
    ): TransitionDef {
        val kind = random.nextInt(4)
        return TransitionDef(
            TransitionKey(key),
            from,
            to,
            condition = if (kind == 0) "field.x == '${text(random)}'" else null,
            timerAfter = if (kind == 1) Duration.ofSeconds(random.nextLong(1, 10_000_000), random.nextLong(0, 1_000_000_000)) else null,
            name = text(random),
        )
    }

    private fun text(random: Random): String = "n" + (0 until random.nextInt(6)).joinToString("") { nasty.random(random) }
}
