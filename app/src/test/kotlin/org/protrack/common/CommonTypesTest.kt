package org.protrack.common

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

class CommonTypesTest {
    @Test
    fun `revision conflict carries resource id and expected revision`() {
        val id = UUID.randomUUID()
        val exception = RevisionConflictException("work_item_workflow", id, 3)

        assertThat(exception).isInstanceOf(RuntimeException::class.java)
        assertThat(exception.resource).isEqualTo("work_item_workflow")
        assertThat(exception.id).isEqualTo(id)
        assertThat(exception.expected).isEqualTo(3L)
    }

    @Test
    fun `sql fragment is a value`() {
        assertThat(SqlFragment("a = :a", mapOf("a" to 1))).isEqualTo(SqlFragment("a = :a", mapOf("a" to 1)))
    }
}
