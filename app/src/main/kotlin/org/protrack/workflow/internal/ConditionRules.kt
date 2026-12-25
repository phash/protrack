package org.protrack.workflow.internal

import org.protrack.common.isEmptyText
import org.protrack.identity.Accounts
import org.protrack.project.Role
import org.protrack.project.Roles
import org.protrack.workflow.ConditionProblem
import org.protrack.workflow.expression.DateFn
import org.protrack.workflow.expression.Expr
import org.protrack.workflow.expression.Op
import org.protrack.workflow.expression.Operand
import org.protrack.workitem.Field
import org.protrack.workitem.FieldType
import org.protrack.workitem.Fields
import org.springframework.stereotype.Component
import java.util.UUID

/**
 * Prüft eine Bedingung gegen die heutigen Felder, Auswahlwerte, Konten und Rollen (Tabelle in Spec S1-3, 6.4). Dieselbe Prüfung läuft
 * beim Speichern und unmittelbar vor jeder Auswertung, denn für den Auswerter ist ein fehlendes Feld nur leer und eine ID, die nichts
 * mehr bezeichnet, nur ungleich: `!=` und `== null` würden dann wahr. Sie sperrt nichts.
 */
@Component
class ConditionRules(
    private val fields: Fields,
    private val roles: Roles,
    private val accounts: Accounts,
) {
    /** [projectId] ist das Projekt der Definition, null bei einer globalen; sie nennt nur globale Felder. null = kein Problem. */
    fun check(
        expr: Expr,
        projectId: UUID?,
    ): ConditionProblem? = scope(projectId).check(expr)

    /** Für viele Bedingungen einer Definition: Felder, Rollen und Konten werden höchstens einmal gelesen. */
    fun scope(projectId: UUID?): Scope {
        // Global über ein Projekt, das es nicht gibt: `Fields.global` ermittelte auch die Nutzung und läse dafür alle Tickets.
        val usable by lazy { fields.usableIn(projectId ?: NO_PROJECT, withUsage = false) }
        return Scope({ usable }, roleKeys(), accountIds())
    }

    /**
     * Für ein Ticket in [projectId], das Bedingungen globaler und eigener Definitionen braucht: Geltungsbereich je Projekt der
     * Definition (null = global), alle zusammen lesen Felder, Rollen und Konten höchstens einmal.
     */
    fun scopesIn(projectId: UUID): (UUID?) -> Scope {
        val usable by lazy { fields.usableIn(projectId, withUsage = false) }
        val global = Scope({ usable.filter { it.projectId == null } }, roleKeys(), accountIds())
        val own = Scope({ usable }, global.roleKeys, global.accountIds)
        return { if (it == null) global else own }
    }

    /** Rollen, die `hasRole` nennen darf: alle globalen, auch solche ohne Rechte im Schema des Projekts. */
    fun usableRoles(): List<Role> = roles.list()

    private fun roleKeys() = lazy { usableRoles().map { it.key }.toSet() }

    private fun accountIds() = lazy { accounts.list().map { it.id.toString() }.toSet() }

    private enum class Kind { TEXT, ID, NUMBER, BOOLEAN, DATE, NOT_USABLE }

    class Scope internal constructor(
        usableFields: () -> List<Field>,
        internal val roleKeys: Lazy<Set<String>>,
        internal val accountIds: Lazy<Set<String>>,
    ) {
        private val customFields by lazy { usableFields().associateBy { it.key } }

        /** Freies Feld zum Namen `cf_<schlüssel>` oder null. Feldschlüssel enthalten nie `_`, der Name ist also umkehrbar. */
        fun customField(name: String): Field? =
            name.takeIf { it.startsWith(CUSTOM) }?.let { customFields[it.removePrefix(CUSTOM).replace('_', '-')] }

        fun check(expr: Expr): ConditionProblem? =
            when (expr) {
                is Expr.RoleCheck -> if (expr.roleKey in roleKeys.value) null else ConditionProblem.ROLE_UNKNOWN
                is Expr.Comparison -> check(expr)
            }

        private fun check(comparison: Expr.Comparison): ConditionProblem? {
            val left = fieldNames(comparison.left)
            val right = fieldNames(comparison.right)
            val kinds = (left + right).map { kindOf(it) ?: return ConditionProblem.FIELD_UNKNOWN }
            return when {
                kinds.isEmpty() -> ConditionProblem.NO_FIELD
                Kind.NOT_USABLE in kinds -> ConditionProblem.FIELD_NOT_USABLE
                left.isNotEmpty() && right.isNotEmpty() -> ConditionProblem.VALUE_INVALID
                left.isNotEmpty() -> check(comparison.left, comparison.op, comparison.right)
                else -> check(comparison.right, comparison.op, comparison.left)
            }
        }

        /** [subject] nennt das Feld, [value] keines; auf welcher Seite es stand, ist für die Regeln gleich. */
        private fun check(
            subject: Operand,
            op: Op,
            value: Operand,
        ): ConditionProblem? {
            if (subject is Operand.DateFunction) {
                val isDays = subject.args.all(::isDate) && (value as? Operand.Literal)?.value is Long
                return if (isDays) null else ConditionProblem.VALUE_INVALID
            }
            val name = (subject as Operand.Field).name
            val kind = kindOf(name)!!
            val isNull = value is Operand.Literal && value.value == null
            return when {
                !isNull && !fits(name, kind, value) -> ConditionProblem.VALUE_INVALID
                op != Op.EQ && op != Op.NE && (isNull || kind !in ORDERED) -> ConditionProblem.OPERATOR_INVALID
                (op == Op.EQ || op == Op.NE) && neverHas(name, value) -> ConditionProblem.VALUE_INVALID
                else -> null
            }
        }

        /** Wahr bei einem Wert, den [name] nie hat: Der Vergleich wäre bei jedem Ticket gleich. */
        private fun neverHas(
            name: String,
            value: Operand,
        ): Boolean {
            val literal = (value as? Operand.Literal ?: return false).value
            return if (literal == null) name in NEVER_EMPTY else name == "priority" && literal !in PRIORITIES
        }

        private fun fits(
            name: String,
            kind: Kind,
            value: Operand,
        ): Boolean {
            val literal = (value as? Operand.Literal)?.value
            // Leerer Text steht am Ticket als null und wäre hier nie gleich.
            return when (kind) {
                Kind.TEXT -> literal is String && !isEmptyText(literal) && (name in BUILT_IN || !ID.matches(literal))
                Kind.ID -> literal is String && isKnownId(name, literal)
                Kind.NUMBER -> literal is Long
                Kind.BOOLEAN -> literal is Boolean
                Kind.DATE -> value is Operand.DateFunction && value.name == DateFn.TODAY
                Kind.NOT_USABLE -> false
            }
        }

        /**
         * Auswahlwert des Felds, auch ein archivierter, sonst ein Konto; genau in der Schreibweise, in der die Werte am Ticket stehen.
         * Eine andere ID wäre nie gleich und immer ungleich. Aus demselben Grund nimmt ein freies Textfeld keine ID an: Sie stammt aus
         * der Zeit, als es noch Auswahl oder Benutzer war.
         */
        private fun isKnownId(
            name: String,
            id: String,
        ): Boolean {
            val field = customField(name)
            return if (field?.dataType == FieldType.SELECT) field.options.any { it.id.toString() == id } else id in accountIds.value
        }

        /** Was `daysBetween` als Tag lesen kann. */
        private fun isDate(operand: Operand): Boolean =
            when (operand) {
                is Operand.Field -> kindOf(operand.name) == Kind.DATE
                is Operand.DateFunction -> operand.name != DateFn.DAYS_BETWEEN
                is Operand.Literal -> false
            }

        /** null, wenn es das Feld im Geltungsbereich nicht gibt. */
        private fun kindOf(name: String): Kind? = BUILT_IN[name] ?: customField(name)?.let { kindOf(it.dataType) }

        private fun kindOf(type: FieldType): Kind =
            when (type) {
                FieldType.TEXT -> Kind.TEXT
                FieldType.NUMBER -> Kind.NUMBER
                FieldType.DATE -> Kind.DATE
                FieldType.BOOLEAN -> Kind.BOOLEAN
                FieldType.SELECT, FieldType.USER -> Kind.ID
                FieldType.MULTI_SELECT -> Kind.NOT_USABLE
            }
    }

    private companion object {
        const val CUSTOM = "cf_"
        val NO_PROJECT = UUID(0, 0)
        val ORDERED = setOf(Kind.NUMBER, Kind.DATE)
        val BUILT_IN =
            mapOf(
                "priority" to Kind.NUMBER,
                "owner" to Kind.ID,
                "reporter" to Kind.ID,
                "type" to Kind.TEXT,
                "has_description" to Kind.BOOLEAN,
            )
        val NEVER_EMPTY = setOf("type", "has_description")
        val PRIORITIES = 1L..5L
        val ID = Regex("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}", RegexOption.IGNORE_CASE)

        fun fieldNames(operand: Operand): List<String> =
            when (operand) {
                is Operand.Field -> listOf(operand.name)
                is Operand.DateFunction -> operand.args.flatMap(::fieldNames)
                is Operand.Literal -> emptyList()
            }
    }
}
