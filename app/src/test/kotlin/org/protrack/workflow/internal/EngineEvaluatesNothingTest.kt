package org.protrack.workflow.internal

import org.assertj.core.api.Assertions.assertThat
import org.flowable.engine.RepositoryService
import org.flowable.engine.RuntimeService
import org.flowable.engine.TaskService
import org.flowable.spring.SpringProcessEngineConfiguration
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.context.annotation.Bean
import org.springframework.test.context.TestPropertySource
import java.util.concurrent.atomic.AtomicInteger

class ExpressionProbe {
    val calls = AtomicInteger()

    fun touch(): Boolean {
        calls.incrementAndGet()
        return true
    }
}

/** The engine evaluates no expression of a deployed process itself (concept 5.2, S0-7). */
@TestPropertySource(properties = ["protrack.workflow.runtime=a", "flowable.async-executor-activate=false"])
class EngineEvaluatesNothingTest : PostgresTestBase() {
    @TestConfiguration
    class ProbeConfig {
        @Bean fun expressionProbe() = ExpressionProbe()
    }

    @Autowired private lateinit var probe: ExpressionProbe

    @Autowired private lateinit var repositoryService: RepositoryService

    @Autowired private lateinit var runtimeService: RuntimeService

    @Autowired private lateinit var taskService: TaskService

    @Autowired private lateinit var processEngineConfiguration: SpringProcessEngineConfiguration

    @ParameterizedTest
    @ValueSource(strings = ["condition", "taskName", "assignee", "timerDuration", "executionListener"])
    fun `an expression at any place of a deployed process is never evaluated`(place: String) {
        probe.calls.set(0)
        val xml = hostileBpmn(place)
        runCatching {
            repositoryService
                .createDeployment()
                .addString("hostile_$place.bpmn20.xml", xml)
                .deploy()
            val pi = runtimeService.startProcessInstanceByKey("hostile_$place")
            taskService
                .createTaskQuery()
                .processInstanceId(pi.id)
                .list()
                .forEach { taskService.complete(it.id) }
        }
        assertThat(probe.calls.get()).isEqualTo(0)
    }

    @Test fun `the engine uses the ProTrack expression manager and knows no beans`() {
        assertThat(processEngineConfiguration.expressionManager).isInstanceOf(ProTrackExpressionManager::class.java)
        assertThat(processEngineConfiguration.beans).isEmpty()
    }

    /** Valid BPMN with `${expressionProbe.touch()}` at the given place: start event, one user task, end event. */
    private fun hostileBpmn(place: String): String {
        val probeCall = "\${expressionProbe.touch()}"
        val taskName = if (place == "taskName") probeCall else "status_open"
        val assignee = if (place == "assignee") """ flowable:assignee="$probeCall"""" else ""
        val listener =
            if (place == "executionListener") {
                """<extensionElements><flowable:executionListener event="start" expression="$probeCall" /></extensionElements>"""
            } else {
                ""
            }
        val condition =
            if (place == "condition") {
                """<conditionExpression xsi:type="tFormalExpression"><![CDATA[$probeCall]]></conditionExpression>"""
            } else {
                ""
            }
        val timer =
            if (place == "timerDuration") {
                """
                <boundaryEvent id="timer" attachedToRef="status_open" cancelActivity="true">
                  <timerEventDefinition><timeDuration>$probeCall</timeDuration></timerEventDefinition>
                </boundaryEvent>
                <sequenceFlow id="flow_timer_to_end" sourceRef="timer" targetRef="end" />
                """
            } else {
                ""
            }
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <definitions xmlns="http://www.omg.org/spec/BPMN/20100524/MODEL"
                         xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance"
                         xmlns:flowable="http://flowable.org/bpmn"
                         targetNamespace="http://protrack.org/bpmn/hostile">
              <process id="hostile_$place" name="hostile_$place" isExecutable="true">
                <startEvent id="start" />
                <sequenceFlow id="flow_start_to_open" sourceRef="start" targetRef="status_open" />
                <userTask id="status_open" name="$taskName"$assignee>$listener</userTask>
                <sequenceFlow id="flow_open_to_end" sourceRef="status_open" targetRef="end">$condition</sequenceFlow>
                $timer
                <endEvent id="end" />
              </process>
            </definitions>
            """.trimIndent()
    }
}
