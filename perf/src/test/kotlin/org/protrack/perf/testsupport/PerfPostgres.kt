package org.protrack.perf.testsupport

import com.zaxxer.hikari.HikariDataSource
import org.flywaydb.core.Flyway
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import org.testcontainers.utility.MountableFile
import java.nio.file.Path
import java.sql.DriverManager
import javax.sql.DataSource

/** Replaces PostgresTestBase in perf: same image (protrack.postgres.image), Flyway scripts of app. */
object PerfPostgres {
    private val NAME = Regex("^[a-z][a-z0-9_]{0,40}$")

    private val container: PostgreSQLContainer by lazy {
        val image = System.getProperty("protrack.postgres.image") ?: error("protrack.postgres.image is not set")
        PostgreSQLContainer(DockerImageName.parse(image)).also { it.start() }
    }

    data class DbAccess(
        val url: String,
        val user: String,
        val password: String,
        val dataSource: DataSource,
    )

    /** One container per test run (image from protrack.postgres.image). CREATE DATABASE <name>, then Flyway `classpath:db/migration`. */
    fun freshDatabase(name: String): DataSource = access(name).dataSource

    /** Wie freshDatabase, dazu die Zugangsdaten für einen Kindprozess. */
    fun access(name: String): DbAccess {
        require(NAME.matches(name)) { "invalid database name: '$name'" }
        DriverManager.getConnection(container.jdbcUrl, container.username, container.password).use { c ->
            c.createStatement().use { it.execute("CREATE DATABASE $name") }
        }
        val url = urlOf(name)
        Flyway
            .configure()
            .dataSource(url, container.username, container.password)
            .locations("classpath:db/migration")
            .load()
            .migrate()
        return DbAccess(url, container.username, container.password, pool(url))
    }

    /** CREATE DATABASE <name> without a Flyway run; Flyway and the engine schema are created by the Spring context (task 16). */
    fun emptyDatabase(name: String): DataSource {
        require(NAME.matches(name)) { "invalid database name: '$name'" }
        DriverManager.getConnection(container.jdbcUrl, container.username, container.password).use { c ->
            c.createStatement().use { it.execute("CREATE DATABASE $name") }
        }
        return pool(urlOf(name))
    }

    /** Runs [script] with psql inside the container against database [name] (ON_ERROR_STOP=1); exit code and stdout with stderr. */
    fun psql(
        name: String,
        script: Path,
    ): Pair<Int, String> {
        require(NAME.matches(name)) { "invalid database name: '$name'" }
        val target = "/tmp/${script.fileName}"
        container.copyFileToContainer(MountableFile.forHostPath(script), target)
        val result =
            container.execInContainer("psql", "-U", container.username, "-d", name, "-X", "-v", "ON_ERROR_STOP=1", "-f", target)
        return result.exitCode to result.stdout + result.stderr
    }

    private fun pool(url: String): HikariDataSource =
        HikariDataSource().apply {
            jdbcUrl = url
            username = container.username
            password = container.password
            // All test databases share one container (max_connections 100); idle pools must not hold connections.
            maximumPoolSize = 10
            minimumIdle = 0
            idleTimeout = 10_000
        }

    private fun urlOf(name: String): String = container.jdbcUrl.replaceFirst(Regex("/[^/?]+(\\?|$)"), "/$name$1")
}
