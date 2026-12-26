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

/**
 * Grenzen der Ausführung (Spec S1-5 5.6); [perAccountTokens] gilt für alle Tokens eines Kontos zusammen (Spec S1-7 4.4). [nanoTime] misst
 * [time]; Tests ersetzen es.
 */
class SearchLimits(
    val perServer: Int,
    val perAccount: Int = 3,
    val perAccountTokens: Int = 2,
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

/**
 * Plätze für Abfragen je Konto und je Server; Tokens eines Kontos haben eigene, damit sie seine Oberfläche nicht aufhalten. Wer wartet,
 * belegt noch keine Verbindung und keinen Platz des Servers.
 */
class SearchSlots(
    private val limits: SearchLimits,
) {
    private data class Holder(
        val accountId: UUID,
        val byToken: Boolean,
    )

    private class Account(
        val slots: Semaphore,
    ) {
        /** Laufende und wartende Abfragen; nur innerhalb von [ConcurrentHashMap.compute] geändert. */
        var users = 0
    }

    private val server = Semaphore(limits.perServer, true)
    private val accounts = ConcurrentHashMap<Holder, Account>()

    /** Konten, die gerade abfragen oder warten; Mensch und Tokens zählen getrennt. */
    val knownAccounts get() = accounts.size

    /**
     * Führt [block] mit beiden Plätzen aus, [byToken] für einen Token des Kontos; `query.tooMany` 429, wenn sie nach [SearchLimits.wait]
     * zusammen nicht frei sind.
     */
    fun <T> use(
        accountId: UUID,
        byToken: Boolean = false,
        block: () -> T,
    ): T {
        val deadline = System.nanoTime() + limits.wait.toNanos()
        val holder = Holder(accountId, byToken)
        val places = if (byToken) limits.perAccountTokens else limits.perAccount
        val account = accounts.compute(holder) { _, known -> (known ?: Account(Semaphore(places, true))).also { it.users++ } }!!
        try {
            return holding(account.slots, deadline) { holding(server, deadline, block) }
        } finally {
            accounts.computeIfPresent(holder) { _, known -> known.takeIf { --it.users > 0 } }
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
