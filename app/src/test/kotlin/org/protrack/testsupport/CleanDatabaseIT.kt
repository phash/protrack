package org.protrack.testsupport

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestMethodOrder

@TestMethodOrder(MethodOrderer.MethodName::class)
class CleanDatabaseIT : PostgresTestBase() {
    @Test fun `a first test inserts a user`() {
        data.user("same")
    }

    @Test fun `b second test starts with empty tables`() {
        assertThat(jdbc.sql("SELECT count(*) FROM app_user").query(Long::class.java).single()).isZero()
        data.user("same")
    }

    @Test fun `c engine tables and flyway history survive cleaning`() {
        assertThat(jdbc.sql("SELECT count(*) FROM flyway_schema_history").query(Long::class.java).single()).isPositive()
        assertThat(jdbc.sql("SELECT count(*) FROM act_ge_property").query(Long::class.java).single()).isPositive()
    }
}
