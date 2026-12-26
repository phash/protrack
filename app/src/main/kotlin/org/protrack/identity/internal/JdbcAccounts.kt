package org.protrack.identity.internal

import org.protrack.common.UuidV7
import org.protrack.identity.Account
import org.protrack.identity.AccountSecured
import org.protrack.identity.AccountStatus
import org.protrack.identity.Accounts
import org.protrack.identity.Credentials
import org.protrack.identity.IdentityException
import org.protrack.identity.SessionsRevoked
import org.protrack.identity.VersionedAccount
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
    override fun findVersioned(id: UUID): VersionedAccount? =
        jdbc
            .sql("$SELECT WHERE id = :id")
            .param("id", id)
            .query { rs, row -> VersionedAccount(map(rs, row), rs.getLong("credential_version")) }
            .optional()
            .orElse(null)

    @Transactional(readOnly = true)
    override fun displayNames(ids: Set<UUID>): Map<UUID, String> =
        jdbc
            .sql("SELECT id, display_name FROM app_user WHERE id = ANY(CAST(string_to_array(:ids, ',') AS uuid[]))")
            .param("ids", ids.joinToString(","))
            .query { rs, _ -> rs.getObject("id", UUID::class.java) to rs.getString("display_name") }
            .list()
            .toMap()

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
    override fun credentials(id: UUID): Credentials? = credentials(id, lock = "")

    @Transactional(propagation = Propagation.MANDATORY)
    override fun hold(id: UUID) {
        credentials(id, FOR_UPDATE)
    }

    private fun credentials(
        id: UUID,
        lock: String,
    ): Credentials? =
        jdbc
            .sql("SELECT status, password_hash, credential_version FROM app_user WHERE id = :id $lock")
            .param("id", id)
            .query {
                rs,
                _,
                ->
                Credentials(toStatus(rs.getString("status")), rs.getString("password_hash"), rs.getLong("credential_version"))
            }.optional()
            .orElse(null)

    @Transactional(propagation = Propagation.MANDATORY)
    override fun holdActive(
        id: UUID,
        credentialVersion: Long?,
    ): Boolean {
        val now = credentials(id, FOR_UPDATE)
        return now?.status == AccountStatus.ACTIVE && now.version == credentialVersion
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
        val getsLocked = newStatus == AccountStatus.LOCKED && oldStatus != AccountStatus.LOCKED
        if (newStatus != oldStatus) checkTransition(oldStatus, newStatus, hasPassword)
        val wasActiveAdmin = id in activeAdmins
        val staysActiveAdmin = newStatus == AccountStatus.ACTIVE && newAdmin
        if (wasActiveAdmin && !staysActiveAdmin && activeAdmins.size == 1) throw IdentityException("user.lastAdmin", 409)

        jdbc
            .sql(
                """
                UPDATE app_user
                SET display_name = COALESCE(:displayName, display_name), status = :status, is_admin = :admin, updated_at = now(),
                    credential_version = credential_version + :versionStep
                WHERE id = :id
                """.trimIndent(),
            ).param("displayName", displayName)
            .param("status", newStatus.name.lowercase())
            .param("admin", newAdmin)
            .param("versionStep", if (getsLocked) 1 else 0)
            .param("id", id)
            .update()
        if (getsLocked) {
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
        revokeTokens: Boolean,
    ): Long {
        // bcrypt rechnet vor der ersten Sperre: So wartet eine Kontosperre nie darauf.
        val before = credentials(id) ?: throw notFound()
        // Über 72 Byte kann kein gespeichertes Passwort liegen; bcrypt bekommt solche Eingaben nie zu sehen.
        val tooLong = oldPassword.toByteArray(Charsets.UTF_8).size > PasswordPolicy.MAX_BYTES
        if (before.passwordHash == null || tooLong || !encoder.matches(oldPassword, before.passwordHash)) throw wrongOld()
        PasswordPolicy.check(newPassword)
        val newHash = encoder.encode(newPassword)

        val now = credentials(id, FOR_UPDATE) ?: throw notFound()
        if (now.status != AccountStatus.ACTIVE) throw IdentityException("auth.required", 401)
        // Inzwischen neu gesetzt: Geprüft wurde ein Passwort, das nicht mehr gilt.
        if (now.passwordHash != before.passwordHash) throw wrongOld()
        val version =
            jdbc
                .sql(
                    """
                    UPDATE app_user SET password_hash = :hash, credential_version = credential_version + 1, updated_at = now()
                    WHERE id = :id
                    RETURNING credential_version
                    """.trimIndent(),
                ).param("hash", newHash)
                .param("id", id)
                .query(Long::class.java)
                .single()
        invalidateOpenLinks(id)
        if (revokeTokens) events.publishEvent(AccountSecured(id))
        events.publishEvent(SessionsRevoked(id, keepCurrentSession = true))
        return version
    }

    private fun wrongOld() = IdentityException("password.wrongOld", 400)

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
        /** Schließt andere Änderungen am Konto aus, wartet aber nicht auf Fremdschlüssel (Historie, Tickets). */
        const val FOR_UPDATE = "FOR NO KEY UPDATE"

        const val SELECT = "SELECT id, login, display_name, status, is_admin, credential_version FROM app_user"
    }
}
