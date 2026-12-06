package org.protrack.common

data class SqlFragment(
    val sql: String,
    val params: Map<String, Any?>,
)
