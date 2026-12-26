package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.TokenInvalidException
import org.protrack.query.QueryException
import org.protrack.query.WorkItemQuery
import org.protrack.query.WorkItemSearch
import org.protrack.workitem.Change
import org.protrack.workitem.Comments
import org.protrack.workitem.FieldDraft
import org.protrack.workitem.FieldType
import org.protrack.workitem.Fields
import org.protrack.workitem.MigrationRequest
import org.protrack.workitem.NewWorkItem
import org.protrack.workitem.OnImpossible
import org.protrack.workitem.WorkItemChange
import org.protrack.workitem.WorkItemException
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/**
 * Ohne gültigen Token haben Agenten nirgends ein Recht und das System nie (Spec S1-7 4.2), auch wenn der Auftraggeber alles darf oder
 * Administrator ist; Verwaltung und Suche bleiben ihnen auch mit Token verschlossen. Jeder Dienst mit einem Handelnden antwortet mit seinem eigenen Schlüssel, nie mit einem unerwarteten Fehler.
 */
class AgentRightsIT : TicketWorkflowTestBase() {
    @Autowired lateinit var comments: Comments

    @Autowired lateinit var search: WorkItemSearch

    private val tokenInvalid = "token.invalid" to 401

    /** Schlüssel und Status; ein anderer Fehler oder ein Erfolg steht als Text da, damit alle Aufrufe in einem Vergleich stehen. */
    private fun answer(block: () -> Unit): Any =
        when (val e = catchThrowable { block() }) {
            null -> "allowed"
            is WorkItemException -> e.key to e.status
            is WorkflowException -> e.key to e.status
            is QueryException -> e.key to e.status
            is TokenInvalidException -> tokenInvalid
            else -> "$e"
        }

    /** Der Leiter bekommt noch jede Aktion und das Admin-Kennzeichen: Es liegt nie am Menschen. */
    private fun mayDoEverything() {
        PermissionAction.entries.forEach {
            jdbc
                .sql(
                    "INSERT INTO permission_scheme_grant (scheme_id, role_id, action) SELECT s.id, r.id, :action " +
                        "FROM permission_scheme s, role r WHERE s.key = 'std' AND r.key = 'lead' ON CONFLICT DO NOTHING",
                ).param("action", it.key)
                .update()
        }
        jdbc.sql("UPDATE app_user SET is_admin = true, status = 'active' WHERE id = :id").param("id", lead.id).update()
    }

    @Test
    fun `agents without a valid token and the system have no rights, whatever the principal may do`() {
        mayDoEverything()
        val root = item(phase)
        val ticket = newTicket()
        val number = ticket.number
        val comment = comments.add(lead, project.id, number, "Text")
        val field = fields.create(project.id, FieldDraft("own", "Own", FieldType.TEXT))
        val globalField = fields.create(null, FieldDraft("global", "Global", FieldType.TEXT))
        val toNumber = MigrationRequest(FieldType.NUMBER)
        val definition = create()
        val before = historySize()

        val tickets =
            mapOf<String, (Actor) -> Unit>(
                "create" to { items.create(it, project.id, NewWorkItem(epic, "T")) },
                "find" to { items.find(it, project.id, number) },
                "roots" to { items.roots(it, project.id, null, 10) },
                "children" to { items.children(it, project.id, number, null, 10) },
                "update" to { items.update(it, project.id, number, 1, WorkItemChange(title = Change.Set("Neu"))) },
                "move" to { items.move(it, project.id, number, 2, root.number) },
                "level" to { items.setSecurityLevel(it, project.id, root.number, 1, schemeLevels[1]) },
                "activity" to { items.activity(it, project.id, number, null, 10) },
                "comments" to { comments.list(it, project.id, number, null, 10) },
                "add" to { comments.add(it, project.id, number, "x") },
                "edit" to { comments.edit(it, project.id, number, comment.id, 1, "x") },
                "delete" to { comments.delete(it, project.id, number, comment.id, 2) },
                "state" to { this.tickets.state(it, project.id, number) },
                "fire" to { this.tickets.fire(it, project.id, number, 1, TransitionKey("start_work")) },
                "reopen" to { this.tickets.reopen(it, project.id, number, 1, null) },
                "statuses" to { workflows.statuses(it, project.id) },
            )
        val closed =
            mapOf<String, (Actor) -> Unit>(
                "deploy" to { workflows.create(it, project.id, draft("other")) },
                "bind" to { workflows.bind(it, project.id, epic, definition.id) },
                "dry run" to { migrations.dryRun(it, project.id, field.id, toNumber) },
                "run" to { migrations.run(it, project.id, field.id, 1, toNumber, OnImpossible.ABORT, 0, 0) },
            )
        val global =
            mapOf<String, (Actor) -> Unit>(
                "deploy globally" to { workflows.create(it, null, draft("global")) },
                "dry run globally" to { migrations.dryRun(it, null, globalField.id, toNumber) },
                "run globally" to { migrations.run(it, null, globalField.id, 1, toNumber, OnImpossible.ABORT, 0, 0) },
            )
        // Suchen darf ein Agent (Spec S1-7 4.4), aber nur mit einem gültigen Token.
        val searching =
            mapOf<String, (Actor) -> Unit>(
                "search" to { search.search(it, project.id, WorkItemQuery()) },
                "search everywhere" to { search.search(it, null, WorkItemQuery()) {} },
                "fields" to { search.fields(it, null) {} },
                "people" to { search.people(it, null, null) {} },
            )
        // Das Projekt lässt Agenten zu; es liegt also am Token.
        val valid = lead.agent()
        val agent = Actor.agent(lead.id, UUID.randomUUID())

        // Der Token gilt nicht; mehr erfährt niemand (Spec S1-7 4.4, Schritt 1).
        assertAnswers(tickets, agent, tokenInvalid)
        assertAnswers(searching, agent, tokenInvalid)
        assertAnswers(tickets, Actor.SYSTEM, projectNotFound)
        assertAnswers(searching, Actor.SYSTEM, forbidden)
        for (actor in listOf(agent, Actor.SYSTEM)) assertAnswers(global, actor, forbidden)
        // Verwaltung ist Agenten verwehrt, gleich was der Auftraggeber sieht; das System sieht das Projekt nicht.
        assertAnswers(closed, agent, forbidden)
        assertAnswers(closed, Actor.SYSTEM, projectNotFound)
        assertAnswers(closed + global, valid, forbidden)
        assertAnswers(searching, valid, "allowed")
        assertThat(historySize()).isEqualTo(before)
        // Dieselben Aufrufe gelingen dem Menschen in dieser Reihenfolge; an ihnen selbst liegt es also nicht.
        assertAnswers(tickets - "reopen", lead, "allowed")
        assertAnswers(closed + global + searching, lead, "allowed")
        assertAnswers(tickets.filterKeys { it == "reopen" }, lead, stale)
    }

    /** Vergleicht alle Aufrufe auf einmal, damit ein Fehlschlag jeden offenen nennt. */
    private fun assertAnswers(
        calls: Map<String, (Actor) -> Unit>,
        actor: Actor,
        expected: Any,
    ) = assertThat(
        calls.mapValues { (_, call) ->
            answer { call(actor) }
        },
    ).describedAs(actor.kind.key).isEqualTo(calls.mapValues { expected })
}
