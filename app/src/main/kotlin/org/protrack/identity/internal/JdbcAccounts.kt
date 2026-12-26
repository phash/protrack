package org.protrack.identity.internal

import org.protrack.common.UuidV7
import org.protrack.identity.Account
import org.protrack.identity.AccountSecured
import org.protrack.identity.AccountStatus
import org.protrack.identity.Accounts
import org.protrack.identity.IdentityException
import org.protrack.identity.SessionsRevoked
import org.springframework.context.ApplicationEventPublisher
import org.springframework.dao.DuplicateKeyException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.sql.ResultSet
import java.util.UUID

@Repository
@Transactional
class JdbcAccounts(
    private val jdbc: JdbcClient,
    private val encoder: PasswordEncoder,
    private val events: ApplicationEventPublisher,
) : Accounts {
    override fun create(
        login: String,
        displayName: String,
        isAdmin: Boolean,
    ): Account {
        val id = UuidV7.generate()
        try {
            jdbc
                .sql("INSERT INTO app_user (id, login, display_name, is_admin) VALUES (:id, :login, :name, :admin)")
                .param("id", id)
                .param("login", login)
                .param("name", displayName)
                .param("admin", isAdmin)
                .update()
        } catch (e: DuplicateKeyException) {
            throw IdentityException("user.loginTaken", 409)
        }
        return find(id)!!
    }

    @Transactional(readOnly = true)
    override fun find(id: UUID): Account? =
        jdbc
            .sql("$SELECT WHERE id = :id")
            .param("id", id)
            .query(::map)
            .optional()
            .orElse(null)

    @Transactional(readOnly = true)
    override fun findByLogin(login: String): Account? =
        jdbc
            .sql("$SELECT WHERE lower(login) = lower(:login)")
            .param("login", login)
            .query(::map)
            .optional()
            .orElse(null)

    @Transactional(readOnly = true)
    override fun list(): List<Account> = jdbc.sql("$SELECT ORDER BY lower(login), id").query(::map).list()

    @Transactional(readOnly = true)
    override fun passwordHash(id: UUID): String? = hashOf("SELECT password_hash FROM app_user WHERE id = :id", id)

    @Transactional(propagation = Propagation.MANDATORY)
    override fun holdActive(id: UUID): Boolean {
        fun credentials(lock: String) =
            jdbc
                .sql("SELECT status, password_hash FROM app_user WHERE id = :id $lock")
                .param("id", id)
                .query { rs, _ -> toStatus(rs.getString("status")) to rs.getString("password_hash") }
                .optional()
                .orElse(null)
        val before = credentials("")
        val now = credentials("FOR NO KEY UPDATE")
        return now?.first == AccountStatus.ACTIVE && now.second == before?.second
    }

    override fun update(
        id: UUID,
        displayName: String?,
        status: AccountStatus?,
        isAdmin: Boolean?,
    ): Account {
        // Gleiche Sperrreihenfolge für alle Aufrufer: erst die aktiven Administratoren (nach id), dann das Zielkonto.
        // FOR NO KEY UPDATE: Änderungen an Konten schließen sich aus, warten aber nicht auf Fremdschlüssel (Historie, Tickets).
        val activeAdmins =
            jdbc
                .sql("SELECT id FROM app_user WHERE is_admin AND status = 'active' ORDER BY id FOR NO KEY UPDATE")
                .query(UUID::class.java)
                .list()
        val row =
            jdbc
                .sql("SELECT status, is_admin, password_hash IS NOT NULL AS has_password FROM app_user WHERE id = :id FOR NO KEY UPDATE")
                .param("id", id)
                .query { rs, _ -> Triple(toStatus(rs.getString("status")), rs.getBoolean("is_admin"), rs.getBoolean("has_password")) }
                .optional()
                .orElseThrow { notFound() }
        val (oldStatus, oldAdmin, hasPassword) = row
        val newStatus = status ?: oldStatus
        val newAdmin = isAdmin ?: oldAdmin
        if (newStatus != oldStatus) checkTransition(oldStatus, newStatus, hasPassword)
        val wasActiveAdmin = id in activeAdmins
        val staysActiveAdmin = newStatus == AccountStatus.ACTIVE && newAdmin
        if (wasActiveAdmin && !staysActiveAdmin && activeAdmins.size == 1) throw IdentityException("user.lastAdmin", 409)

        jdbc
            .sql(
                """
                UPDATE app_user
                SET display_name = COALESCE(:displayName, display_name), status = :status, is_admin = :admin, updated_at = now()
                WHERE id = :id
                """.trimIndent(),
            ).param("displayName", displayName)
            .param("status", newStatus.name.lowercase())
            .param("admin", newAdmin)
            .param("id", id)
            .update()
        if (newStatus == AccountStatus.LOCKED && oldStatus != AccountStatus.LOCKED) {
            invalidateOpenLinks(id)
            events.publishEvent(AccountSecured(id))
            events.publishEvent(SessionsRevoked(id))
        }
        return find(id)!!
    }

    override fun changePassword(
        id: UUID,
        oldPassword: String,
        newPassword: String,
    ) {
        val hash =
            hashOf("SELECT password_hash FROM app_user WHERE id = :id FOR NO KEY UPDATE", id)
        // Über 72 Byte kann kein gespeichertes Passwort liegen; bcrypt bekommt solche Eingaben nie zu sehen.
        val tooLong = oldPassword.toByteArray(Charsets.UTF_8).size > PasswordPolicy.MAX_BYTES
        if (hash == null || tooLong || !encoder.matches(oldPassword, hash)) throw IdentityException("password.wrongOld", 400)
        PasswordPolicy.check(newPassword)
        jdbc
            .sql("UPDATE app_user SET password_hash = :hash, updated_at = now() WHERE id = :id")
            .param("hash", encoder.encode(newPassword))
            .param("id", id)
            .update()
        invalidateOpenLinks(id)
        events.publishEvent(SessionsRevoked(id, keepCurrentSession = true))
    }

    /** Offene Einladungs-/Rücksetzlinks dürfen eine Sperre oder einen Passwortwechsel nicht überleben. */
    private fun invalidateOpenLinks(id: UUID) {
        jdbc.sql("UPDATE password_link SET used_at = now() WHERE user_id = :id AND used_at IS NULL").param("id", id).update()
    }

    private fun checkTransition(
        from: AccountStatus,
        to: AccountStatus,
        hasPassword: Boolean,
    ) {
        val allowed =
            when (from to to) {
                AccountStatus.ACTIVE to AccountStatus.LOCKED, AccountStatus.INVITED to AccountStatus.LOCKED -> true
                AccountStatus.LOCKED to AccountStatus.INVITED -> !hasPassword
                AccountStatus.LOCKED to AccountStatus.ACTIVE -> hasPassword
                else -> false
            }
        if (!allowed) throw IdentityException("user.invalidTransition", 409)
    }

    /** Das Ergebnis kann NULL sein (kein Passwort); [Optional] taugt dafür nicht, daher Liste. */
    private fun hashOf(
        sql: String,
        id: UUID,
    ): String? {
        val rows =
            jdbc
                .sql(sql)
                .param("id", id)
                .query { rs, _ -> rs.getString(1) }
                .list()
        if (rows.isEmpty()) throw notFound()
        return rows.single()
    }

    private fun notFound() = IdentityException("user.notFound", 404)

    private fun map(
        rs: ResultSet,
        @Suppress("UNUSED_PARAMETER") row: Int,
    ) = Account(
        id = rs.getObject("id", UUID::class.java),
        login = rs.getString("login"),
        displayName = rs.getString("display_name"),
        status = toStatus(rs.getString("status")),
        isAdmin = rs.getBoolean("is_admin"),
    )

    private fun toStatus(value: String) = AccountStatus.valueOf(value.uppercase())

    private companion object {
        const val SELECT = "SELECT id, login, display_name, status, is_admin FROM app_user"
    }
}
