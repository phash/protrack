package org.protrack.project

/**
 * Die 13 Aktionen aus Konzept 9; [key] ist der Wert in `permission_scheme_grant.action`. [agentBlocked] kennzeichnet die
 * harte Sperre der Agentengrenze (Spec S1-1b 7.3): Diese Aktionen stehen nie in der Aktionsliste eines Agenten; einzige
 * Quelle für Server und Oberfläche.
 */
enum class PermissionAction(
    val key: String,
    val agentBlocked: Boolean = false,
) {
    VIEW("view"),
    CREATE("create"),
    EDIT("edit"),
    TRANSITION("transition"),
    APPROVE("approve", agentBlocked = true),
    PLAN("plan"),
    SET_BASELINE("set_baseline"),
    CLOSE_VERSION("close_version"),
    PUBLISH_RELEASE("publish_release", agentBlocked = true),
    DEPLOY_WORKFLOW("deploy_workflow", agentBlocked = true),
    START_MIGRATION("start_migration", agentBlocked = true),
    APPROVE_PLUGIN("approve_plugin", agentBlocked = true),
    ADMINISTER("administer", agentBlocked = true),
    ;

    companion object {
        private val byKey = entries.associateBy { it.key }

        /** Aktion zum Schlüssel oder null, wenn es keine gibt (Groß- und Kleinschreibung zählt). */
        fun fromKey(key: String): PermissionAction? = byKey[key]
    }
}
