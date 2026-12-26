package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.common.UuidV7
import org.protrack.identity.Accounts
import org.protrack.project.PermissionAction
import org.protrack.project.ProjectAccess
import org.protrack.project.Projects
import org.protrack.project.Roles
import org.protrack.testsupport.AgentsActConfig
import org.protrack.workflow.expression.ExpressionChecker
import org.protrack.workflow.expression.ExpressionEvaluator
import org.protrack.workflow.internal.BpmnGenerator
import org.protrack.workflow.internal.ConditionCompiler
import org.protrack.workflow.internal.ConditionRules
import org.protrack.workflow.internal.EngineInstances
import org.protrack.workflow.internal.JdbcTicketWorkflow
import org.protrack.workflow.internal.JdbcWorkflowModelRegistry
import org.protrack.workflow.internal.TableWorkflowRuntime
import org.protrack.workflow.internal.TicketConditions
import org.protrack.workflow.internal.WorkflowStateStore
import org.protrack.workitem.Change
import org.protrack.workitem.Field
import org.protrack.workitem.FieldDraft
import org.protrack.workitem.FieldType
import org.protrack.workitem.Fields
import org.protrack.workitem.GateLock
import org.protrack.workitem.HistoryStatus
import org.protrack.workitem.NewWorkItem
import org.protrack.workitem.OptionDraft
import org.protrack.workitem.WorkItem
import org.protrack.workitem.WorkItemChange
import org.protrack.workitem.WorkItemCreated
import org.protrack.workitem.WorkItemGate
import org.protrack.workitem.WorkItemHistory
import org.protrack.workitem.WorkItemTypes
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.context.ApplicationEvent
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.PayloadApplicationEvent
import org.springframework.context.annotation.Import
import org.springframework.context.event.SmartApplicationListener
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.support.TransactionTemplate
import java.lang.reflect.Proxy
import java.time.Clock
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/** Status, Übergänge und Wiedereröffnen am Ticket (Spec S1-3, 6.3 bis 6.6, 7.2). */
@Import(AgentsActConfig::class)
class TicketWorkflowIT : TicketWorkflowTestBase() {
    @Autowired lateinit var gate: WorkItemGate

    @Autowired lateinit var history: WorkItemHistory

    @Autowired lateinit var projectAccess: ProjectAccess

    @Autowired lateinit var registry: WorkflowModelRegistry

    @Autowired lateinit var projector: StatusProjector

    @Autowired lateinit var checker: ExpressionChecker

    @Autowired lateinit var evaluator: ExpressionEvaluator

    @Autowired lateinit var engine: EngineInstances

    @Autowired lateinit var context: ConfigurableApplicationContext

    @Autowired private lateinit var conditions: TicketConditions

    @Autowired lateinit var types: WorkItemTypes

    @Autowired lateinit var roles: Roles

    @Autowired lateinit var accounts: Accounts

    @Autowired lateinit var projects: Projects

    @Autowired lateinit var clock: Clock

    // Anlegen

    @Test
    fun `a new ticket starts in the bound workflow, project before global before default`() {
        val inDefault = state(newTicket())
        val global = create(draft("global"), scope = null)
        bind(epic, global.id, null)
        val inGlobal = state(newTicket())
        val own = create(draft("own"))
        bind(epic, own.id)
        val inProject = state(newTicket())

        assertThat(listOf(inDefault, inGlobal, inProject).map { it.definitionId }).containsExactly(defaultId, global.id, own.id)
        assertThat(inDefault.key to inDefault.status.name).isEqualTo("open" to "Offen")
        assertThat(inDefault.copy(transitions = emptyList()))
            .isEqualTo(TicketState(inDefault.status, defaultId, 1, 1, emptyList(), canReopen = false, reopenTargets = emptyList()))
        assertThat(inDefault.transitions.map { listOf(it.key.value, it.name, it.to.name, it.available) })
            .containsExactly(listOf("start_work", "Arbeit beginnen", "In Arbeit", true))
    }

    @Test
    fun `a new ticket takes the newest version, an old one keeps its own`() {
        val own = create()
        bind(epic, own.id)
        val old = newTicket()
        save(own, withReview())
        val new = newTicket()

        assertThat(listOf(old, new).map { state(it).version }).containsExactly(1, 2)
        fire(old, "start")
        fire(new, "start")
        assertThat(state(old).transitions.map { it.key.value }).containsExactly("finish", "back")
        assertThat(state(new).transitions.map { it.key.value }).containsExactly("finish", "back", "ask")
    }

    @Test
    fun `starting is no entry in the history`() {
        assertThat(history(newTicket()).map { it.field }).containsExactly("created")
    }

    @Test
    fun `without a workflow there is no ticket`() {
        val (_, version) = data.workflowStatus("broken")
        val broken = jdbc.sql("SELECT definition_id FROM workflow_definition_version WHERE id = ?").param(version).query(UUID::class.java)
        data.workflowBinding(epic, broken.single())

        assertThatThrownBy { newTicket() }.isInstanceOf(IllegalStateException::class.java)

        assertThat(listOf("work_item", "activity", "work_item_workflow").map(::count)).containsOnly(0)
        assertThat(newTicket(story).number).isEqualTo(1)
    }

    /** So behält das Board seine Kopie des Status (S1-6b): Seine Zeile entsteht, bevor der Start sie nachführt. */
    @Test
    fun `whoever adds a part of the ticket runs before the workflow starts`() {
        val board =
            object : SmartApplicationListener {
                override fun supportsEventType(eventType: Class<out ApplicationEvent>) =
                    PayloadApplicationEvent::class.java.isAssignableFrom(eventType)

                override fun getOrder() = 0

                override fun onApplicationEvent(event: ApplicationEvent) {
                    val created = (event as? PayloadApplicationEvent<*>)?.payload as? WorkItemCreated ?: return
                    // Ohne Status: Ihn trägt nur der Start nach, und nur in eine Zeile, die es schon gibt.
                    jdbc
                        .sql("INSERT INTO work_item_agile (work_item_id, project_id, rank) VALUES (:id, :projectId, 'a')")
                        .param("id", created.workItemId)
                        .param("projectId", created.projectId)
                        .update()
                }
            }
        context.addApplicationListener(board)
        try {
            newTicket()
        } finally {
            context.removeApplicationListener(board)
        }

        assertThat(jdbc.sql("SELECT status_key FROM work_item_agile").query(String::class.java).list()).containsExactly("open")
    }

    // Übergang

    @Test
    fun `a transition moves the ticket and leaves one entry`() {
        val item = newTicket()

        val moved = fire(item, "start_work", 1)

        assertThat(moved).isEqualTo(state(item))
        assertThat(moved.key to moved.revision).isEqualTo("in_progress" to 2L)
        val entry = items.activity(lead, project.id, item.number, null, 1).single()
        assertThat(entry.field to entry.causeKind).isEqualTo("status" to "direct")
        assertThat(entry.oldValue).isEqualTo(mapOf("id" to "00000000-0000-7000-8000-000000000411", "name" to "Offen"))
        assertThat(entry.newValue).isEqualTo(mapOf("id" to "00000000-0000-7000-8000-000000000412", "name" to "In Arbeit"))
        // Der Ablauf hat eine eigene Revision, das Ticket bleibt unberührt.
        assertThat(reload(item)).isEqualTo(item)
        items.update(lead, project.id, item.number, item.revision, WorkItemChange(title = Change.Set("Neu")))
        assertThat(state(item)).isEqualTo(moved)
    }

    @Test
    fun `a refused transition names its reason and changes nothing`() {
        val own = create(draft(condition = "field.priority == 1"))
        bind(epic, own.id)
        val item = newTicket()
        fire(item, "start")
        val before = state(item)

        assertThat(refusal { fire(item, "start", 1) }).isEqualTo(stale)
        assertThat(refusal { fire(item, "nowhere", 1) }).isEqualTo(stale)
        assertThat(refusal { fire(item, "nowhere") }).isEqualTo("workflow.transitionUnknown" to 409)
        assertThat(refusal { fire(item, "start") }).isEqualTo("workflow.transitionNotFromStatus" to 409)
        assertThat(refusal { fire(item, "finish") }).isEqualTo("workflow.conditionNotMet" to 409)

        assertThat(state(item)).isEqualTo(before)
        assertThat(before.available()).containsExactly("back")
        assertThat(moves(item)).hasSize(1)
    }

    /** Fristen gibt es erst mit S4-1; ein Übergang, der nur durch eine Frist feuert, ist für Menschen unbekannt. */
    @Test
    fun `a transition that only a timer fires is unknown`() {
        val model = WorkflowTestModels.withTimer(WorkflowTestModels.simple())
        registry.register(model, BpmnGenerator.toBpmnXml(model))
        val item = byId(ticketOn(model, status = "waiting"))

        assertThat(state(item).transitions.map { it.key.value }).containsExactly("answer")
        assertThat(refusal { fire(item, "auto_close") }).isEqualTo("workflow.transitionUnknown" to 409)
    }

    private fun byId(id: UUID): WorkItem {
        val number = jdbc.sql("SELECT number FROM work_item WHERE id = :id").param("id", id).query(Long::class.java)
        return items.find(lead, project.id, number.single())
    }

    // Rechte

    @Test
    fun `readers see the state but nothing they could do`() {
        val item = newTicket()
        assertThat(state(item, guest).transitions.map { it.key.value to it.available }).containsExactly("start_work" to false)
        assertThat(refusal { fire(item, "start_work", actor = guest) }).isEqualTo(forbidden)
        fire(item, "start_work")
        fire(item, "finish")

        assertThat(state(item, guest).canReopen).isFalse()
        assertThat(state(item, member).canReopen).isTrue()
        assertThat(refusal { reopen(item, actor = guest) }).isEqualTo(forbidden)
        // Schon die Revision wäre eine Auskunft über den Ablauf, die das Recht voraussetzt.
        assertThat(refusal { fire(item, "start_work", 99, guest) }).isEqualTo(forbidden)
    }

    @Test
    fun `an invisible ticket answers like a missing one`() {
        val item = newTicket()
        setLevel(item, 2)
        val calls =
            listOf<(Actor, Long) -> Unit>(
                { actor, number -> tickets.state(actor, project.id, number) },
                { actor, number -> tickets.fire(actor, project.id, number, 1, TransitionKey("start_work")) },
                { actor, number -> tickets.reopen(actor, project.id, number, 1, null) },
            )
        for (call in calls) {
            for (number in listOf(item.number, 999L)) {
                assertThat(refusal { call(member, number) }).isEqualTo(itemNotFound)
                // Das Admin-Kennzeichen öffnet keine Tickets.
                assertThat(refusal { call(admin, number) }).isEqualTo(projectNotFound)
                assertThat(refusal { call(Actor.SYSTEM, number) }).isEqualTo(projectNotFound)
            }
        }
        assertThat(state(item).revision).isEqualTo(1)
    }

    @Test
    fun `an agent moves tickets with the rights of its principal`() {
        val token = UuidV7.generate()
        val item = newTicket()

        fire(item, "start_work", actor = Actor.agent(member.id, token))

        val entry = items.activity(lead, project.id, item.number, null, 1).single()
        assertThat(listOf(entry.actorKind.key, entry.principalId, entry.tokenId)).containsExactly("agent", member.id, token)
        assertThat(refusal { fire(item, "finish", actor = Actor.agent(guest.id, token)) }).isEqualTo(forbidden)
    }

    @Test
    fun `gate and history need a running transaction`() {
        val item = newTicket()
        val old = HistoryStatus(UUID(0, 1), "Alt")
        assertThatThrownBy { gate.require(lead, project.id, item.number, PermissionAction.VIEW, GateLock.NONE) }
            .isInstanceOf(IllegalTransactionStateException::class.java)
        assertThatThrownBy { history.statusChanged(lead, item.id, old, old) }
            .isInstanceOf(IllegalTransactionStateException::class.java)
    }

    // Bedingungen

    private fun field(
        key: String,
        type: FieldType,
        vararg options: String,
        scope: UUID? = null,
    ): Field {
        val field = fields.create(scope, FieldDraft(key, key, type))
        fields.bind(scope, epic, field.id, false, null, 0)
        return if (options.isEmpty()) field else fields.setOptions(scope, field.id, 1, options.map { OptionDraft(null, it) })
    }

    /** Ticket mit Priorität 2, Verantwortlichem, Beschreibung und je einem Wert in den Feldern aus dem Test. */
    @Test
    fun `conditions read every field of the table`() {
        val note = field("note", FieldType.TEXT)
        val amount = field("the-amount", FieldType.NUMBER)
        val due = field("due", FieldType.DATE)
        val ok = field("ok", FieldType.BOOLEAN)
        val color = field("color", FieldType.SELECT, "Rot", "Blau")
        val checkedBy = field("checked-by", FieldType.USER)
        val own = field("own-note", FieldType.TEXT, scope = project.id)
        val (red, blue) = color.options.map { it.id }
        val holds =
            arrayOf(
                "field.priority == 2",
                "field.priority < 3",
                "field.owner == '${member.id}'",
                "field.reporter == '${lead.id}'",
                "field.type == 'epic'",
                "field.has_description == true",
                "field.cf_note == 'abc'",
                "field.cf_the_amount > 2",
                "field.cf_the_amount < 3",
                "field.cf_the_amount != 2",
                "field.cf_due < today()",
                "daysBetween(field.cf_due, today()) > 300",
                "field.cf_ok == false",
                "field.cf_color == '$red'",
                "field.cf_color != '$blue'",
                "field.cf_checked_by == '${member.id}'",
                "field.cf_own_note == 'x'",
                "hasRole('lead')",
            )
        val fails =
            arrayOf(
                "field.priority == null",
                "field.owner == null",
                "field.type != 'epic'",
                "field.has_description == false",
                "field.cf_note == 'ABC'",
                "field.cf_note == null",
                "field.cf_the_amount == 2",
                "field.cf_due == null",
                "field.cf_ok == true",
                "field.cf_color == '$blue'",
                "hasRole('guest')",
            )
        val all = holds + fails
        bind(epic, create(guarded(*all)).id)
        val values =
            mapOf(
                note.id to json("\"abc\""),
                amount.id to json("2.5"),
                due.id to json("\"2020-01-31\""),
                ok.id to json("false"),
                color.id to json("\"$red\""),
                checkedBy.id to json("\"${member.id}\""),
                own.id to json("\"x\""),
            )
        val item = newTicket(new = NewWorkItem(epic, "T", "Text", ownerId = member.id, priority = 2, fields = values))

        assertThat(met(item, *all)).containsExactly(*holds)
        assertThat(refusal { fire(item, "t${holds.size}") }).isEqualTo("workflow.conditionNotMet" to 409)
        assertThat(fire(item, "t0").key).isEqualTo("doing")
    }

    @Test
    fun `an empty or unbound field is empty`() {
        val note = field("note", FieldType.TEXT)
        val all =
            arrayOf(
                "field.cf_note == null",
                "field.cf_note != 'x'",
                "field.cf_note == 'x'",
                "field.priority == null",
                "field.priority < 3",
                "field.priority > 3",
                "field.has_description == false",
                "field.owner == null",
            )
        val whenEmpty = arrayOf(all[0], all[1], all[3], all[6], all[7])
        bind(epic, create(guarded(*all)).id)
        val item = newTicket()
        assertThat(met(item, *all)).containsExactly(*whenEmpty)

        val filled = newTicket(new = NewWorkItem(epic, "T", " \n ", fields = mapOf(note.id to json("\"x\""))))
        assertThat(met(filled, *all)).contains(all[2], all[6]).doesNotContain(all[0], all[1])
        fields.unbind(null, epic, note.id)
        assertThat(met(filled, *all)).containsExactly(*whenEmpty)
    }

    @Test
    fun `a deleted field meets no condition, whatever the operator`() {
        val note = field("note", FieldType.TEXT)
        val all = arrayOf("field.cf_note != 'x'", "field.cf_note == null", "field.cf_note != null", "field.cf_note == 'x'")
        bind(epic, create(guarded(*all)).id)
        val item = newTicket()
        assertThat(met(item, *all)).containsExactly(all[0], all[1])

        fields.unbind(null, epic, note.id)
        fields.delete(null, note.id)

        assertThat(met(item, *all)).isEmpty()
        all.indices.forEach { assertThat(refusal { fire(item, "t$it") }).isEqualTo("workflow.conditionNotMet" to 409) }
        assertThat(fire(item, "plain").key).isEqualTo("doing")
    }

    @Test
    fun `a changed data type meets no condition written for the old one`() {
        val field = boundField(FieldType.TEXT, scope = project.id)
        val all = arrayOf("field.cf_field != 'x'", "field.cf_field == '5'", "field.cf_field == null", "field.cf_field != null")
        bind(epic, create(guarded(*all)).id)
        val item = newTicket(new = NewWorkItem(epic, "T", fields = mapOf(field.id to json("\"5\""))))
        assertThat(met(item, *all)).containsExactly(all[0], all[1], all[3])

        run(field, FieldType.NUMBER)
        // `null` passt zu jedem Datentyp außer der Mehrfachauswahl und bleibt damit gültig (Spec 6.4).
        assertThat(met(item, *all)).containsExactly(all[3])
        assertThat(refusal { fire(item, "t0") }).isEqualTo("workflow.conditionNotMet" to 409)

        run(field, FieldType.TEXT)
        run(field, FieldType.SELECT, create = true)
        run(field, FieldType.MULTI_SELECT)
        assertThat(met(item, *all)).isEmpty()
        all.indices.forEach { assertThat(refusal { fire(item, "t$it") }).isEqualTo("workflow.conditionNotMet" to 409) }
    }

    /** Zwei Wege aus dem Startstatus, der eine mit `== [id]`, der andere mit `!= [id]` am Feld `field`; `plain` ist frei. */
    private fun guardedById(id: UUID) =
        WorkflowDraft(
            "own",
            "Nach ID",
            StatusKey("open"),
            listOf(status("open"), status("doing"), status("same"), status("other"), status("done", StatusCategory.DONE)),
            listOf(
                step("plain", "open", "doing"),
                step("to_same", "open", "same", "field.cf_field == '$id'"),
                step("to_other", "open", "other", "field.cf_field != '$id'"),
            ) + listOf("doing", "same", "other").map { step("close_$it", it, "done") },
        )

    /**
     * Je ein offenes und ein geschlossenes Ticket mit den Werten [first] und [second]; die Bedingungen nennen [first]. Nach [change]
     * bezeichnet dessen ID nichts mehr: Kein Weg ist offen, auch nicht der mit `!=`, bis jemand die Bedingung neu setzt.
     */
    private fun closesBothWays(
        field: Field,
        first: UUID,
        second: UUID,
        change: () -> Unit,
    ) {
        val own = create(guardedById(first))
        bind(epic, own.id)

        fun ticket(value: UUID) = newTicket(new = NewWorkItem(epic, "T", fields = mapOf(field.id to json("\"$value\""))))
        val open = listOf(first, second).map(::ticket)
        val closed = listOf(first, second).map(::ticket).onEach { item -> listOf("plain", "close_doing").forEach { fire(item, it) } }
        assertThat(open.map { state(it).available() }).containsExactly(listOf("plain", "to_same"), listOf("plain", "to_other"))
        assertThat(closed.map { state(it).targets() })
            .containsExactly(listOf("open", "doing", "same"), listOf("open", "doing", "other"))

        change()

        for (item in open) {
            assertThat(state(item).available()).containsExactly("plain")
            for (way in listOf("to_same", "to_other")) {
                assertThat(refusal { fire(item, way) }).`as`(way).isEqualTo("workflow.conditionNotMet" to 409)
            }
        }
        for (item in closed) {
            assertThat(state(item).targets()).containsExactly("open", "doing")
            for (way in listOf("same", "other")) assertThat(refusal { reopen(item, way) }).`as`(way).isEqualTo(targetInvalid)
        }
        val again = catchThrowableOfType(WorkflowException::class.java) { save(own, guardedById(first).copy(key = null)) }
        assertThat(again.conditions.map { it.transition.value to it.problem })
            .containsExactly("to_same" to ConditionProblem.VALUE_INVALID, "to_other" to ConditionProblem.VALUE_INVALID)
    }

    @Test
    fun `an option opens no way once its field is text`() {
        val field = boundField(FieldType.SELECT, "Rot", "Blau", scope = project.id)
        closesBothWays(field, field.options[0].id, field.options[1].id) { run(field, FieldType.TEXT) }
    }

    @Test
    fun `an option opens no way once its field was text in between`() {
        val field = boundField(FieldType.SELECT, "Rot", "Blau", scope = project.id)
        closesBothWays(field, field.options[0].id, field.options[1].id) {
            run(field, FieldType.TEXT)
            run(field, FieldType.SELECT, create = true)
            assertThat(current(field).options.map { it.name }).containsExactlyInAnyOrder("Rot", "Blau")
        }
    }

    @Test
    fun `an account opens no way once its field is text`() {
        val field = boundField(FieldType.USER, scope = project.id)
        closesBothWays(field, member.id, lead.id) { run(field, FieldType.TEXT) }
    }

    @Test
    fun `an archived option still counts`() {
        val field = boundField(FieldType.SELECT, "Rot", "Blau", scope = project.id)
        val (red, blue) = field.options
        val own = create(guardedById(red.id))
        bind(epic, own.id)
        val (open, closed) = List(2) { newTicket(new = NewWorkItem(epic, "T", fields = mapOf(field.id to json("\"${red.id}\"")))) }
        listOf("plain", "close_doing").forEach { fire(closed, it) }

        fields.setOptions(project.id, field.id, 2, listOf(OptionDraft(red.id, "Rot", archived = true), OptionDraft(blue.id, "Blau")))

        assertThat(state(open).available()).containsExactly("plain", "to_same")
        assertThat(fire(open, "to_same").key).isEqualTo("same")
        assertThat(state(closed).targets()).containsExactly("open", "doing", "same")
        assertThat(save(own, guardedById(red.id).copy(key = null, name = "Neu")).name).isEqualTo("Neu")
    }

    @Test
    fun `a removed option opens no way`() {
        val field = boundField(FieldType.SELECT, "Rot", "Blau", scope = project.id)
        val (red, blue) = field.options
        bind(epic, create(guardedById(red.id)).id)
        val (open, closed) = List(2) { newTicket(new = NewWorkItem(epic, "T", fields = mapOf(field.id to json("\"${blue.id}\"")))) }
        listOf("plain", "close_doing").forEach { fire(closed, it) }
        assertThat(state(open).available()).containsExactly("plain", "to_other")

        fields.setOptions(project.id, field.id, 2, listOf(OptionDraft(blue.id, "Blau")))

        assertThat(state(open).available()).containsExactly("plain")
        assertThat(refusal { fire(open, "to_other") }).isEqualTo("workflow.conditionNotMet" to 409)
        assertThat(state(closed).targets()).containsExactly("open", "doing")
        assertThat(refusal { reopen(closed, "other") }).isEqualTo(targetInvalid)
    }

    /** Ein globaler Workflow nennt nur globale Felder; ein später angelegtes Projektfeld mit demselben Namen zählt nicht. */
    @Test
    fun `a global definition never reads a field of the project`() {
        val note = field("note", FieldType.TEXT)
        val all = arrayOf("field.cf_note != 'x'")
        bind(epic, create(guarded(*all), scope = null).id, null)
        fields.unbind(null, epic, note.id)
        fields.delete(null, note.id)
        field("note", FieldType.TEXT, scope = project.id)

        assertThat(met(newTicket(), *all)).isEmpty()
    }

    @Test
    fun `roles count through a group, for agents those of the principal, and not once deleted`() {
        val role = data.role("extra")
        val all = arrayOf("hasRole('extra')", "hasRole('member')")
        bind(epic, create(guarded(*all)).id)
        val item = newTicket()
        assertThat(met(item, *all, actor = member)).containsExactly(all[1])

        val group = data.group("extra-g").also { data.groupMember(it, member.id) }
        data.member(project.id, role, group)
        assertThat(met(item, *all, actor = member)).containsExactly(*all)
        assertThat(met(item, *all, actor = Actor.agent(member.id, UuidV7.generate()))).containsExactly(*all)
        assertThat(met(item, *all, actor = lead)).isEmpty()

        jdbc.sql("DELETE FROM project_member WHERE role_id = :id").param("id", role).update()
        jdbc.sql("DELETE FROM role WHERE id = :id").param("id", role).update()
        assertThat(met(item, *all, actor = member)).containsExactly(all[1])
        assertThat(refusal { fire(item, "t0", actor = member) }).isEqualTo("workflow.conditionNotMet" to 409)
    }

    /** Kiritimati ist Pago Pago 25 Stunden voraus: Dort ist nie derselbe Tag, gleich wann der Test läuft. */
    @Test
    fun `today is the day in the time zone of the project`() {
        val due = field("due", FieldType.DATE)
        bind(epic, create(guarded("field.cf_due <= today()")).id)
        val today = LocalDate.now(ZoneId.of("Pacific/Kiritimati"))
        val item = newTicket(new = NewWorkItem(epic, "T", fields = mapOf(due.id to json("\"$today\""))))

        val available =
            listOf("Pacific/Kiritimati", "Pacific/Pago_Pago").map { zone ->
                jdbc
                    .sql("UPDATE project SET time_zone = :zone WHERE id = :id")
                    .param("zone", zone)
                    .param("id", project.id)
                    .update()
                "t0" in state(item).available()
            }

        assertThat(available).containsExactly(true, false)
    }

    // Wiedereröffnen

    private fun closed(
        workflow: Workflow,
        type: UUID = epic,
    ): WorkItem {
        bind(type, workflow.id)
        return newTicket(type).also {
            fire(it, "start")
            fire(it, "finish")
        }
    }

    @Test
    fun `a closed ticket goes back to its last open status`() {
        val item = closed(create())
        val end = state(item)
        assertThat(listOf(end.key, end.canReopen, end.transitions, lastOpen(item))).containsExactly("done", true, emptyList<Any>(), "doing")

        val open = reopen(item)

        assertThat(open).isEqualTo(state(item))
        assertThat(Triple(open.key, open.revision, open.canReopen)).isEqualTo(Triple("doing", 4L, false))
        assertThat(lastOpen(item)).isNull()
        assertThat(moves(item)).containsExactly(
            "Name open" to "Name doing",
            "Name doing" to "Name done",
            "Name done" to "Name doing",
        )
    }

    @Test
    fun `reopening begins in the newest version of the workflow bound today`() {
        val own = create()
        val first = closed(own)
        save(own, withReview())
        assertThat(reopen(first).version).isEqualTo(2)

        val second = closed(own)
        val other = create(withReview(draft("other").renamed("doing", "Anders")))
        bind(epic, other.id)
        val open = reopen(second)

        assertThat(Triple(open.definitionId, open.version, open.status.name)).isEqualTo(Triple(other.id, 1, "Anders"))
        assertThat(moves(second).last()).isEqualTo("Name done" to "Anders")
        assertThat(fire(second, "ask").key).isEqualTo("review")
    }

    /** Bliebe `last_open_status_id` stehen, hielte es die Definition über den Fremdschlüssel fest. */
    @Test
    fun `a definition left by reopening can be deleted and the history stays readable`() {
        val own = create()
        val item = closed(own)
        bind(epic, defaultId)
        reopen(item, "open")

        delete(own)

        assertThat(moves(item)).endsWith("Name done" to "Offen")
    }

    @Test
    fun `without a usable last status the target must be named`() {
        val required = "workflow.targetStatusRequired" to 409
        val item = closed(create())
        // Vorgabe: kennt den Schlüssel `doing` nicht.
        bind(epic, defaultId)
        assertThat(refusal { reopen(item) }).isEqualTo(required)

        // Dort ist `doing` ein End-Status.
        val ends =
            draft("ends").copy(
                statuses = listOf(status("open"), status("doing", StatusCategory.DONE)),
                transitions = listOf(step("end", "open", "doing")),
            )
        bind(epic, create(ends).id)
        assertThat(refusal { reopen(item) }).isEqualTo(required)
        assertThat(state(item).key to moves(item).size).isEqualTo("done" to 2)

        // Messdaten: geschlossen ohne letzten offenen Status.
        val own = workflows.usableIn(project.id, withUsage = false).single { it.key == "own" }
        val bare = byId(ticketOn(own.model!!, story, status = "done"))
        assertThat(refusal { reopen(bare) }).isEqualTo(required)
        assertThat(reopen(bare, "in_progress").status.name).isEqualTo("In Arbeit")
    }

    @Test
    fun `a chosen target wins but must be an open status of the bound workflow`() {
        val item = closed(create())
        for (target in listOf("done", "nowhere", "in_progress")) {
            assertThat(refusal { reopen(item, target) }).`as`(target).isEqualTo("workflow.targetStatusInvalid" to 409)
        }
        assertThat(reopen(item, "open").key).isEqualTo("open")
    }

    /** Kreis open ⇄ doing; review nur mit der Rolle `lead`, qa nur bei Priorität 1, behind liegt hinter review. */
    private fun twoGuards() =
        WorkflowDraft(
            "guards",
            "Zwei Bedingungen",
            StatusKey("open"),
            listOf(
                status("open"),
                status("behind", StatusCategory.IN_PROGRESS),
                status("doing", StatusCategory.IN_PROGRESS),
                status("review", StatusCategory.IN_PROGRESS),
                status("qa", StatusCategory.IN_PROGRESS),
                status("done", StatusCategory.DONE),
            ),
            listOf(
                step("start", "open", "doing"),
                step("back", "doing", "open"),
                step("ask", "doing", "review", "hasRole('lead')"),
                step("rework", "review", "doing"),
                step("check", "doing", "qa", "field.priority == 1"),
                step("deepen", "review", "behind"),
                step("finish", "doing", "done"),
                step("accept", "review", "done"),
                step("pass", "qa", "done"),
                step("close", "behind", "done"),
            ),
        )

    private fun TicketState.targets() = reopenTargets.map { it.key.value }

    private val targetInvalid = "workflow.targetStatusInvalid" to 409

    @Test
    fun `reopening does not lead around a condition, not even behind it`() {
        bind(epic, create(twoGuards()).id)
        val item = newTicket()
        fire(item, "start", actor = member)
        fire(item, "finish", actor = member)

        for (target in listOf("review", "behind", "qa")) {
            assertThat(refusal { reopen(item, target, actor = member) }).`as`(target).isEqualTo(targetInvalid)
        }
        assertThat(state(item).revision to moves(item).size).isEqualTo(3L to 2)
        assertThat(refusal { reopen(item, "qa") }).isEqualTo(targetInvalid)
        assertThat(reopen(item, "behind").key).isEqualTo("behind")
    }

    @Test
    fun `the last open status is allowed whatever its condition says`() {
        bind(epic, create(twoGuards()).id)
        val item = newTicket()
        listOf("start", "ask", "accept").forEach { fire(item, it) }

        assertThat(state(item, member).targets()).containsExactly("open", "doing", "review")
        // Der letzte Status zählt nur für sich, nicht als Anfang eines Wegs.
        assertThat(refusal { reopen(item, "behind", actor = member) }).isEqualTo(targetInvalid)
        assertThat(reopen(item, "review", actor = member).key).isEqualTo("review")
    }

    @Test
    fun `the targets named are exactly those reopening accepts`() {
        val model = create(twoGuards())
        bind(epic, model.id)
        val seen = mutableSetOf<List<String>>()
        for (path in listOf(listOf("start", "finish"), listOf("start", "ask", "accept"), listOf("start", "ask", "deepen", "close"))) {
            for (priority in listOf(1, 2)) {
                val item = newTicket(new = NewWorkItem(epic, "T", priority = priority))
                path.forEach { fire(item, it) }
                for (actor in listOf(lead, member)) {
                    val accepted =
                        model.model!!.statuses.map { it.key.value }.filter { target ->
                            TransactionTemplate(transactions).execute { transaction ->
                                transaction.setRollbackOnly()
                                refusal { reopen(item, target, actor = actor) } == null
                            }
                        }
                    assertThat(state(item, actor).targets()).`as`("$path $priority").isEqualTo(accepted)
                    seen += accepted
                }
                assertThat(state(item, guest).targets()).isEmpty()
            }
        }
        assertThat(seen).hasSizeGreaterThan(4)
        val open = newTicket()
        assertThat(state(open).targets()).isEmpty()
        assertThat(fire(open, "start").targets()).isEmpty()
        assertThat(fire(open, "finish").targets()).containsExactly("open", "behind", "doing", "review")
        assertThat(reopen(open).targets()).isEmpty()
    }

    /** Aus dem Editor kommt keine Frist (S4-1); hier steht sie deshalb direkt im BPMN der Version. */
    @Test
    fun `a transition only a timer fires is no way to a target`() {
        val own = create(twoGuards())
        bind(epic, own.id)
        val item = newTicket()
        listOf("start", "finish").forEach { fire(item, it) }
        val timed =
            own.model!!.let { model ->
                model.copy(
                    definitionVersionId = UuidV7.generate(),
                    version = 2,
                    transitions =
                        model.transitions.map {
                            if (it.key.value == "check") it.copy(condition = null, timerAfter = Duration.ofDays(1)) else it
                        },
                )
            }
        jdbc
            .sql(
                "INSERT INTO workflow_definition_version (id, definition_id, version, bpmn_xml, needs_engine) " +
                    "VALUES (:id, :definitionId, 2, :bpmn, true)",
            ).param("id", timed.definitionVersionId)
            .param("definitionId", own.id)
            .param("bpmn", BpmnGenerator.toBpmnXml(timed))
            .update()

        assertThat(state(item).targets()).containsExactly("open", "behind", "doing", "review")
        assertThat(refusal { reopen(item, "qa") }).isEqualTo(targetInvalid)
    }

    /** Übergänge und Ziele werten viele Bedingungen aus, hier auch aus einer globalen und einer eigenen Definition. */
    @Test
    fun `fields, roles, accounts, type and time zone are read once per request`() {
        val conditions =
            arrayOf("field.type == 'epic'", "field.type != 'x'", "hasRole('lead')", "hasRole('member')", "field.cf_field == null") +
                arrayOf("field.cf_field != today()", "field.cf_field == today()", "field.priority == null") +
                arrayOf("field.owner != '${member.id}'", "field.reporter == '${lead.id}'")
        boundField(FieldType.DATE)
        val global = create(guarded(*conditions, key = "global"), scope = null)
        bind(epic, global.id, null)
        val item = newTicket()
        bind(epic, create(guarded(*conditions, key = "own")).id)
        val reads = mutableListOf<String>()

        fun <T : Any> counted(
            type: Class<T>,
            real: T,
        ): T =
            type.cast(
                Proxy.newProxyInstance(type.classLoader, arrayOf(type)) { _, method, args ->
                    reads += "${type.simpleName}.${method.name}"
                    method.invoke(real, *args.orEmpty())
                },
            )
        val counting =
            TicketConditions(
                ConditionRules(
                    counted(Fields::class.java, fields),
                    counted(Roles::class.java, roles),
                    counted(Accounts::class.java, accounts),
                ),
                ConditionCompiler(checker),
                evaluator,
                counted(WorkItemTypes::class.java, types),
                counted(Projects::class.java, projects),
                counted(ProjectAccess::class.java, projectAccess),
                clock,
            )
        val once =
            listOf("Accounts.list", "Fields.usableIn", "ProjectAccess.roleKeys", "Projects.find", "Roles.list", "WorkItemTypes.usableIn")

        assertThat(inTransaction { restarted(counting).state(lead, project.id, item.number) }.available()).hasSize(9)
        assertThat(reads).containsExactlyInAnyOrderElementsOf(once)
        reads.clear()
        fire(item, "plain")
        val closed = inTransaction { restarted(counting).fire(lead, project.id, item.number, 2, TransitionKey("finish")) }
        assertThat(closed.targets()).containsExactly("open", "doing")
        assertThat(reads).doesNotHaveDuplicates()
    }

    /** Nur Messdaten: Dort ist die gebundene Version leer. Das Ticket bleibt lesbar. */
    @Test
    fun `a closed ticket stays readable when the bound workflow is not`() {
        val item = newTicket()
        listOf("start_work", "finish").forEach { fire(item, it) }
        val (_, version) = data.workflowStatus("broken")
        val broken = jdbc.sql("SELECT definition_id FROM workflow_definition_version WHERE id = ?").param(version).query(UUID::class.java)
        data.workflowBinding(epic, broken.single())

        assertThat(state(item).let { Triple(it.key, it.canReopen, it.targets()) }).isEqualTo(Triple("done", true, emptyList<String>()))
    }

    @Test
    fun `only a closed ticket is reopened, and only with the current revision`() {
        val item = closed(create())
        assertThat(refusal { reopen(item, revision = 2) }).isEqualTo(stale)
        reopen(item)

        assertThat(refusal { reopen(item, revision = 3) }).isEqualTo(stale)
        assertThat(refusal { reopen(item) }).isEqualTo("workflow.notClosed" to 409)
        assertThat(refusal { reopen(item, "open") }).isEqualTo("workflow.notClosed" to 409)
        assertThat(moves(item)).hasSize(3)
    }

    // Alte Versionen

    /** Wie nach einem Neustart: Kein Aufbau ist gemerkt, alles kommt aus der Datenbank. */
    private fun restarted(conditions: TicketConditions = this.conditions): TicketWorkflow {
        val fresh = JdbcWorkflowModelRegistry(jdbc, checker)
        val store = WorkflowStateStore(jdbc, fresh)
        val runtime =
            TableWorkflowRuntime(
                store,
                fresh,
                projector,
                ConditionCompiler(checker),
                evaluator,
                TransactionTemplate(transactions),
                engine,
            )
        return JdbcTicketWorkflow(jdbc, gate, history, projectAccess, runtime, store, fresh, workflows, conditions)
    }

    @Test
    fun `a renamed status shows its new name on an old version, before and after a restart`() {
        val own = create()
        bind(epic, own.id)
        val item = newTicket()
        fire(item, "start")
        val renamed = withReview(draft(key = null).renamed("doing", "Läuft", StatusCategory.OPEN).renamed("done", "Fertig"))
        save(own, renamed)

        val warm = state(item)
        val cold = inTransaction { restarted().state(lead, project.id, item.number) }

        assertThat(cold).isEqualTo(warm)
        assertThat(listOf(warm.version, warm.status.name, warm.status.category)).containsExactly(1, "Läuft", StatusCategory.OPEN)
        assertThat(warm.transitions.map { it.to.name }).containsExactly("Fertig", "Name open")
    }

    @Test
    fun `after a restart a ticket on an old version moves on and is reopened`() {
        val own = create()
        bind(epic, own.id)
        val item = newTicket()
        fire(item, "start")
        save(own, withReview())
        val after = restarted()

        val closed = inTransaction { after.fire(lead, project.id, item.number, 2, TransitionKey("finish")) }
        assertThat(Triple(closed.key, closed.version, closed.canReopen)).isEqualTo(Triple("done", 1, true))
        val open = inTransaction { after.reopen(lead, project.id, item.number, 3, null) }

        assertThat(Triple(open.key, open.version, open.revision)).isEqualTo(Triple("doing", 2, 4L))
        assertThat(moves(item)).hasSize(3)
    }
}
