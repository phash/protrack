package org.protrack.workflow.internal

import org.springframework.beans.factory.config.BeanFactoryPostProcessor
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory
import org.springframework.stereotype.Component

/**
 * Lässt Flyway vor der Schema-Migration der Engine laufen: Die Bean-Definition
 * `processEngine` hängt von `flywayInitializer` ab.
 */
@Component
class EngineAfterFlywayPostProcessor : BeanFactoryPostProcessor {
    override fun postProcessBeanFactory(beanFactory: ConfigurableListableBeanFactory) {
        check(beanFactory.containsBeanDefinition(PROCESS_ENGINE) && beanFactory.containsBeanDefinition(FLYWAY_INITIALIZER)) {
            "processEngine or flywayInitializer bean definition missing"
        }
        val definition = beanFactory.getBeanDefinition(PROCESS_ENGINE)
        val dependsOn = definition.dependsOn.orEmpty().toList() + FLYWAY_INITIALIZER
        definition.setDependsOn(*dependsOn.toTypedArray())
    }

    private companion object {
        const val PROCESS_ENGINE = "processEngine"
        const val FLYWAY_INITIALIZER = "flywayInitializer"
    }
}
