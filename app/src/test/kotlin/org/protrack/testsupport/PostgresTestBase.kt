package org.protrack.testsupport

import org.junit.jupiter.api.Tag
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.testcontainers.postgresql.PostgreSQLContainer
import javax.sql.DataSource

@SpringBootTest
@Import(PostgresContainerConfig::class)
@Tag("integration")
abstract class PostgresTestBase {
    @Autowired protected lateinit var jdbc: JdbcClient

    @Autowired protected lateinit var dataSource: DataSource

    @Autowired protected lateinit var postgres: PostgreSQLContainer
}
