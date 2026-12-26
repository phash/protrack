package org.protrack.query.internal

import org.postgresql.PGStatement
import org.protrack.common.SqlFragment
import org.springframework.jdbc.core.ArgumentPreparedStatementSetter
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.core.PreparedStatementCreator
import org.springframework.jdbc.core.RowMapper
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource
import org.springframework.jdbc.core.namedparam.NamedParameterUtils
import org.springframework.jdbc.core.support.AbstractSqlTypeValue
import java.sql.Connection

/**
 * Führt [query] ohne serverseitig vorbereitete Anweisung aus (ADR 0008): PostgreSQL plant jede Ausführung mit ihren Werten. Eine
 * vorbereitete könnte nach fünf Ausführungen einen Plan behalten, der weder Projekt noch Suchwort kennt.
 */
internal fun <T> JdbcTemplate.queryUnprepared(
    query: SqlFragment,
    mapper: RowMapper<T>,
): List<T> {
    val source = MapSqlParameterSource(query.params)
    val parsed = NamedParameterUtils.parseSqlStatement(query.sql)
    val sql = NamedParameterUtils.substituteNamedParameters(parsed, source)
    val values = NamedParameterUtils.buildValueArray(parsed, source, null)
    val creator =
        PreparedStatementCreator { connection ->
            connection.prepareStatement(sql).also {
                it.unwrap(PGStatement::class.java).prepareThreshold = 0
                ArgumentPreparedStatementSetter(values).setValues(it)
            }
        }
    return query(creator, mapper)
}

/** [values] als ein Parameter vom Typ `[type][]`; so hängt der Text der Anweisung nicht an der Zahl der Werte. */
internal class SqlArray(
    private val type: String,
    private val values: List<Any>,
) : AbstractSqlTypeValue() {
    override fun createTypeValue(
        con: Connection,
        sqlType: Int,
        typeName: String?,
    ): Any = con.createArrayOf(type, values.toTypedArray())
}
