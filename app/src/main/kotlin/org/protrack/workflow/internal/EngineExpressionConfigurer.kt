package org.protrack.workflow.internal

import org.flowable.spring.SpringProcessEngineConfiguration
import org.flowable.spring.boot.EngineConfigurationConfigurer
import org.springframework.stereotype.Component

/**
 * Replaces the engine's expression manager with [ProTrackExpressionManager] and hides the Spring beans from it.
 *
 * Flowable 8.0.0: `ProcessEngineConfigurationImpl.initExpressionManager()` keeps a manager that is already set, and
 * `SpringProcessEngineConfiguration.initBeans()` sets the Spring bean view only when `beans` is null.
 */
@Component
class EngineExpressionConfigurer : EngineConfigurationConfigurer<SpringProcessEngineConfiguration> {
    override fun configure(engineConfiguration: SpringProcessEngineConfiguration) {
        engineConfiguration.setExpressionManager(ProTrackExpressionManager())
        engineConfiguration.setBeans(HashMap())
    }
}
