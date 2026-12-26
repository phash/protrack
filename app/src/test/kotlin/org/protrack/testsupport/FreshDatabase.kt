package org.protrack.testsupport

import org.flywaydb.core.Flyway
import org.protrack.common.UuidV7
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.postgresql.PostgreSQLContainer
import java.sql.Connection

/**
 * Eigene leere Datenbank im selben Container, für Startdaten und Abbruchregeln von Migrationen: `cleanDatabase()` leert in der
 * gemeinsamen Datenbank vor jedem Test alle Tabellen.
 */
class FreshDatabase private constructor(
    private val dataSource: DriverManagerDataSource,
) {
    val jdbc: JdbcClient = JdbcClient.create(dataSource)

    /** Eigene Verbindung für einen Test mit einer offenen Transaktion; der Aufrufer schließt sie. */
    fun connect(): Connection = dataSource.connection

    /** Wendet die Migrationen bis einschließlich [target] an; ohne Angabe alle. */
    fun migrate(target: String = "latest") {
        Flyway
            .configure()
            .dataSource(dataSource)
            .locations("classpath:db/migration")
            .target(target)
            .load()
            .migrate()
    }

    companion object {
        /** Legt die Datenbank über [admin] an, ruft [block] und löscht sie wieder; migriert wird erst in [block]. */
        fun <T> use(
            admin: JdbcClient,
            postgres: PostgreSQLContainer,
            block: (FreshDatabase) -> T,
        ): T {
            val name = "seed_check_" + UuidV7.generate().toString().takeLast(12)
            admin.sql("CREATE DATABASE $name").update()
            try {
                val url = "jdbc:postgresql://${postgres.host}:${postgres.getMappedPort(5432)}/$name"
                return block(FreshDatabase(DriverManagerDataSource(url, postgres.username, postgres.password)))
            } finally {
                admin.sql("DROP DATABASE $name WITH (FORCE)").update()
            }
        }
    }
}
