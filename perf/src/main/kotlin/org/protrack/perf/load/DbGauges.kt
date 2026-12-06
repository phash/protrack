package org.protrack.perf.load

import org.protrack.perf.result.Gauge
import org.springframework.jdbc.core.simple.JdbcClient

/** Gauges read at the end of a run. Engine tables are all tables in schema public whose name starts with act_ or flw_. */
object DbGauges {
    /** engine.tables.rows, engine.tables.bytes, engine.tables.dead_tuple_ratio, db.total.bytes. */
    fun read(jdbc: JdbcClient): List<Gauge> {
        val tables =
            jdbc
                .sql(
                    """
                    SELECT quote_ident(c.relname) FROM pg_class c JOIN pg_namespace n ON n.oid = c.relnamespace
                     WHERE n.nspname = 'public' AND c.relkind = 'r' AND (c.relname LIKE 'act\_%' OR c.relname LIKE 'flw\_%')
                     ORDER BY c.relname
                    """.trimIndent(),
                ).query(String::class.java)
                .list()
        val rows =
            if (tables.isEmpty()) {
                0L
            } else {
                jdbc.sql("SELECT " + tables.joinToString(" + ") { "(SELECT count(*) FROM public.$it)" }).query(Long::class.java).single()
            }
        val engine =
            jdbc
                .sql(
                    """
                    SELECT coalesce(sum(pg_total_relation_size(c.oid)), 0)::float8 AS bytes,
                           (coalesce(sum(s.n_dead_tup), 0) / greatest(coalesce(sum(s.n_live_tup), 0) + coalesce(sum(s.n_dead_tup), 0), 1))::float8 AS ratio
                      FROM pg_class c
                      JOIN pg_namespace n ON n.oid = c.relnamespace
                      LEFT JOIN pg_stat_user_tables s ON s.relid = c.oid
                     WHERE n.nspname = 'public' AND c.relkind = 'r' AND (c.relname LIKE 'act\_%' OR c.relname LIKE 'flw\_%')
                    """.trimIndent(),
                ).query { rs, _ -> rs.getDouble("bytes") to rs.getDouble("ratio") }
                .single()
        val total = jdbc.sql("SELECT pg_database_size(current_database())::float8").query(Double::class.java).single()
        return listOf(
            Gauge("engine.tables.rows", "rows", rows.toDouble()),
            Gauge("engine.tables.bytes", "bytes", engine.first),
            Gauge("engine.tables.dead_tuple_ratio", "ratio", engine.second),
            Gauge("db.total.bytes", "bytes", total),
        )
    }
}
