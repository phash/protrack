package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class PermissionActionTest {
    @Test
    fun `keys are the 13 actions of the concept`() {
        assertThat(PermissionAction.entries.map { it.key }).containsExactly(
            "view",
            "create",
            "edit",
            "transition",
            "approve",
            "plan",
            "set_baseline",
            "close_version",
            "publish_release",
            "deploy_workflow",
            "start_migration",
            "approve_plugin",
            "administer",
        )
    }

    @Test
    fun `exactly the six actions of the hard limit are blocked for agents`() {
        assertThat(PermissionAction.entries.filter { it.agentBlocked }).containsExactlyInAnyOrder(
            PermissionAction.APPROVE,
            PermissionAction.PUBLISH_RELEASE,
            PermissionAction.DEPLOY_WORKFLOW,
            PermissionAction.START_MIGRATION,
            PermissionAction.APPROVE_PLUGIN,
            PermissionAction.ADMINISTER,
        )
    }

    @Test
    fun `fromKey finds every action by its key and nothing else`() {
        PermissionAction.entries.forEach { assertThat(PermissionAction.fromKey(it.key)).isEqualTo(it) }
        assertThat(PermissionAction.fromKey("delete")).isNull()
        assertThat(PermissionAction.fromKey("VIEW")).isNull()
    }
}
