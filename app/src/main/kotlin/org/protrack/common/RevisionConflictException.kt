package org.protrack.common

import java.util.UUID

class RevisionConflictException(
    val resource: String,
    val id: UUID,
    val expected: Long,
) : RuntimeException("Revision conflict on $resource $id: expected revision $expected")
