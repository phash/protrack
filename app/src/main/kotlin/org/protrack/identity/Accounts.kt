package org.protrack.identity

import java.util.UUID

enum class AccountStatus { INVITED, ACTIVE, LOCKED }

data class Account(
    val id: UUID,
    val login: String,
    val displayName: String,
    val status: AccountStatus,
    val isAdmin: Boolean,
)

data class Group(
    val id: UUID,
    val key: String,
    val name: String,
    val memberIds: List<UUID>,
)

interface Accounts {
    fun create(
        login: String,
        displayName: String,
        isAdmin: Boolean,
    ): Account

    fun find(id: UUID): Account?

    /** Ohne Rücksicht auf Groß-/Kleinschreibung. */
    fun findByLogin(login: String): Account?

    /** Sortiert nach `lower(login)`. */
    fun list(): List<Account>

    /** `INVITED -> ACTIVE` gibt es hier nie (nur per Link, siehe Links). Der letzte aktive Administrator bleibt erhalten. */
    fun update(
        id: UUID,
        displayName: String?,
        status: AccountStatus?,
        isAdmin: Boolean?,
    ): Account

    fun passwordHash(id: UUID): String?

    /** Veröffentlicht [SessionsRevoked]; der Aufrufer erneuert die eigene Sitzung. */
    fun changePassword(
        id: UUID,
        oldPassword: String,
        newPassword: String,
    )
}

interface Groups {
    fun list(): List<Group>

    fun create(
        key: String,
        name: String,
    ): Group

    fun rename(
        id: UUID,
        name: String,
    ): Group

    fun delete(id: UUID)

    fun addMember(
        id: UUID,
        userId: UUID,
    )

    fun removeMember(
        id: UUID,
        userId: UUID,
    )
}
