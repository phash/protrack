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

/** [version] steigt mit jedem Sperren, eingelösten Link und eigenen Passwortwechsel und sinkt nie. */
class Credentials(
    val status: AccountStatus,
    val passwordHash: String?,
    val version: Long,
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

    /** Alles, was die Anmeldung prüft, aus einer Anweisung: Der Stand gehört sicher zu diesem Passwort und diesem Status. */
    fun credentials(id: UUID): Credentials?

    /**
     * Sperrt die Kontozeile bis zum Ende der laufenden Transaktion, ohne die es nicht geht. Änderungen an Konten halten dieselbe Sperre, auch
     * bei [AccountSecured]. Ein unbekanntes Konto ist kein Fehler.
     */
    fun hold(id: UUID)

    /**
     * Wie [hold], und sagt, ob eine Sitzung mit dem Stand [credentialVersion] noch für das Konto handeln darf: nur wenn es `ACTIVE` ist und
     * seine Anmeldedaten seither dieselben sind ([Credentials.version]). null (Sitzung von vor V0031) heißt nein.
     */
    fun holdActive(
        id: UUID,
        credentialVersion: Long?,
    ): Boolean

    /**
     * Veröffentlicht [SessionsRevoked] mit `keepCurrentSession = true`: andere Sitzungen des Kontos enden, die der
     * laufenden Anfrage bleibt, und der Aufrufer erneuert danach ihre ID (`changeSessionId()`).
     *
     * Die Ausnahme setzt voraus, dass der Listener im Modul `web` nach dem Commit dieser Methode und noch vor
     * `changeSessionId()` läuft, solange die Sitzung ihre alte, in der Datenbank stehende ID trägt. Deshalb nicht in eine
     * äußere Transaktion einbetten: sonst käme das Ereignis erst nach dem ID-Wechsel und die laufende Sitzung würde mit
     * gelöscht.
     *
     * Tokens im Auftrag bleiben gültig, außer mit [revokeTokens]: Dann enden sie in derselben Transaktion ([AccountSecured]).
     * Ist das Konto nicht mehr `ACTIVE`, `auth.required` (401).
     *
     * Ergebnis ist der neue Stand der Anmeldedaten für die Sitzung, die bleibt. Ihn später nachzulesen wäre falsch: Dazwischen kann das
     * Konto gesperrt oder ein Link eingelöst worden sein.
     */
    fun changePassword(
        id: UUID,
        oldPassword: String,
        newPassword: String,
        revokeTokens: Boolean = false,
    ): Long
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
