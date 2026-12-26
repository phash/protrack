package org.protrack.workitem.http

import org.protrack.identity.Accounts
import org.protrack.project.AccessTokens
import org.springframework.stereotype.Component
import java.util.UUID

/** Wer als Agent schrieb: Name des Tokens und angezeigter Name des Menschen, in dessen Auftrag er handelte. */
data class AgentResponse(
    val tokenName: String,
    val principalName: String,
)

/** Namen zu Einträgen der Historie und Kommentaren (Spec S1-7 4.4). Nur für Einträge aufrufen, die der Aufrufer schon sehen durfte. */
@Component
class AgentNames(
    private val tokens: AccessTokens,
    private val accounts: Accounts,
) {
    /** Je Token aus Paaren von Token und Mensch; Einträge ohne Token zählen nicht, und nur solche kosten keine Abfrage. */
    fun of(authors: List<Pair<UUID?, UUID?>>): Map<UUID, AgentResponse> {
        // Ein Token gehört immer demselben Menschen; beide werden nie gelöscht.
        val principals = authors.mapNotNull { (token, principal) -> token?.let { it to principal!! } }.toMap()
        if (principals.isEmpty()) return emptyMap()
        val names = tokens.names(principals.keys)
        val people = accounts.displayNames(principals.values.toSet())
        return principals.mapValues { (token, principal) -> AgentResponse(names.getValue(token), people.getValue(principal)) }
    }
}
