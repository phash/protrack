package org.protrack.workflow.internal

import org.protrack.common.Actor
import org.protrack.common.isEmptyText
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
    typeKey: () -> String,
    roleKeys: () -> Set<String>,
    timeZone: () -> ZoneId,
    override val now: Instant,
) : ConditionContext {
    private val type by lazy(typeKey)
    private val roles by lazy(roleKeys)
    override val zone by lazy(timeZone)

    override fun field(name: String): Any? =
        when (name) {
            "priority" -> item.priority?.toLong()
            "owner" -> item.ownerId?.toString()
            "reporter" -> item.reporterId?.toString()
            "type" -> type
            "has_description" -> item.description?.let(::isEmptyText) == false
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

/** Bedingungen an einem Ticket: prüft jede gegen die heutigen Felder, Konten und Rollen und wertet sie erst dann aus. */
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
    fun of(
        actor: Actor,
        item: WorkItem,
    ) = OnTicket(actor, item)

    /**
     * Felder, Rollen, Konten, Typ und Zeitzone werden für alle Modelle zusammen höchstens einmal gelesen. Prüfung und Auswertung teilen
     * damit einen Stand der Felder, und ein Wechsel des Datentyps kommt nicht dazwischen.
     */
    inner class OnTicket(
        actor: Actor,
        private val item: WorkItem,
    ) {
        private val scopes = rules.scopesIn(item.projectId)
        private val typeKey by lazy { types.usableIn(item.projectId).single { it.id == item.typeId }.key }
        private val roleKeys by lazy { actor.principalId?.let { access.roleKeys(it, item.projectId) }.orEmpty() }
        private val timeZone by lazy { ZoneId.of(projects.find(item.projectId).timeZone) }
        private val now = clock.instant()

        /** [definitionProjectId] ist das Projekt der Definition von [model], null bei einer globalen. */
        fun on(
            model: WorkflowModel,
            definitionProjectId: UUID?,
        ) = OnModel(model, scopes(definitionProjectId))

        private fun contextIn(scope: ConditionRules.Scope): ConditionContext =
            TicketConditionContext(item, scope::customField, { typeKey }, { roleKeys }, { timeZone }, now)

        inner class OnModel internal constructor(
            private val model: WorkflowModel,
            private val scope: ConditionRules.Scope,
        ) {
            val context = contextIn(scope)

            /**
             * Für den Auswerter ist ein fehlendes Feld nur leer und ein anderer Datentyp nur ungleich; `!=` und `== null` würden
             * wahr. Deshalb entscheidet zuerst die Prüfung, gleich mit welchem Vergleichszeichen.
             */
            fun isMet(transition: TransitionDef): Boolean {
                val condition = compiler.compiled(model, transition) ?: return true
                return scope.check(condition) == null && evaluator.evaluate(condition, context)
            }
        }
    }
}
