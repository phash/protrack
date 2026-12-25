package org.protrack.testsupport

import org.assertj.core.api.Assertions.assertThat
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Führt [first] in einer Transaktion aus, startet [second] in einem anderen Thread und schreibt die erste erst fest, wenn
 * die zweite nachweislich auf eine Sperre wartet. Wartet sie nicht, scheitert der Test.
 */
fun <T> whileOpen(
    transactions: PlatformTransactionManager,
    jdbc: JdbcClient,
    first: () -> Unit,
    second: () -> T,
): T =
    Executors.newSingleThreadExecutor().use { pool ->
        val waiting =
            TransactionTemplate(transactions).execute {
                first()
                val future = pool.submit(Callable { second() })
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20)
                while (!someoneWaitsForMe(jdbc)) {
                    assertThat(System.nanoTime()).`as`("zweite Transaktion wartet auf eine Sperre").isLessThan(deadline)
                    Thread.sleep(20)
                }
                future
            }!!
        waiting.get(30, TimeUnit.SECONDS)
    }

private fun someoneWaitsForMe(jdbc: JdbcClient) =
    jdbc
        .sql("SELECT EXISTS (SELECT 1 FROM pg_locks l WHERE NOT l.granted AND pg_backend_pid() = ANY (pg_blocking_pids(l.pid)))")
        .query(Boolean::class.java)
        .single()
