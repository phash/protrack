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
}
