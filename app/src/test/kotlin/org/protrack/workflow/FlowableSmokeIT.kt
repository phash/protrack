package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.flowable.engine.HistoryService
import org.flowable.engine.ProcessEngine
import org.flowable.engine.RepositoryService
import org.flowable.engine.RuntimeService
import org.flowable.engine.TaskService
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationContext
import org.springframework.context.ConfigurableApplicationContext

class FlowableSmokeIT : PostgresTestBase() {
    @Autowired private lateinit var context: ApplicationContext

    @Autowired private lateinit var engine: ProcessEngine

    @Autowired private lateinit var repositoryService: RepositoryService

    @Autowired private lateinit var runtimeService: RuntimeService

    @Autowired private lateinit var taskService: TaskService

    @Autowired private lateinit var historyService: HistoryService

    @Test
    fun `engine runs on JDK 25 against the PostgreSQL of the catalog`() {
        assertThat(Runtime.version().feature()).isEqualTo(25)
        val expected = System.getProperty("protrack.postgres.image").removePrefix("postgres:")
        val serverVersion = jdbc.sql("SHOW server_version").query(String::class.java).single()
        assertThat(serverVersion).startsWith(expected)
        val schemaVersion =
            jdbc
                .sql("SELECT value_ FROM act_ge_property WHERE name_ = 'schema.version'")
                .query(String::class.java)
                .single()
        assertThat(schemaVersion).startsWith("8.0.0")
    }

    @Test
    fun `history level is none`() {
        // Spring Boot setzt historyLevel, nicht history (Aufgabe 3, Schritt 1).
        assertThat(engine.processEngineConfiguration.historyLevel.key).isEqualTo("none")
    }

    @Test
    fun `only the process engine is active`() {
        for (name in listOf("idmEngine", "cmmnEngine", "dmnEngine", "eventRegistryEngine", "appEngine")) {
            assertThat(context.containsBean(name)).describedAs(name).isFalse()
        }
    }

    @Test
    fun `flyway runs before the engine migrates its schema`() {
        val beanFactory = (context as ConfigurableApplicationContext).beanFactory
        assertThat(beanFactory.getBeanDefinition("processEngine").dependsOn.orEmpty()).contains("flywayInitializer")
        assertThat(context.containsBean("flywayInitializer")).isTrue()
    }

    @Test
    fun `flyway history contains no engine tables`() {
        val scripts = jdbc.sql("SELECT script FROM flyway_schema_history").query(String::class.java).list()
        assertThat(scripts).noneMatch { it.orEmpty().contains("act_") || it.orEmpty().contains("flw_") }
    }

    @Test
    fun `process with one user task runs to its end with one execution and one task and no history`() {
        repositoryService.createDeployment().addClasspathResource("bpmn/smoke.bpmn20.xml").deploy()
        val instance = runtimeService.startProcessInstanceByKey("smoke")

        val tasks = taskService.createTaskQuery().processInstanceId(instance.id).list()
        assertThat(tasks).hasSize(1)
        assertThat(tasks.single().taskDefinitionKey).isEqualTo("status_open")
        // Prozessinstanz plus eine Kind-Execution am Task
        assertThat(
            runtimeService
                .createExecutionQuery()
                .processInstanceId(instance.id)
                .onlyChildExecutions()
                .count(),
        ).isEqualTo(1)
        assertThat(jdbc.sql("SELECT count(*) FROM act_ru_identitylink").query(Long::class.java).single()).isZero()
        assertThat(jdbc.sql("SELECT count(*) FROM act_ru_variable").query(Long::class.java).single()).isZero()

        taskService.complete(tasks.single().id)

        assertThat(runtimeService.createProcessInstanceQuery().processInstanceId(instance.id).count()).isZero()
        assertThat(historyService.createHistoricProcessInstanceQuery().count()).isZero()
        assertThat(historyService.createHistoricTaskInstanceQuery().count()).isZero()
    }
}
