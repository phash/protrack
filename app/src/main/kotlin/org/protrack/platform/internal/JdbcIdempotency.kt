package org.protrack.platform.internal

import org.protrack.common.ActorKind
import org.protrack.common.http.RequestException
import org.protrack.common.http.invalidRequest
import org.protrack.platform.Idempotency
import org.protrack.platform.Outcome
import org.protrack.platform.PostRequest
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

/**
 * Schlüssel in `idempotency_key` (Spec S1-7 4.5). Reihenfolge der Sperren in der Transaktion:
 *
 * 1. Eine Sperre auf den Schlüssel, vor allen anderen und ohne zu warten: Wer wartete, hielte eine Verbindung des Pools. Sie endet mit der
 *    Transaktion, also erst, wenn deren Zeile zu sehen ist.
 * 2. Die Sperren der Dienste in `perform`.
 * 3. Die eigene Zeile, danach bis zu 100 abgelaufene fremde, gesperrte ausgelassen. Nur in dieser Folge kann sich niemand verklemmen: Wer
 *    eine fremde Zeile löscht, wartet auf nichts mehr. Eine eigene abgelaufene, die gerade jemand löscht, ist mit dessen Commit frei.
 */
@Repository
internal class JdbcIdempotency(
    private val jdbc: JdbcClient,
    transactions: PlatformTransactionManager,
) : Idempotency {
    private val transaction = TransactionTemplate(transactions)

    /** Ein Schlüssel seines Besitzers; der Klartext bleibt in [keyOf]. */
    private class Slot(
        val ownerKind: String,
        val ownerId: UUID,
        val keyHash: ByteArray,
    )

    private class Stored(
        val fingerprint: ByteArray,
        val status: Int,
        val result: String,
    )

    override fun <T : Any> post(
        request: PostRequest,
        status: HttpStatus,
        perform: () -> T,
        reference: (T) -> String,
        reread: (String) -> T,
    ): Outcome<T> {
        val slot = slotOf(request) ?: return Outcome(perform(), status, isReplay = false)
        val fingerprint = RequestFingerprint().of(request)
        val (value, stored) =
            transaction.execute {
                hold(slot)
                // Eine eigene Anweisung nach der Sperre: Nur sie sieht, was der vorige Aufruf eben festschrieb.
                val stored = find(slot)
                if (stored != null) null to stored else perform().also { store(slot, fingerprint, status, reference(it)) } to null
            }
        if (value != null) return Outcome(value, status, isReplay = false)
        if (!stored!!.fingerprint.contentEquals(fingerprint)) throw RequestException("request.idempotencyKeyReused", 422)
        // Erst nach der Transaktion: Das Lesen beginnt seine eigene, mit einem Stand für alles.
        return Outcome(reread(stored.result), HttpStatus.valueOf(stored.status), isReplay = true)
    }

    /** null = ein Mensch ohne Schlüssel. */
    private fun slotOf(request: PostRequest): Slot? {
        val isAgent = request.actor.kind == ActorKind.AGENT
        val key = keyOf(request)
        if (key == null) {
            if (isAgent) throw RequestException("request.idempotencyKeyRequired", 400)
            return null
        }
        val owner = requireNotNull(if (isAgent) request.actor.tokenId else request.actor.principalId) { "The system has no keys" }
        return Slot(request.actor.kind.key, owner, sha256(key.toByteArray()))
    }

    private fun keyOf(request: PostRequest): String? {
        val values = request.headers[HEADER].orEmpty()
        if (values.isEmpty()) return null
        return values.singleOrNull()?.takeIf { it.length in 1..MAX_KEY && it.all { char -> char in ' '..'~' } } ?: throw invalidRequest()
    }

    /** Treffen sich zwei verschiedene Schlüssel auf derselben Zahl, bekommt einer 409 und wiederholt; falsch wird nichts. */
    private fun hold(slot: Slot) {
        val number = ByteBuffer.wrap(sha256("${slot.ownerKind} ${slot.ownerId} ".toByteArray() + slot.keyHash)).getLong()
        val isFree =
            jdbc
                .sql("SELECT pg_try_advisory_xact_lock(:number)")
                .param("number", number)
                .query(Boolean::class.java)
                .single()
        if (!isFree) throw inProgress()
    }

    private fun find(slot: Slot): Stored? =
        jdbc
            .sql(
                """
                SELECT fingerprint, status, result FROM idempotency_key
                 WHERE owner_kind = :ownerKind AND owner_id = :ownerId AND key_hash = :keyHash AND expires_at > statement_timestamp()
                """.trimIndent(),
            ).of(slot)
            .query { rs, _ -> Stored(rs.getBytes("fingerprint"), rs.getInt("status"), rs.getString("result")) }
            .optional()
            .orElse(null)

    private fun store(
        slot: Slot,
        fingerprint: ByteArray,
        status: HttpStatus,
        result: String,
    ) {
        val written =
            jdbc
                .sql(
                    """
                    INSERT INTO idempotency_key (owner_kind, owner_id, key_hash, fingerprint, status, result, expires_at)
                    VALUES (:ownerKind, :ownerId, :keyHash, :fingerprint, :status, :result, statement_timestamp() + interval '24 hours')
                    ON CONFLICT (owner_kind, owner_id, key_hash) DO UPDATE
                       SET fingerprint = excluded.fingerprint, status = excluded.status, result = excluded.result,
                           expires_at = excluded.expires_at
                     WHERE idempotency_key.expires_at <= statement_timestamp()
                    """.trimIndent(),
                ).of(slot)
                .param("fingerprint", fingerprint)
                .param("status", status.value())
                .param("result", result)
                .update()
        // Nur wenn jemand an der Sperre vorbei schrieb: Dessen Zeile gilt, und alles von hier wird zurückgerollt.
        if (written == 0) throw inProgress()
        jdbc
            .sql(
                """
                WITH expired AS MATERIALIZED (
                    SELECT owner_kind, owner_id, key_hash FROM idempotency_key
                     WHERE expires_at <= statement_timestamp()
                     ORDER BY expires_at
                     LIMIT $MAX_REMOVED
                       FOR UPDATE SKIP LOCKED
                )
                DELETE FROM idempotency_key k USING expired e
                 WHERE k.owner_kind = e.owner_kind AND k.owner_id = e.owner_id AND k.key_hash = e.key_hash
                """.trimIndent(),
            ).update()
    }

    private fun JdbcClient.StatementSpec.of(slot: Slot) =
        param("ownerKind", slot.ownerKind).param("ownerId", slot.ownerId).param("keyHash", slot.keyHash)

    private fun inProgress() = RequestException("request.idempotencyKeyInProgress", 409, retryAfterSeconds = 1)

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)

    private companion object {
        const val HEADER = "Idempotency-Key"
        const val MAX_KEY = 200
        const val MAX_REMOVED = 100
    }
}
