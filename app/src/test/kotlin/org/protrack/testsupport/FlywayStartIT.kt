package org.protrack.testsupport

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class FlywayStartIT : PostgresTestBase() {
    @Test
    fun `server is the PostgreSQL of the catalog`() {
        val expected = System.getProperty("protrack.postgres.image").removePrefix("postgres:")
        assertThat(expected).matches("\\d+\\.\\d+")
        val serverVersion = jdbc.sql("SHOW server_version").query(String::class.java).single()
        assertThat(serverVersion).startsWith(expected)
    }

    @Test
    fun `flyway applied migration 0001 from a module folder`() {
        val versions =
            jdbc
                .sql("SELECT version FROM flyway_schema_history WHERE success")
                .query(String::class.java)
                .list()
        assertThat(versions).contains("0001")
    }

    @Test
    fun `ltree extension is installed`() {
        val extensions = jdbc.sql("SELECT extname FROM pg_extension").query(String::class.java).list()
        assertThat(extensions).contains("ltree")
    }
}
