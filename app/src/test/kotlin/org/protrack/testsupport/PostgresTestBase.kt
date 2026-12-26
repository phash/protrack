package org.protrack.testsupport

import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.context.annotation.Import
import org.springframework.jdbc.core.simple.JdbcClient
import org.testcontainers.postgresql.PostgreSQLContainer
import javax.sql.DataSource

@SpringBootTest
@Import(PostgresContainerConfig::class, ApiContractConfig::class)
@Tag("integration")
abstract class PostgresTestBase {
    @Autowired protected lateinit var jdbc: JdbcClient

    @Autowired protected lateinit var dataSource: DataSource

    @Autowired protected lateinit var postgres: PostgreSQLContainer

    protected val data: TestData by lazy { TestData(jdbc) }

    /**
     * Leert vor jedem Test alle Tabellen in public außer act_*, flw_* und flyway_schema_history (TRUNCATE … CASCADE) und legt die
     * Vorgabe „Einfach“ wieder an, ohne die kein Ticket einen Ablauf bekäme.
     */
    @BeforeEach
    fun cleanDatabase() {
        val tables =
            jdbc
                .sql(
                    """
                    SELECT quote_ident(tablename) FROM pg_tables
                    WHERE schemaname = 'public'
                      AND tablename NOT LIKE 'act\_%' AND tablename NOT LIKE 'flw\_%' AND tablename <> 'flyway_schema_history'
                    """.trimIndent(),
                ).query(String::class.java)
                .list()
        if (tables.isNotEmpty()) jdbc.sql("TRUNCATE ${tables.joinToString(", ")} CASCADE").update()
        data.defaultWorkflow()
    }
}
