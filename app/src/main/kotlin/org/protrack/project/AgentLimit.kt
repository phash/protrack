package org.protrack.project

/** Agentengrenze (Spec S1-1b 7.3); [key] ist der Wert in der Datenbank. Vorgabe überall [OFF]. */
enum class AgentLimitMode(
    val key: String,
) {
    OFF("off"),
    READ("read"),
    READ_WRITE("read_write"),
    ;

    companion object {
        private val byKey = entries.associateBy { it.key }

        /** Modus zum Schlüssel oder null, wenn es keinen gibt. */
        fun fromKey(key: String): AgentLimitMode? = byKey[key]
    }
}

/**
 * Wirksame Agentengrenze eines Projekts. [actions] null bedeutet alle Aktionen wie im Token; sonst nur Aktionen außerhalb der
 * harten Sperre ([PermissionAction.agentBlocked]) und nur bei [AgentLimitMode.READ_WRITE].
 */
data class AgentLimit(
    val mode: AgentLimitMode,
    val actions: Set<PermissionAction>?,
)
