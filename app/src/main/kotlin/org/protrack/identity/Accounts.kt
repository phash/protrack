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

    /**
     * Sperrt die Kontozeile bis zum Ende der laufenden Transaktion, ohne die es nicht geht, und sagt, ob das Konto noch handeln darf: false,
     * wenn es fehlt, nicht `ACTIVE` ist oder sein Passwort sich änderte, während dieser Aufruf auf die Sperre wartete. Dann stammt er aus
     * einer Anmeldung, die inzwischen beendet ist. Änderungen an Konten halten dieselbe Sperre, auch bei [AccountSecured].
     */
    fun holdActive(id: UUID): Boolean

    /**
     * Veröffentlicht [SessionsRevoked] mit `keepCurrentSession = true`: andere Sitzungen des Kontos enden, die der
     * laufenden Anfrage bleibt, und der Aufrufer erneuert danach ihre ID (`changeSessionId()`).
     *
     * Die Ausnahme setzt voraus, dass der Listener im Modul `web` nach dem Commit dieser Methode und noch vor
     * `changeSessionId()` läuft, solange die Sitzung ihre alte, in der Datenbank stehende ID trägt. Deshalb nicht in eine
     * äußere Transaktion einbetten: sonst käme das Ereignis erst nach dem ID-Wechsel und die laufende Sitzung würde mit
     * gelöscht.
     */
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
