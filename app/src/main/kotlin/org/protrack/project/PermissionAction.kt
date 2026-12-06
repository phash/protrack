package org.protrack.project

/** Die 13 Aktionen aus Konzept 9; [key] ist der Wert in `role_permission.action`. */
enum class PermissionAction(
    val key: String,
) {
    VIEW("view"),
    CREATE("create"),
    EDIT("edit"),
    TRANSITION("transition"),
    APPROVE("approve"),
    PLAN("plan"),
    SET_BASELINE("set_baseline"),
    CLOSE_VERSION("close_version"),
    PUBLISH_RELEASE("publish_release"),
    DEPLOY_WORKFLOW("deploy_workflow"),
    START_MIGRATION("start_migration"),
    APPROVE_PLUGIN("approve_plugin"),
    ADMINISTER("administer"),
}
