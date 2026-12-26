package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.common.UuidV7
import org.protrack.testsupport.TestData.Companion.DEFAULT_WORKFLOW
import org.protrack.workflow.StatusCategory.DONE
import org.protrack.workflow.StatusCategory.IN_PROGRESS
import org.protrack.workflow.StatusCategory.OPEN
import org.protrack.workflow.expression.ConditionContext
import org.protrack.workflow.expression.ExpressionChecker
import org.protrack.workflow.expression.ExpressionEvaluator
import org.protrack.workflow.internal.BpmnGenerator
import org.protrack.workflow.internal.ConditionCompiler
import org.protrack.workflow.internal.EngineInstances
import org.protrack.workflow.internal.JdbcWorkflowModelRegistry
import org.protrack.workflow.internal.TableWorkflowRuntime
import org.protrack.workflow.internal.WorkflowStateStore
import org.protrack.workitem.FieldDraft
import org.protrack.workitem.FieldType
import org.protrack.workitem.WorkItemTypes
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.IllegalTransactionStateException
import org.springframework.transaction.support.TransactionTemplate
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID

/** Definitionen, Versionen und Bindungen (Spec S1-3, 6.1, 6.2, 6.6). */
class WorkflowsIT : WorkflowsTestBase() {
    @Autowired lateinit var types: WorkItemTypes

    @Autowired lateinit var registry: WorkflowModelRegistry

    @Autowired lateinit var checker: ExpressionChecker

    @Autowired lateinit var evaluator: ExpressionEvaluator

    @Autowired lateinit var projector: StatusProjector

    @Autowired lateinit var engine: EngineInstances

    private val noContext =
        object : ConditionContext {
            override fun field(name: String): Any? = null

            override fun hasRole(roleKey: String) = false

            override val now: Instant = Instant.EPOCH
            override val zone: ZoneId = ZoneOffset.UTC
        }

    private fun versionRow(versionId: UUID) =
        jdbc
            .sql("SELECT version, bpmn_xml, needs_engine, created_by FROM workflow_definition_version WHERE id = :id")
            .param("id", versionId)
            .query()
            .singleRow()

    @Test
    fun `the default is global, fixed and readable`() {
        val default = workflows.global().single()

        assertThat(default)
            .isEqualTo(Workflow(defaultId, "simple", "Einfach", null, true, 1, DEFAULT_WORKFLOW, inUse = false, revision = 1))
        assertThat(workflows.usableIn(project.id, withUsage = true)).containsExactly(default.copy(inUse = null))
    }

    @Test
    fun `create stores version 1 with its author and returns what a reader sees`() {
        val created = create(draft(condition = "field.priority < 3"))

        assertThat(created.copy(model = null)).isEqualTo(Workflow(created.id, "own", "Eigener", project.id, false, 1, null, false, 1))
        val model = created.model!!
        assertThat(model.initial).isEqualTo(StatusKey("open"))
        assertThat(model.statuses.map { listOf(it.key.value, it.name, it.category, it.isEnd) }).containsExactly(
            listOf("open", "Name open", OPEN, false),
            listOf("doing", "Name doing", IN_PROGRESS, false),
            listOf("done", "Name done", DONE, true),
        )
        assertThat(model.transitions.map { it.key.value to it.condition })
            .containsExactly("start" to null, "finish" to "field.priority < 3", "back" to null)
        val default = workflows.global().single().copy(inUse = null)
        assertThat(workflows.usableIn(project.id, withUsage = true)).containsExactly(created, default)
        assertThat(workflows.usableIn(project.id, withUsage = false)).containsExactly(created.copy(inUse = null), default)
        assertThat(versionRow(model.definitionVersionId)).isEqualTo(
            mapOf("version" to 1, "bpmn_xml" to BpmnGenerator.toBpmnXml(model), "needs_engine" to false, "created_by" to lead.id),
        )
    }

    @Test
    fun `definitions of another project stay unknown`() {
        val far = secondProject().id
        val own = create()
        val global = create(draft("shared"), scope = null)

        assertThat(workflows.usableIn(far, withUsage = true).map { it.key }).containsExactly("shared", "simple")
        assertThat(workflows.global().map { it.key }).containsExactly("shared", "simple")
        val notFound = "workflow.notFound" to 404
        assertThat(problem { workflows.save(lead, far, own.id, 1, draft(null)) }).isEqualTo(notFound)
        assertThat(problem { workflows.delete(lead, far, own.id) }).isEqualTo(notFound)
        assertThat(problem { workflows.save(admin, null, own.id, 1, draft(null)) }).isEqualTo(notFound)
        // Eine globale Definition ändert man nicht über das Projekt.
        assertThat(problem { workflows.save(lead, project.id, global.id, 1, draft(null)) }).isEqualTo(notFound)
        assertThat(problem { workflows.delete(lead, project.id, global.id) }).isEqualTo(notFound)
        assertThat(problem { workflows.delete(admin, null, UUID.randomUUID()) }).isEqualTo(notFound)
    }

    @Test
    fun `key has the form of type keys and is free globally and in the project`() {
        for (key in listOf(null, "", "a", "1a", "Ab", "a_b", "a b", "ab\n", "a" + "x".repeat(32))) {
            assertThat(problem { create(draft(key)) }).`as`("$key").isEqualTo("workflow.keyInvalid" to 400)
        }
        val taken = "workflow.keyTaken" to 409
        create(draft("mine"))
        create(draft("shared"), scope = null)

        assertThat(problem { create(draft("mine")) }).isEqualTo(taken)
        assertThat(problem { create(draft("shared")) }).isEqualTo(taken)
        assertThat(problem { create(draft("simple")) }).isEqualTo(taken)
        assertThat(problem { create(draft("mine"), scope = null) }).isEqualTo(taken)
    }

    @Test
    fun `names are trimmed before they are checked and stored`() {
        val padding = " ".repeat(BpmnGenerator.MAX_BYTES)
        val padded =
            draft(name = "$padding Eigener\t").let { d ->
                d.copy(
                    statuses = d.statuses.map { it.copy(name = "$padding${it.name}\n") },
                    transitions = d.transitions.map { it.copy(name = "${it.name}$padding") },
                )
            }

        val created = create(padded)

        assertThat(created.name).isEqualTo("Eigener")
        assertThat(created.model!!.statuses.map { it.name }).containsExactly("Name open", "Name doing", "Name done")
        assertThat(created.model!!.transitions.map { it.name }).containsExactly("Name start", "Name finish", "Name back")
        assertThat(versionRow(created.model!!.definitionVersionId)["bpmn_xml"] as String).hasSizeLessThan(5_000)
        assertThat(save(created, padded.copy(key = null))).isEqualTo(created)
    }

    @Test
    fun `the name of a definition holds 1 to 100 storable characters`() {
        for (name in listOf("", " \t\n", "x".repeat(101), "a\u0000b", "a\ud800b")) {
            assertThat(problem { create(draft(name = name)) }).isEqualTo("workflow.nameInvalid" to 400)
        }
        assertThat(create(draft(name = "\ud83d\ude00".repeat(100))).name).hasSize(200)
    }

    @Test
    fun `all violations of rules and conditions are reported at once and nothing is stored`() {
        val broken =
            draft().let { d ->
                d.copy(
                    statuses = d.statuses + status("open") + status("lonely", name = "a\u0000"),
                    transitions =
                        d.transitions + step("odd", "open", "nowhere", "field.cf_missing == 1") + step("run", "open", "doing", "x()"),
                )
            }

        val e = catchThrowableOfType(WorkflowException::class.java) { create(broken) }

        assertThat(e.key to e.status).isEqualTo("workflow.modelInvalid" to 400)
        assertThat(e.violations).containsExactlyInAnyOrder(
            RuleViolation(WorkflowRule.STATUS_KEY_DUPLICATE, "open"),
            RuleViolation(WorkflowRule.STATUS_NAME_CHARACTERS, "lonely"),
            RuleViolation(WorkflowRule.TRANSITION_STATUS_UNKNOWN, "odd"),
            RuleViolation(WorkflowRule.STATUS_UNREACHABLE, "lonely"),
            RuleViolation(WorkflowRule.END_UNREACHABLE, "lonely"),
        )
        assertThat(e.conditions).containsExactly(
            ConditionViolation(TransitionKey("odd"), ConditionProblem.FIELD_UNKNOWN),
            ConditionViolation(TransitionKey("run"), ConditionProblem.NOT_ALLOWED),
        )
        assertThat(count("workflow_definition")).isEqualTo(1)
        val own = create()
        assertThat(problem { save(own, broken.copy(key = null)) }).isEqualTo("workflow.modelInvalid" to 400)
        assertThat(problem { save(own, draft(null, name = "")) }).isEqualTo("workflow.nameInvalid" to 400)
        assertThat(workflows.usableIn(project.id, withUsage = true)).contains(own)
    }

    @Test
    fun `a condition sees the fields of the scope of its definition`() {
        fields.create(null, FieldDraft("shared", "Global", FieldType.NUMBER))
        fields.create(project.id, FieldDraft("own-one", "Eigen", FieldType.NUMBER))
        create(draft(condition = "field.cf_shared > 1"))
        create(draft("second", condition = "field.cf_own_one > 1"))
        create(draft("third", condition = "field.cf_shared > 1"), scope = null)

        val e = catchThrowableOfType(WorkflowException::class.java) { create(draft("fourth", condition = "field.cf_own_one > 1"), null) }
        assertThat(e.conditions).containsExactly(ConditionViolation(TransitionKey("finish"), ConditionProblem.FIELD_UNKNOWN))
    }

    @Test
    fun `saving adds a version, keeps the ids of statuses and never changes the old version`() {
        val v1 = create()
        val oldRow = versionRow(v1.model!!.definitionVersionId)

        val v2 = save(v1, withReview())

        assertThat(v2.version to v2.revision).isEqualTo(2 to 2L)
        assertThat(v2.model!!.definitionVersionId).isNotEqualTo(v1.model!!.definitionVersionId)
        assertThat(v2.model!!.statuses.take(3)).isEqualTo(v1.model!!.statuses)
        assertThat(versionRow(v1.model!!.definitionVersionId)).isEqualTo(oldRow)
        assertThat(registry.byVersion(v1.model!!.definitionVersionId)).isEqualTo(v1.model)
        assertThat(workflows.usableIn(project.id, withUsage = true)).contains(v2)

        // Ein entfernter Status behält seine ID und bekommt sie zurück.
        val v3 = save(v2, draft(null))
        val v4 = save(v3, withReview())
        assertThat(v4.model!!.statuses).isEqualTo(v2.model!!.statuses)
        assertThat(v4.version).isEqualTo(4)
    }

    @Test
    fun `an unchanged model creates no version`() {
        val v1 = create()

        assertThat(save(v1, draft(null))).isEqualTo(v1)
        assertThat(save(v1, draft("own"))).isEqualTo(v1)
        val renamed = save(v1, draft(null, name = "Neu"))
        assertThat(renamed).isEqualTo(v1.copy(name = "Neu", revision = 2))
        assertThat(count("workflow_definition_version")).isEqualTo(2)

        // Reihenfolge, Name eines Übergangs, Bedingung und Start gehören zum Modell.
        val base = draft(null, name = "Neu")
        var current = renamed
        for (changed in listOf(
            base.copy(statuses = base.statuses.reversed()),
            base.copy(transitions = base.transitions.reversed()),
            base.copy(transitions = base.transitions.map { it.copy(name = "Anders") }),
            draft(null, name = "Neu", condition = "field.priority == 1"),
            base.copy(initial = StatusKey("doing")),
        )) {
            val next = save(current, changed)
            assertThat(next.version).isEqualTo(current.version + 1)
            current = next
        }
    }

    @Test
    fun `the key cannot change`() {
        val own = create()
        assertThat(problem { save(own, draft("other")) }).isEqualTo("workflow.keyInvalid" to 400)
    }

    @Test
    fun `a stale revision is refused, also without a difference`() {
        val v1 = create()
        save(v1, withReview())
        for (draft in listOf(draft(null), withReview())) {
            assertThat(problem { save(v1, draft) }).isEqualTo("workflow.revisionConflict" to 412)
        }
    }

    @Test
    fun `whether a status is an end never changes, not even for a removed one`() {
        val v1 = create()
        val changed = "workflow.endStatusChanged" to 409
        val asEnd =
            withReview().let { d ->
                d.copy(
                    statuses =
                        d.statuses.map {
                            if (it.key.value ==
                                "review"
                            ) {
                                status("review", DONE)
                            } else {
                                it
                            }
                        },
                )
            }
        val refused = asEnd.copy(transitions = asEnd.transitions.filter { it.from.value != "review" })
        val v3 = save(save(v1, withReview()), draft(null))

        assertThat(problem { save(v3, refused) }).isEqualTo(changed)
        assertThat(workflows.usableIn(project.id, withUsage = true)).contains(v3)
    }

    /** Name und Kategorie gehören zum Status: Sie gelten auch für Tickets auf alten Versionen und für entfernte Status. */
    @Test
    fun `renaming a status is a new version and applies to old versions at once`() {
        val v1 = create()
        val v2 = save(v1, withReview())

        val v3 = save(v2, withReview().renamed("doing", "In Arbeit", OPEN))

        assertThat(v3.version).isEqualTo(3)
        assertThat(v3.model!!.status(StatusKey("doing"))!!.let { it.name to it.category }).isEqualTo("In Arbeit" to OPEN)
        val row = workflows.statuses(lead, project.id).single { it.definitionId == v1.id && it.key.value == "doing" }
        assertThat(listOf(row.name, row.category, row.current)).containsExactly("In Arbeit", OPEN, true)
        val category =
            jdbc
                .sql("SELECT status_category FROM v_workflow_item_v1 WHERE work_item_id = :id")
                .param("id", ticketOn(v1.model!!, status = "doing"))
                .query(String::class.java)
                .single()
        assertThat(category).isEqualTo("open")
        // Zurück zum alten Namen ist wieder eine Änderung gegenüber der neuesten Version.
        assertThat(save(v3, withReview()).version).isEqualTo(4)
    }

    @Test
    fun `a definition in use cannot be deleted, the default never`() {
        val inUse = "workflow.inUse" to 409
        val bound = create(draft("bound"))
        bind(epic, bound.id)
        assertThat(problem { delete(bound) }).isEqualTo(inUse)
        workflows.unbind(lead, project.id, epic)
        val withTicket = create(draft("ticket"), scope = null)
        val old = ticketOn(withTicket.model!!)
        save(withTicket, withReview())

        assertThat(problem { delete(withTicket) }).isEqualTo(inUse)
        assertThat(workflows.global().associate { it.key to it.inUse }).isEqualTo(mapOf("simple" to false, "ticket" to true))
        assertThat(workflows.usableIn(project.id, withUsage = true).associate { it.key to it.inUse })
            .isEqualTo(mapOf("bound" to false, "simple" to null, "ticket" to null))
        assertThat(problem { workflows.delete(admin, null, defaultId) }).isEqualTo("workflow.fixed" to 409)

        jdbc.sql("DELETE FROM work_item_workflow WHERE work_item_id = :id").param("id", old).update()
        delete(withTicket)
        delete(bound)
        assertThat(listOf("workflow_definition", "workflow_definition_version", "workflow_status").map(::count)).containsExactly(1L, 1L, 3L)
    }

    @Test
    fun `the default can be changed and starts new tickets in its newest version`() {
        val changed = workflows.save(admin, null, defaultId, 1, withReview())

        assertThat(changed.isFixed to changed.version).isEqualTo(true to 2)
        assertThat(inTransaction { workflows.modelFor(project.id, epic) }).isEqualTo(changed.model)
    }

    @Test
    fun `the project binding wins over the global one and that over the default`() {
        val global = create(draft("shared"), scope = null)
        val own = create()
        assertThat(effective(epic)).isEqualTo(EffectiveBinding(epic, defaultId, BindingSource.DEFAULT, 0))
        assertThat(effective(epic, null)).isEqualTo(EffectiveBinding(epic, defaultId, BindingSource.DEFAULT, null))

        bind(epic, global.id, null)
        assertThat(effective(epic)).isEqualTo(EffectiveBinding(epic, global.id, BindingSource.GLOBAL, 0))
        bind(epic, own.id)
        assertThat(effective(epic)).isEqualTo(EffectiveBinding(epic, own.id, BindingSource.PROJECT, 0))
        assertThat(effective(epic, null)).isEqualTo(EffectiveBinding(epic, global.id, BindingSource.GLOBAL, null))
        assertThat(effective(epic, secondProject().id).definitionId).isEqualTo(global.id)
        assertThat(effective(story).source).isEqualTo(BindingSource.DEFAULT)
        assertThat(inTransaction { workflows.modelFor(project.id, epic) }).isEqualTo(own.model)

        bind(epic, defaultId)
        assertThat(effective(epic)).isEqualTo(EffectiveBinding(epic, defaultId, BindingSource.PROJECT, 0))
        assertThat(count("workflow_binding")).isEqualTo(2)
        workflows.unbind(lead, project.id, epic)
        assertThat(inTransaction { workflows.modelFor(project.id, epic) }).isEqualTo(global.model)
        workflows.unbind(admin, null, epic)
        assertThat(inTransaction { workflows.modelFor(project.id, epic) }).isEqualTo(DEFAULT_WORKFLOW)
    }

    @Test
    fun `bindings list every usable type by key`() {
        val own = data.type("audit", projectId = project.id)
        assertThat(workflows.bindings(project.id, withUsage = true).map { it.typeId }).containsExactly(own, epic, phase, story, subtask)
        assertThat(workflows.bindings(null, withUsage = true).map { it.typeId }).containsExactly(epic, phase, story, subtask)
    }

    @Test
    fun `what cannot be bound`() {
        val far = secondProject()
        val own = create()
        val ofFar = workflows.create(lead, far.id, draft("far"))
        val typeOfFar = data.type("far-type", projectId = far.id)
        val notFound = "workflow.notFound" to 404

        assertThat(problem { bind(epic, own.id, null) }).isEqualTo("workflow.scopeInvalid" to 409)
        assertThat(problem { bind(epic, ofFar.id) }).isEqualTo(notFound)
        assertThat(problem { bind(epic, UUID.randomUUID()) }).isEqualTo(notFound)
        for (scope in listOf(null, project.id)) {
            for (type in listOf(typeOfFar, UUID.randomUUID())) {
                assertThat(failure { bind(type, defaultId, scope) }).isEqualTo("type.notFound" to 404)
            }
        }
        assertThat(problem { workflows.unbind(lead, project.id, epic) }).isEqualTo(notFound)
        bind(epic, defaultId, null)
        // Die globale Bindung löst man nicht über das Projekt.
        assertThat(problem { workflows.unbind(lead, project.id, epic) }).isEqualTo(notFound)
        assertThat(count("workflow_binding")).isEqualTo(1)
    }

    /** Sonst scheiterte danach jedes Anlegen eines Tickets dieses Typs. */
    @Test
    fun `a definition without a readable model cannot be bound`() {
        data.workflowStatus("broken")
        val broken = workflows.global().single { it.key == "broken" }
        assertThat(broken.model).isNull()

        for (scope in listOf(null, project.id)) {
            assertThat(problem { bind(epic, broken.id, scope) }).isEqualTo("workflow.modelInvalid" to 400)
        }

        assertThat(count("workflow_binding")).isZero()
    }

    /** Gezählt werden offene Tickets dieses Typs in diesem Projekt, auch unsichtbare. */
    @Test
    fun `other tickets are the open ones on another definition or an older version`() {
        val far = secondProject()
        val v1 = create()
        val global = create(draft("shared"), scope = null)
        ticketOn(DEFAULT_WORKFLOW)
        ticketOn(DEFAULT_WORKFLOW, status = "done")
        ticketOn(DEFAULT_WORKFLOW, type = story)
        ticketOn(global.model!!, projectId = far.id, levelId = far.securityLevelIds[0])
        ticketOn(v1.model!!, rank = 2)
        assertThat(effective(epic).otherTickets).isEqualTo(1)

        bind(epic, v1.id)
        assertThat(effective(epic).otherTickets).isEqualTo(1)
        val v2 = save(v1, withReview())
        assertThat(effective(epic).otherTickets).isEqualTo(2)
        ticketOn(v2.model!!)
        assertThat(effective(epic).otherTickets).isEqualTo(2)
        assertThat(effective(story).otherTickets).isEqualTo(0)
        assertThat(effective(epic, far.id).otherTickets).isEqualTo(1)
    }

    @Test
    fun `statuses cover every usable definition with former statuses`() {
        val far = secondProject()
        val v2 = save(create(), withReview())
        save(v2, draft(null))
        workflows.create(lead, far.id, draft("far"))

        val rows = workflows.statuses(guest, project.id)

        assertThat(rows.filter { it.definitionId == v2.id }.associate { it.key.value to it.current })
            .isEqualTo(mapOf("open" to true, "doing" to true, "done" to true, "review" to false))
        assertThat(rows.map { it.definitionId }.toSet()).containsExactlyInAnyOrder(v2.id, defaultId)
        assertThat(rows.first { it.definitionId == defaultId })
            .isEqualTo(WorkflowStatus(DEFAULT_WORKFLOW.statuses[0].id, defaultId, StatusKey("open"), "Offen", OPEN, false, true))
        val hidden = "project.notFound" to 404
        assertThat(problem { workflows.statuses(admin, project.id) }).isEqualTo(hidden)
        assertThat(problem { workflows.statuses(Actor.SYSTEM, project.id) }).isEqualTo(hidden)
        assertThat(problem { workflows.statuses(lead, UUID.randomUUID()) }).isEqualTo(hidden)
    }

    @Test
    fun `a version without readable BPMN stays in the lists without a model`() {
        val own = create()
        listOf("open", "zeta", "alpha").forEach { data.workflowStatus("perf_simple", it) }
        val (_, broken) = data.workflowStatus("perf_mig_01", "done", "done", true)
        jdbc.sql("UPDATE workflow_definition_version SET bpmn_xml = '<x/>' WHERE id = :id").param("id", broken).update()

        val listed = workflows.usableIn(project.id, withUsage = true).associateBy { it.key }

        assertThat(listed.keys).containsExactly("own", "perf_mig_01", "perf_simple", "simple")
        assertThat(listed.filterValues { it.model == null }.keys).containsExactly("perf_mig_01", "perf_simple")
        assertThat(listed.getValue("own")).isEqualTo(own)
        assertThat(workflows.global().map { it.key }).containsExactly("perf_mig_01", "perf_simple", "simple")
        // Ohne Modell gibt es keine Reihenfolge der Version: Alle gelten als aktuell und stehen nach Schlüssel.
        val unordered = workflows.statuses(lead, project.id).filter { it.definitionId == listed.getValue("perf_simple").id }
        assertThat(unordered.map { it.key.value to it.current }).containsExactly("alpha" to true, "open" to true, "zeta" to true)
        // Speichern macht sie wieder lesbar.
        val repaired = workflows.save(admin, null, listed.getValue("perf_simple").id, 1, draft(null))
        assertThat(repaired.version to repaired.model?.statuses?.size).isEqualTo(2 to 3)
    }

    @Test
    fun `deleting a type removes its bindings`() {
        val type = data.type("free")
        val own = create()
        bind(type, defaultId, null)
        bind(type, own.id)
        bind(epic, own.id)

        types.delete(null, type)

        assertThat(jdbc.sql("SELECT type_id FROM workflow_binding").query(UUID::class.java).list()).containsExactly(epic)
    }

    @Test
    fun `a type that stays keeps its bindings`() {
        val type = data.type("free")
        bind(type, defaultId, null)
        data.workItem(project.id, type, level(0))

        assertThat(failure { types.delete(null, type) }).isEqualTo("type.inUse" to 409)

        assertThat(count("workflow_binding")).isEqualTo(1)
    }

    @Test
    fun `modelFor and lockForBinding need a transaction`() {
        assertThatThrownBy { workflows.modelFor(project.id, epic) }.isInstanceOf(IllegalTransactionStateException::class.java)
        assertThatThrownBy { types.lockForBinding(null, epic) }.isInstanceOf(IllegalTransactionStateException::class.java)
        assertThat(inTransaction { types.lockForBinding(project.id, epic) }).isEqualTo(types.global().single { it.id == epic })
    }

    /** Jede schreibende Methode je Bereich und Handelndem; null = ohne Fehler. */
    @Test
    fun `who may write`() {
        val own = create()
        val global = create(draft("shared"), scope = null)

        fun calls(
            actor: Actor,
            scope: UUID?,
        ): List<Pair<String, Int>?> {
            val target = if (scope == null) global else own
            val usable = workflows.usableIn(project.id, withUsage = false)
            val spare = usable.first { it.projectId == scope && it.id != target.id && !it.isFixed }
            return listOf(
                problem { workflows.create(actor, scope, draft("k-" + UuidV7.generate().toString().takeLast(12))) },
                problem { workflows.save(actor, scope, target.id, target.revision, draft(null)) },
                problem { workflows.bind(actor, scope, epic, target.id) },
                problem { workflows.unbind(actor, scope, epic) },
                problem { workflows.delete(actor, scope, spare.id) },
            )
        }

        fun all(result: Pair<String, Int>?) = List(5) { result }
        val forbidden = all("auth.forbidden" to 403)
        val hidden = all("project.notFound" to 404)
        create(draft("spare"))
        create(draft("spare-global"), scope = null)
        assertThat(calls(lead, project.id)).isEqualTo(all(null))
        assertThat(calls(admin, null)).isEqualTo(all(null))

        for (actor in listOf(
            deputy,
            editor,
            member,
            guest,
            Actor.agent(lead.id, UUID.randomUUID()),
            Actor.agent(admin.id, UUID.randomUUID()),
        )) {
            assertThat(calls(actor, project.id)).isEqualTo(forbidden)
        }
        for (actor in listOf(admin, Actor.SYSTEM)) {
            assertThat(calls(actor, project.id)).isEqualTo(hidden)
        }
        for (actor in listOf(lead, guest, Actor.SYSTEM, Actor.agent(admin.id, UUID.randomUUID()))) {
            assertThat(calls(actor, null)).isEqualTo(forbidden)
        }
        assertThat(problem { workflows.create(lead, UUID.randomUUID(), draft("own2")) }).isEqualTo("project.notFound" to 404)
        jdbc.sql("UPDATE app_user SET status = 'locked' WHERE id = :id").param("id", admin.id).update()
        assertThat(calls(admin, null)).isEqualTo(forbidden)
    }

    /** Review Focus 2: neuer Prozess ohne gemerkte Modelle, das Ticket hängt an einer alten Version. */
    @Test
    fun `a ticket on an old version goes on after a restart`() {
        val v1 = create()
        val ticket = ticketOn(v1.model!!)
        val without =
            withReview().let { d ->
                d.copy(
                    transitions =
                        d.transitions.filter { it.key.value != "start" } + step("other", "open", "doing"),
                )
            }
        save(v1, without.renamed("open", "Neu"))
        val fresh = JdbcWorkflowModelRegistry(jdbc, checker)
        val runtime =
            TableWorkflowRuntime(
                WorkflowStateStore(jdbc, fresh),
                fresh,
                projector,
                ConditionCompiler(checker),
                evaluator,
                TransactionTemplate(transactions),
                engine,
            )

        assertThat(runtime.state(ticket)!!.status).isEqualTo(v1.model!!.statuses[0])
        assertThat(runtime.availableTransitions(ticket, noContext).map { it.key.value }).containsExactly("start")
        val moved = runtime.fire(ticket, TransitionKey("start"), 1, noContext)

        assertThat(moved.status.key to moved.definitionVersionId).isEqualTo(StatusKey("doing") to v1.model!!.definitionVersionId)
    }
}
