package org.protrack.project.internal

import org.protrack.common.Actor
import org.protrack.common.ActorKind
import org.protrack.common.UuidV7
import org.protrack.common.isEmptyText
import org.protrack.common.isStorable
import org.protrack.identity.AccountStatus
import org.protrack.identity.Accounts
import org.protrack.identity.IdentityException
import org.protrack.project.AccessToken
import org.protrack.project.AccessTokens
import org.protrack.project.CreatedToken
import org.protrack.project.CurrentActor
import org.protrack.project.ListedToken
import org.protrack.project.NewToken
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.ProjectException
import org.protrack.project.TokenInvalidException
import org.protrack.project.TokenLimits
import org.protrack.project.TokenPrincipal
import org.protrack.project.TokenScope
import org.protrack.project.UsedToken
import org.slf4j.LoggerFactory
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionTemplate
import java.security.MessageDigest
import java.security.SecureRandom
import java.sql.ResultSet
import java.time.OffsetDateTime
import java.util.Base64
import java.util.UUID

/**
 * Tokens im Auftrag (Spec S1-7 4.1). Der Klartext verlässt [create] nur im Ergebnis; in SQL, Ausnahmen und Protokoll steht höchstens sein
 * Hash. Gültigkeit misst überall die Uhr der Datenbank, wie in der View, die sagt, was ein Token darf.
 *
 * Sperren: Wer einen Token anlegt oder widerruft, sperrt zuerst das Konto ([Accounts.holdActive], [Accounts.hold]), wie `identity` vor
 * `AccountSecured`. So zählt [create] die gültigen Tokens allein, und keiner entsteht neben einer Sperre des Kontos.
 */
@Repository
@Transactional
class JdbcAccessTokens(
    private val jdbc: JdbcClient,
    private val accounts: Accounts,
    private val access: ProjectAccess,
    transactions: PlatformTransactionManager,
) : AccessTokens {
    private val useTransaction = TransactionTemplate(transactions).apply { timeout = USE_TIMEOUT_SECONDS }
    private val random = SecureRandom()
    private val log = LoggerFactory.getLogger(javaClass)

    override fun create(
        caller: CurrentActor.Caller,
        token: NewToken,
    ): CreatedToken {
        val userId = humanId(caller.actor)
        val name = checkedName(token.name)
        if (token.validDays !in 1..TokenLimits.DAYS) throw ProjectException("token.validityInvalid", 400)
        if (token.actions.any { it.agentBlocked }) throw ProjectException("token.actionBlocked", 400)
        val projectIds = (token.scope as? TokenScope.Only)?.projectIds
        if (projectIds != null && projectIds.size !in 1..TokenLimits.PROJECTS) throw ProjectException("token.projectsInvalid", 400)

        if (!accounts.holdActive(userId, caller.credentialVersion)) {
            // Einem Konto, das sich anmelden kann, hilft bei einer Sitzung ohne Stand eine neue Anmeldung.
            val isOutdated = caller.credentialVersion == null && accounts.find(userId)?.status == AccountStatus.ACTIVE
            throw if (isOutdated) ProjectException("token.loginOutdated", 409) else IdentityException("auth.required", 401)
        }
        if (projectIds != null && !access.visibleProjects(caller.actor).map { it.id }.containsAll(projectIds)) {
            throw ProjectException("project.notFound", 404)
        }
        if (validTokens(userId) >= MAX_VALID) throw ProjectException("token.limitReached", 409)

        val secret = PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(ByteArray(SECRET_BYTES).also(random::nextBytes))
        val id = UuidV7.generate()
        jdbc
            .sql(
                """
                INSERT INTO access_token (id, user_id, name, token_hash, all_projects, created_at, expires_at)
                VALUES (:id, :userId, :name, :hash, :allProjects, statement_timestamp(),
                        statement_timestamp() + make_interval(hours => :hours))
                """.trimIndent(),
            ).param("id", id)
            .param("userId", userId)
            .param("name", name)
            .param("hash", sha256(secret))
            .param("allProjects", projectIds == null)
            .param("hours", token.validDays * HOURS_PER_DAY)
            .update()
        jdbc
            .sql("INSERT INTO access_token_action (token_id, action) SELECT :id, unnest(string_to_array(:actions, ','))")
            .param("id", id)
            .param("actions", (token.actions + PermissionAction.VIEW).joinToString(",") { it.key })
            .update()
        if (projectIds != null) {
            jdbc
                .sql(
                    "INSERT INTO access_token_project (token_id, project_id) " +
                        "SELECT :id, unnest(CAST(string_to_array(:projectIds, ',') AS uuid[]))",
                ).param("id", id)
                .param("projectIds", projectIds.joinToString(","))
                .update()
        }
        val created =
            jdbc
                .sql("$SELECT WHERE t.id = :id")
                .param("id", id)
                .query(::token)
                .single()
        return CreatedToken(created, secret)
    }

    @Transactional(readOnly = true)
    override fun list(
        caller: CurrentActor.Caller,
        userId: UUID,
    ): List<ListedToken> {
        val isOwn = humanId(caller.actor) == userId
        if (!isOwn && !(caller.isAdmin && accounts.find(userId) != null)) throw IdentityException("user.notFound", 404)
        return jdbc
            .sql("$SELECT_LISTED WHERE t.user_id = :userId ORDER BY ($VALID) DESC, t.created_at DESC, t.id DESC LIMIT $MAX_LISTED")
            .param("userId", userId)
            .query { rs, row -> ListedToken(token(rs, row), rs.instant("last_used_at"), rs.getBoolean("is_valid")) }
            .list()
    }

    override fun revoke(
        caller: CurrentActor.Caller,
        id: UUID,
    ) {
        val userId = humanId(caller.actor)
        val owner =
            jdbc
                .sql("SELECT user_id FROM access_token WHERE id = :id")
                .param("id", id)
                .query(UUID::class.java)
                .optional()
                .orElse(null)
        if (owner == null || (owner != userId && !caller.isAdmin)) throw notFound()
        accounts.hold(owner)
        jdbc
            .sql("UPDATE access_token SET revoked_at = clock_timestamp() WHERE id = :id AND revoked_at IS NULL")
            .param("id", id)
            .update()
    }

    @Transactional(readOnly = true)
    override fun authenticate(secret: String): TokenPrincipal? {
        if (!FORM.matches(secret)) return null
        val principal =
            jdbc
                .sql("SELECT t.id, t.user_id FROM access_token t WHERE t.token_hash = :hash AND $VALID")
                .param("hash", sha256(secret))
                .query { rs, _ -> TokenPrincipal(rs.getObject("id", UUID::class.java), rs.getObject("user_id", UUID::class.java)) }
                .optional()
                .orElse(null)
        return principal?.takeIf { accounts.find(it.userId)?.status == AccountStatus.ACTIVE }
    }

    @Transactional(readOnly = true)
    override fun current(actor: Actor): AccessToken =
        jdbc
            .sql("$SELECT WHERE t.id = CAST(:id AS uuid) AND t.user_id = CAST(:userId AS uuid) AND $VALID")
            .param("id", actor.tokenId)
            .param("userId", actor.principalId)
            .query(::token)
            .optional()
            .orElseThrow { TokenInvalidException() }

    @Transactional(readOnly = true)
    override fun names(ids: Set<UUID>): Map<UUID, String> =
        jdbc
            .sql("SELECT id, name FROM access_token WHERE id = ANY (CAST(string_to_array(:ids, ',') AS uuid[]))")
            .param("ids", ids.joinToString(","))
            .query { rs, _ -> rs.getObject("id", UUID::class.java) to rs.getString("name") }
            .list()
            .toMap()

    /**
     * Ein gesperrtes Projekt lässt die Anweisung aus, statt zu warten: Sonst hinge an ihm die Nutzung in allen anderen. Für solche folgen
     * weitere Versuche mit kurzen Pausen, zusammen so lang wie früher das Warten auf eine Sperre und gleich, wie viele Projekte gesperrt sind.
     * Jeder Versuch ist eine Transaktion, dazwischen hält der Aufruf weder Sperren noch eine Verbindung.
     */
    @Transactional(propagation = Propagation.SUPPORTS)
    override fun recordUse(
        actor: Actor,
        projectIds: Set<UUID>,
    ): Set<UUID> {
        var left = projectIds
        for (attempt in 1..USE_ATTEMPTS) {
            try {
                left = useTransaction.execute { recordOnce(actor, left) }
            } catch (e: RuntimeException) {
                // Der erste Versuch steht schon fest; nur was er ausließ, fehlt weiter.
                if (attempt == 1) throw e
                log.warn("Attempt {} to record the use of token {} failed", attempt, actor.tokenId, e)
                break
            }
            if (left.isEmpty()) break
            if (attempt < USE_ATTEMPTS) Thread.sleep(USE_PAUSE_MILLIS)
        }
        return left
    }

    /**
     * Schreibt die Nutzung und liefert die Projekte, deren Zeile jemand gesperrt hält. Liegt die letzte Nutzung keine Minute zurück, liest die
     * Anweisung nur; `ON CONFLICT` allein sperrte die Zeile jedes Mal. Die Projekte stehen in fester Reihenfolge, damit zwei gleichzeitige
     * Aufrufe nicht gegenseitig aufeinander warten. `FOR KEY SHARE` ist die Sperre, die der Fremdschlüssel ohnehin nimmt. Auf andere Sperren
     * wartet sie kurz, denn sie hält eine Verbindung. Die Fristen beginnen erst mit dieser: Ist der Pool leer, wartet der Aufruf auf eine wie
     * jede Anfrage. Darauf zu verzichten hieße, dass ein Agent den Pool füllen und so der Aufzeichnung entgehen könnte.
     */
    private fun recordOnce(
        actor: Actor,
        projectIds: Set<UUID>,
    ): Set<UUID> {
        jdbc.sql("SELECT set_config('lock_timeout', '$USE_LOCK_TIMEOUT', true)").query(String::class.java).single()
        return jdbc
            .sql(
                """
                WITH due AS MATERIALIZED (
                    SELECT p.id FROM project p
                     WHERE p.id = ANY (CAST(string_to_array(:projectIds, ',') AS uuid[]))
                       AND NOT EXISTS (SELECT 1 FROM project_token_use u
                                        WHERE u.project_id = p.id AND u.token_id = CAST(:tokenId AS uuid) AND ${recent("u")})
                ), free AS MATERIALIZED (
                    SELECT p.id FROM project p WHERE p.id IN (SELECT id FROM due) ORDER BY p.id FOR KEY SHARE SKIP LOCKED
                ), written AS (
                    INSERT INTO project_token_use (project_id, token_id, last_used_at)
                    SELECT id, CAST(:tokenId AS uuid), statement_timestamp() FROM free ORDER BY id
                    ON CONFLICT (project_id, token_id) DO UPDATE SET last_used_at = excluded.last_used_at
                     WHERE NOT (${recent("project_token_use")})
                )
                SELECT id FROM due WHERE id NOT IN (SELECT id FROM free)
                """.trimIndent(),
            ).param("tokenId", actor.tokenId)
            .param("projectIds", projectIds.joinToString(","))
            .query { rs, _ -> rs.getObject("id", UUID::class.java) }
            .list()
            .toSet()
    }

    private fun recent(row: String) = "$row.last_used_at > statement_timestamp() - interval '1 minute'"

    @Transactional(readOnly = true)
    override fun usedIn(projectId: UUID): List<UsedToken> =
        jdbc
            .sql(
                """
                SELECT t.id, t.name, t.user_id, t.created_at, u.last_used_at, b.token_id IS NOT NULL AS is_blocked, ($VALID) AS is_valid
                  FROM project_token_use u
                  JOIN access_token t ON t.id = u.token_id
                  LEFT JOIN project_token_block b ON b.project_id = u.project_id AND b.token_id = u.token_id
                 WHERE u.project_id = :projectId
                 ORDER BY ($VALID) DESC, (b.token_id IS NOT NULL) DESC, u.last_used_at DESC, t.id
                 LIMIT $MAX_LISTED
                """.trimIndent(),
            ).param("projectId", projectId)
            .query { rs, _ ->
                UsedToken(
                    rs.getObject("id", UUID::class.java),
                    rs.getString("name"),
                    rs.getObject("user_id", UUID::class.java),
                    rs.instant("created_at")!!,
                    rs.instant("last_used_at")!!,
                    rs.getBoolean("is_blocked"),
                    rs.getBoolean("is_valid"),
                )
            }.list()

    override fun block(
        actor: Actor,
        projectId: UUID,
        tokenId: UUID,
    ) = changeBlock(
        actor,
        projectId,
        tokenId,
        "INSERT INTO project_token_block (project_id, token_id) VALUES (:projectId, :tokenId) ON CONFLICT DO NOTHING",
    )

    override fun unblock(
        actor: Actor,
        projectId: UUID,
        tokenId: UUID,
    ) = changeBlock(actor, projectId, tokenId, "DELETE FROM project_token_block WHERE project_id = :projectId AND token_id = :tokenId")

    private fun changeBlock(
        actor: Actor,
        projectId: UUID,
        tokenId: UUID,
        sql: String,
    ) {
        humanId(actor)

        fun JdbcClient.StatementSpec.withIds() = param("projectId", projectId).param("tokenId", tokenId)
        val hasActed =
            jdbc
                .sql("SELECT EXISTS (SELECT 1 FROM project_token_use WHERE project_id = :projectId AND token_id = :tokenId)")
                .withIds()
                .query(Boolean::class.java)
                .single()
        if (!hasActed) throw notFound()
        jdbc.sql(sql).withIds().update()
    }

    private fun validTokens(userId: UUID): Int =
        jdbc
            .sql("SELECT count(*) FROM access_token t WHERE t.user_id = :userId AND $VALID")
            .param("userId", userId)
            .query(Int::class.java)
            .single()

    /** Tokens verwaltet nur ein Mensch selbst (Spec S1-7 4.3). */
    private fun humanId(actor: Actor): UUID =
        actor.principalId?.takeIf { actor.kind == ActorKind.HUMAN } ?: throw ProjectException("auth.forbidden", 403)

    private fun checkedName(raw: String): String {
        val name = raw.trim()
        val isShort = name.codePointCount(0, name.length) <= TokenLimits.NAME
        val isValid = isShort && isStorable(name) && !isEmptyText(name) && name.none { it.isISOControl() }
        if (!isValid) throw ProjectException("token.nameInvalid", 400)
        return name
    }

    private fun sha256(secret: String): ByteArray = MessageDigest.getInstance("SHA-256").digest(secret.toByteArray(Charsets.UTF_8))

    private fun notFound() = ProjectException("token.notFound", 404)

    private fun ResultSet.instant(column: String) = getObject(column, OffsetDateTime::class.java)?.toInstant()

    private fun token(
        rs: ResultSet,
        @Suppress("UNUSED_PARAMETER") row: Int,
    ) = AccessToken(
        id = rs.getObject("id", UUID::class.java),
        userId = rs.getObject("user_id", UUID::class.java),
        name = rs.getString("name"),
        scope =
            if (rs.getBoolean("all_projects")) {
                TokenScope.AllProjects
            } else {
                TokenScope.Only(
                    rs
                        .getString("project_ids")
                        .orEmpty()
                        .split(',')
                        .filter { it.isNotEmpty() }
                        .map(UUID::fromString)
                        .toSet(),
                )
            },
        actions =
            rs
                .getString("actions")
                .split(',')
                .map { PermissionAction.fromKey(it)!! }
                .toSet(),
        createdAt = rs.instant("created_at")!!,
        expiresAt = rs.instant("expires_at")!!,
        revokedAt = rs.instant("revoked_at"),
    )

    private companion object {
        const val PREFIX = "ptk_"
        const val SECRET_BYTES = 32
        const val HOURS_PER_DAY = 24
        const val MAX_VALID = 50

        /** Fristen für [recordUse] ab dem Erhalt der Verbindung: für jede Transaktion und für das Warten auf eine Sperre. */
        const val USE_TIMEOUT_SECONDS = 1
        const val USE_LOCK_TIMEOUT = "300ms"

        /** Versuche und Pausen für gesperrte Projekte, zusammen 300 ms. */
        const val USE_ATTEMPTS = 4
        const val USE_PAUSE_MILLIS = 100L

        /** Größer als [MAX_VALID]: Ein gültiger Token fällt nie aus der Liste seines Kontos. */
        const val MAX_LISTED = 100

        /** 32 Byte in Base64url sind 43 Zeichen. */
        val FORM = Regex("$PREFIX[A-Za-z0-9_-]{43}")

        /** Nicht `now()`: Das bliebe in einem laufenden Aufruf beim Beginn seiner Transaktion stehen. */
        const val VALID = "t.revoked_at IS NULL AND t.expires_at > statement_timestamp()"

        const val COLUMNS =
            "SELECT t.id, t.user_id, t.name, t.all_projects, t.created_at, t.expires_at, t.revoked_at, " +
                "(SELECT string_agg(a.action, ',') FROM access_token_action a WHERE a.token_id = t.id) AS actions, " +
                "(SELECT string_agg(p.project_id::text, ',') FROM access_token_project p WHERE p.token_id = t.id) AS project_ids"

        const val SELECT = "$COLUMNS FROM access_token t"

        const val SELECT_LISTED =
            "$COLUMNS, ($VALID) AS is_valid, " +
                "(SELECT max(u.last_used_at) FROM project_token_use u WHERE u.token_id = t.id) AS last_used_at FROM access_token t"
    }
}
