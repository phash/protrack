package org.protrack.query.internal

import com.zaxxer.hikari.HikariDataSource
import org.protrack.query.QueryException
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import javax.sql.DataSource

/** Grenzen der Ausführung (Spec S1-5 5.6). [nanoTime] misst [time]; Tests ersetzen es. */
class SearchLimits(
    val perServer: Int,
    val perAccount: Int = 3,
    val wait: Duration = Duration.ofSeconds(1),
    val time: Duration = Duration.ofSeconds(5),
    val nanoTime: () -> Long = System::nanoTime,
)

@Configuration(proxyBeanMethods = false)
class SearchConfig {
    /** Die andere Hälfte des Pools bleibt für Anmelden und Schreiben. */
    @Bean
    fun searchLimits(dataSource: DataSource) =
        SearchLimits(perServer = (dataSource.unwrap(HikariDataSource::class.java).maximumPoolSize / 2).coerceAtLeast(1))

    @Bean
    fun searchSlots(limits: SearchLimits) = SearchSlots(limits)
}

/** Plätze für Abfragen je Konto und je Server. Wer wartet, belegt noch keine Verbindung und keinen Platz des Servers. */
class SearchSlots(
    private val limits: SearchLimits,
) {
    private class Account(
        val slots: Semaphore,
    ) {
        /** Laufende und wartende Abfragen; nur innerhalb von [ConcurrentHashMap.compute] geändert. */
        var users = 0
    }

    private val server = Semaphore(limits.perServer, true)
    private val accounts = ConcurrentHashMap<UUID, Account>()

    /** Konten, die gerade abfragen oder warten. */
    val knownAccounts get() = accounts.size

    /** Führt [block] mit beiden Plätzen aus; `query.tooMany` 429, wenn sie nach [SearchLimits.wait] zusammen nicht frei sind. */
    fun <T> use(
        accountId: UUID,
        block: () -> T,
    ): T {
        val deadline = System.nanoTime() + limits.wait.toNanos()
        val account =
            accounts.compute(accountId) { _, known -> (known ?: Account(Semaphore(limits.perAccount, true))).also { it.users++ } }!!
        try {
            return holding(account.slots, deadline) { holding(server, deadline, block) }
        } finally {
            accounts.computeIfPresent(accountId) { _, known -> known.takeIf { --it.users > 0 } }
        }
    }

    private fun <T> holding(
        slots: Semaphore,
        deadline: Long,
        block: () -> T,
    ): T {
        val free =
            try {
                slots.tryAcquire(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                false
            }
        if (!free) throw QueryException("query.tooMany", 429)
        try {
            return block()
        } finally {
            slots.release()
        }
    }
}
