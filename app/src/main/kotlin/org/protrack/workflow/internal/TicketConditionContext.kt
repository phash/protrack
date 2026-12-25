package org.protrack.workflow.internal

import org.protrack.common.Actor
import org.protrack.project.ProjectAccess
import org.protrack.project.Projects
import org.protrack.workflow.TransitionDef
import org.protrack.workflow.WorkflowModel
import org.protrack.workflow.expression.ConditionContext
import org.protrack.workflow.expression.ExpressionEvaluator
import org.protrack.workitem.Field
import org.protrack.workitem.FieldType
import org.protrack.workitem.WorkItem
import org.protrack.workitem.WorkItemTypes
import org.springframework.stereotype.Component
import tools.jackson.databind.JsonNode
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

/**
 * Sicht einer Bedingung auf das Ticket [item] (Tabelle in Spec S1-3, 6.4). [customField] löst `cf_<schlüssel>` im Geltungsbereich der
 * Definition auf. Was nur manche Bedingungen brauchen, wird erst dann gelesen. Ein Name, den [ConditionRules] ablehnt, darf hier
 * nicht ankommen.
 */
internal class TicketConditionContext(
    private val item: WorkItem,
    private val customField: (String) -> Field?,
    private val typeKey: () -> String,
    roleKeys: () -> Set<String>,
    timeZone: () -> ZoneId,
    override val now: Instant,
) : ConditionContext {
    private val roles by lazy(roleKeys)
    override val zone by lazy(timeZone)

    override fun field(name: String): Any? =
        when (name) {
            "priority" -> item.priority?.toLong()
            "owner" -> item.ownerId?.toString()
            "reporter" -> item.reporterId?.toString()
            "type" -> typeKey()
            "has_description" -> !item.description.isNullOrBlank()
            else -> custom(checkNotNull(customField(name)) { "Condition names the unknown field '$name'" })
        }

    override fun hasRole(roleKey: String): Boolean = roleKey in roles

    /** Werte stehen in der Normalform ihres Datentyps am Ticket; leer ist ein Feld ohne Wert und eines, das am Typ nicht gebunden ist. */
    private fun custom(field: Field): Any? = item.fields[field.id]?.let { valueOf(field.dataType, it) }

    private fun valueOf(
        type: FieldType,
        value: JsonNode,
    ): Any =
        when (type) {
            FieldType.TEXT, FieldType.SELECT, FieldType.USER -> value.stringValue()
            FieldType.NUMBER -> value.decimalValue()
            FieldType.BOOLEAN -> value.booleanValue()
            FieldType.DATE -> LocalDate.parse(value.stringValue())
            FieldType.MULTI_SELECT -> error("Condition names a multi select")
        }
}

/** Bedingungen an einem Ticket: prüft jede gegen die heutigen Felder und Rollen und wertet sie erst dann aus. */
@Component
internal class TicketConditions(
    private val rules: ConditionRules,
    private val compiler: ConditionCompiler,
    private val evaluator: ExpressionEvaluator,
    private val types: WorkItemTypes,
    private val projects: Projects,
    private val access: ProjectAccess,
    private val clock: Clock,
) {
    /** [definitionProjectId] ist das Projekt der Definition von [model], null bei einer globalen. */
    fun of(
        actor: Actor,
        item: WorkItem,
        model: WorkflowModel,
        definitionProjectId: UUID?,
    ) = OnTicket(actor, item, model, definitionProjectId)

    /** Prüfung und Auswertung teilen einen Stand der Felder, damit ein Wechsel des Datentyps nicht dazwischenkommt. */
    inner class OnTicket(
        actor: Actor,
        item: WorkItem,
        private val model: WorkflowModel,
        definitionProjectId: UUID?,
    ) {
        private val scope = rules.scope(definitionProjectId)

        val context: ConditionContext =
            TicketConditionContext(
                item,
                scope::customField,
                typeKey = { types.usableIn(item.projectId).single { it.id == item.typeId }.key },
                roleKeys = { actor.principalId?.let { access.roleKeys(it, item.projectId) }.orEmpty() },
                timeZone = { ZoneId.of(projects.find(item.projectId).timeZone) },
                now = clock.instant(),
            )

        /**
         * Für den Auswerter ist ein fehlendes Feld nur leer und ein anderer Datentyp nur ungleich; `!=` und `== null` würden wahr.
         * Deshalb entscheidet zuerst die Prüfung, gleich mit welchem Vergleichszeichen.
         */
        fun isMet(transition: TransitionDef): Boolean {
            val condition = compiler.compiled(model, transition) ?: return true
            return scope.check(condition) == null && evaluator.evaluate(condition, context)
        }
    }
}
