package org.protrack.perf

import org.protrack.ProTrackApplication
import org.protrack.query.WorkItemQueries
import org.protrack.workflow.WorkflowMigrationJob
import org.protrack.workflow.WorkflowModelRegistry
import org.protrack.workflow.WorkflowRuntime
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.support.GenericApplicationContext
import org.springframework.transaction.support.TransactionTemplate
import java.util.function.Supplier
import javax.sql.DataSource

/** Start des Spring-Kontexts für Messprogramm und Tests. dataSource = null: Datenbank aus PROTRACK_DB_*. */
class PerfContext private constructor(
    private val context: ConfigurableApplicationContext,
) : AutoCloseable {
    val dataSource: DataSource = context.getBean(DataSource::class.java)
    val runtime: WorkflowRuntime = context.getBean(WorkflowRuntime::class.java)
    val migrationJob: WorkflowMigrationJob = context.getBean(WorkflowMigrationJob::class.java)
    val registry: WorkflowModelRegistry = context.getBean(WorkflowModelRegistry::class.java)
    val tx: TransactionTemplate = context.getBean(TransactionTemplate::class.java)
    val queries: WorkItemQueries = context.getBean(WorkItemQueries::class.java)

    override fun close() = context.close()

    companion object {
        /**
         * Every property goes to SpringApplicationBuilder(ProTrackApplication).run as command line argument `--<name>=<wert>`. A given
         * DataSource is registered as bean by an ApplicationContextInitializer, so Spring Boot creates none of its own.
         */
        fun start(
            dataSource: DataSource?,
            vararg properties: String,
        ): PerfContext {
            val builder = SpringApplicationBuilder(ProTrackApplication::class.java)
            if (dataSource != null) {
                builder.initializers(
                    ApplicationContextInitializer<ConfigurableApplicationContext> { ctx ->
                        check(ctx is GenericApplicationContext) { "cannot register a DataSource in ${ctx.javaClass.name}" }
                        ctx.registerBean(DataSource::class.java, Supplier { dataSource })
                    },
                )
            }
            return PerfContext(builder.run(*properties.map { "--$it" }.toTypedArray()))
        }
    }
}
