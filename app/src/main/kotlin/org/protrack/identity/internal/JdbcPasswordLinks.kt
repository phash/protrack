package org.protrack.identity.internal

import org.protrack.common.UuidV7
import org.protrack.identity.Account
import org.protrack.identity.AccountSecured
import org.protrack.identity.Accounts
import org.protrack.identity.IdentityException
import org.protrack.identity.IssuedLink
import org.protrack.identity.LinkInfo
import org.protrack.identity.LinkPurpose
import org.protrack.identity.PasswordLinks
import org.protrack.identity.SessionsRevoked
import org.springframework.context.ApplicationEventPublisher
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Transactional
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Clock
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Base64
import java.util.HexFormat
import java.util.UUID

@Repository
@Transactional
class JdbcPasswordLinks(
    private val jdbc: JdbcClient,
    private val accounts: Accounts,
    private val encoder: PasswordEncoder,
    private val events: ApplicationEventPublisher,
    private val clock: Clock,
) : PasswordLinks {
    private val random = SecureRandom()

    override fun issue(
        userId: UUID,
        createdBy: UUID?,
    ): IssuedLink {
        val row =
            jdbc
                .sql("SELECT status, password_hash IS NOT NULL AS has_password FROM app_user WHERE id = :id FOR NO KEY UPDATE")
                .param("id", userId)
                .query { rs, _ -> rs.getString("status") to rs.getBoolean("has_password") }
                .optional()
                .orElseThrow { IdentityException("user.notFound", 404) }
        if (row.first == "locked") throw IdentityException("user.invalidTransition", 409)
        val purpose = if (row.second) LinkPurpose.RESET else LinkPurpose.INVITE
        val now = clock.instant()
        jdbc
            .sql("UPDATE password_link SET used_at = :now WHERE user_id = :id AND used_at IS NULL")
            .param("now", utc(now))
            .param("id", userId)
            .update()
        val bytes = ByteArray(TOKEN_BYTES).also(random::nextBytes)
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
        val expiresAt = now.plus(VALIDITY)
        jdbc
            .sql(
                """
                INSERT INTO password_link (id, user_id, token_hash, purpose, expires_at, created_by)
                VALUES (:id, :userId, :hash, :purpose, :expires, :createdBy)
                """.trimIndent(),
            ).param("id", UuidV7.generate())
            .param("userId", userId)
            .param("hash", sha256Hex(token))
            .param("purpose", purpose.name.lowercase())
            .param("expires", utc(expiresAt))
            .param("createdBy", createdBy)
            .update()
        return IssuedLink(token, expiresAt)
    }

    @Transactional(readOnly = true)
    override fun inspect(token: String): LinkInfo =
        jdbc
            .sql(
                """
                SELECT u.login, l.purpose FROM password_link l JOIN app_user u ON u.id = l.user_id
                WHERE l.token_hash = :hash AND l.used_at IS NULL AND l.expires_at > :now AND u.status <> 'locked'
                """.trimIndent(),
            ).param("hash", sha256Hex(token))
            .param("now", utc(clock.instant()))
            .query { rs, _ -> LinkInfo(rs.getString("login"), LinkPurpose.valueOf(rs.getString("purpose").uppercase())) }
            .optional()
            .orElseThrow { invalid() }

    override fun redeem(
        token: String,
        newPassword: String,
    ): Account {
        val hash = sha256Hex(token)
        val userId =
            jdbc
                .sql("SELECT user_id FROM password_link WHERE token_hash = :hash AND used_at IS NULL AND expires_at > :now")
                .param("hash", hash)
                .param("now", utc(clock.instant()))
                .query(UUID::class.java)
                .optional()
                .orElseThrow { invalid() }
        PasswordPolicy.check(newPassword)
        // bcrypt rechnet vor der ersten Sperre. Dann erst das Konto sperren, danach den Link, wie überall, wo beide sich ändern: Andersherum
        // entstünde mit einer Kontosperre ein Sperrkreis, den die Kontosperre verlieren kann. Was oben gelesen wurde, gilt erst unten.
        val passwordHash = encoder.encode(newPassword)
        accounts.hold(userId)
        val consumed =
            jdbc
                .sql(
                    """
                    UPDATE password_link SET used_at = :now
                    WHERE token_hash = :hash AND used_at IS NULL AND expires_at > :now
                    """.trimIndent(),
                ).param("hash", hash)
                .param("now", utc(clock.instant()))
                .update()
        if (consumed == 0) throw invalid()
        val updated =
            jdbc
                .sql(
                    """
                    UPDATE app_user
                    SET password_hash = :hash, status = 'active', credential_version = credential_version + 1, updated_at = now()
                    WHERE id = :id AND status <> 'locked'
                    """.trimIndent(),
                ).param("hash", passwordHash)
                .param("id", userId)
                .update()
        // Rollt die Transaktion zurück: der Link bleibt unbenutzt.
        if (updated == 0) throw invalid()
        events.publishEvent(AccountSecured(userId))
        events.publishEvent(SessionsRevoked(userId))
        return accounts.find(userId)!!
    }

    private fun invalid() = IdentityException("link.invalid", 410)

    private fun utc(instant: java.time.Instant): OffsetDateTime = OffsetDateTime.ofInstant(instant, ZoneOffset.UTC)

    private fun sha256Hex(value: String): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)))

    private companion object {
        const val TOKEN_BYTES = 32
        val VALIDITY: Duration = Duration.ofDays(7)
    }
}
