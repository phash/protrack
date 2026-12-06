package org.protrack.planning.core

import java.time.Instant
import java.util.UUID

/** Art einer Abhängigkeit; Stufe 0 rechnet nur Ende-Anfang ([FS]). */
enum class DependencyType { FS, SS, FF, SF }

/** Aufgabe des Netzes; Dauer in Arbeitsminuten, 0 ist ein Meilenstein. */
data class PlanTask(
    val id: UUID,
    val durationMin: Long,
)

/** Abhängigkeit zwischen zwei Aufgaben; Versatz in Arbeitsminuten. */
data class PlanDependency(
    val predecessor: UUID,
    val successor: UUID,
    val type: DependencyType = DependencyType.FS,
    val lagMin: Long = 0,
)

data class PlanInput(
    val calendar: ProjectCalendar,
    val projectStart: Instant,
    /** Bezugspunkt der Rückwärtsrechnung; null = errechnetes Projektende. */
    val projectEnd: Instant? = null,
    val tasks: List<PlanTask>,
    val dependencies: List<PlanDependency>,
)

data class PlannedTask(
    val id: UUID,
    val start: Instant,
    val end: Instant,
    val lateStart: Instant,
    val lateEnd: Instant,
    /** Gesamtpuffer in Arbeitsminuten, negativ bei Konflikt mit dem Projektende. */
    val totalFloatMin: Long,
    val critical: Boolean,
)

sealed interface PlanResult {
    data class Planned(
        val tasks: List<PlannedTask>,
        val projectEnd: Instant,
    ) : PlanResult

    data class Cycle(
        val path: List<UUID>,
    ) : PlanResult

    data class Invalid(
        val reason: Reason,
        val taskId: UUID?,
    ) : PlanResult {
        enum class Reason {
            UNKNOWN_TASK,
            DUPLICATE_TASK,
            NEGATIVE_DURATION,
            NEGATIVE_LAG,
            CALENDAR_WITHOUT_WORK_TIME,
            UNSUPPORTED_DEPENDENCY_TYPE,
        }
    }
}
