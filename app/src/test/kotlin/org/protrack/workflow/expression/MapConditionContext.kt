package org.protrack.workflow.expression

import java.time.Instant
import java.time.ZoneId

/** Test double: field(name) = fields[name], hasRole(key) = key in roles. */
class MapConditionContext(
    private val fields: Map<String, Any?> = emptyMap(),
    private val roles: Set<String> = emptySet(),
    override val now: Instant = Instant.parse("2026-12-04T11:00:00Z"),
    override val zone: ZoneId = ZoneId.of("Europe/Berlin"),
) : ConditionContext {
    override fun field(name: String): Any? = fields[name]

    override fun hasRole(roleKey: String): Boolean = roleKey in roles
}
