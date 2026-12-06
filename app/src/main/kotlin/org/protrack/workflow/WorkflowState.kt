package org.protrack.workflow

import java.util.UUID

enum class RuntimeVariant { A_ALWAYS_ENGINE, B_ENGINE_ON_DEMAND }

data class WorkflowState(
    val workItemId: UUID,
    val status: StatusDef,
    val definitionVersionId: UUID,
    val processInstanceId: String?,
    val revision: Long,
)
