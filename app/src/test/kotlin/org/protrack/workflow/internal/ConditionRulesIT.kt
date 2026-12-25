package org.protrack.workflow.internal

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.identity.Accounts
import org.protrack.project.Roles
import org.protrack.testsupport.PostgresTestBase
import org.protrack.workflow.ConditionProblem
import org.protrack.workflow.ConditionProblem.FIELD_NOT_USABLE
import org.protrack.workflow.ConditionProblem.FIELD_UNKNOWN
import org.protrack.workflow.ConditionProblem.NO_FIELD
import org.protrack.workflow.ConditionProblem.OPERATOR_INVALID
import org.protrack.workflow.ConditionProblem.ROLE_UNKNOWN
import org.protrack.workflow.ConditionProblem.VALUE_INVALID
import org.protrack.workflow.expression.CheckResult
import org.protrack.workflow.expression.ExpressionChecker
import org.protrack.workitem.Fields
import org.springframework.beans.factory.annotation.Autowired
import java.lang.reflect.Proxy
import java.util.UUID

/** Tabelle aus Spec S1-3, 6.4: welcher Vergleich und welcher Gegenwert zu welchem Datentyp passt. */
class ConditionRulesIT : PostgresTestBase() {
    @Autowired private lateinit var rules: ConditionRules

    @Autowired private lateinit var checker: ExpressionChecker

    @Autowired private lateinit var fields: Fields

    @Autowired private lateinit var roles: Roles

    private lateinit var project: UUID
    private val id = "0193a5e0-0000-7000-8000-00000000000a"
    private val all = listOf("==", "!=", "<", "<=", ">", ">=")
    private val equality = all.take(2)
    private val order = all.drop(2)

    @BeforeEach
    fun oneFieldOfEachType() {
        project = data.projectWithLevels("PT").id
        for (type in listOf("text", "number", "date", "boolean", "select", "multi_select", "user")) {
            data.field("f-${type.replace('_', '-')}", type)
        }
    }

    private fun check(
        source: String,
        scope: UUID? = null,
    ): ConditionProblem? {
        val result = checker.check(source)
        assertThat(result).`as`(source).isInstanceOf(CheckResult.Accepted::class.java)
        return rules.check((result as CheckResult.Accepted).expr, scope)
    }

    private fun assertAll(
        expected: ConditionProblem?,
        left: String,
        operators: List<String>,
        vararg values: String,
    ) {
        for (op in operators) {
            for (value in values) {
                assertThat(check("$left $op $value")).`as`("$left $op $value").isEqualTo(expected)
            }
        }
    }

    @Test
    fun `text and type`() {
        for (field in listOf("field.cf_f_text", "field.type")) {
            assertAll(null, field, equality, "'x'")
            assertAll(OPERATOR_INVALID, field, order, "'x'", "null")
            // Leerer Text steht am Ticket als null: `!= ''` wäre immer wahr, `== ''` nie.
            assertAll(VALUE_INVALID, field, equality, "''", "' '", "'   '")
            assertAll(VALUE_INVALID, field, equality, "1", "true", "today()", "now()", "field.cf_f_text", "daysBetween(today(), today())")
        }
        assertAll(null, "field.cf_f_text", equality, "null")
        // Eine ID stammt aus der Zeit, als das Feld Auswahl oder Benutzer war; `!=` wäre jetzt bei jedem Ticket wahr.
        assertAll(VALUE_INVALID, "field.cf_f_text", equality, "'$id'", "'${id.uppercase()}'")
        assertAll(null, "field.cf_f_text", equality, "'x $id'", "'${id.dropLast(1)}'")
    }

    /** Typ und „hat Beschreibung“ sind nie leer, die Priorität liegt immer in 1 bis 5 oder ist leer. */
    @Test
    fun `a comparison whose result never changes is refused`() {
        assertAll(VALUE_INVALID, "field.type", equality, "null")
        assertAll(VALUE_INVALID, "field.has_description", equality, "null")
        assertAll(VALUE_INVALID, "field.priority", equality, "0", "6", "-3")
        assertAll(null, "field.priority", equality, "1", "5", "null")
        assertAll(null, "field.priority", order, "0", "6")
        assertAll(null, "field.cf_f_number", equality, "0", "6", "-3")
        assertThat(check("null != field.type")).isEqualTo(VALUE_INVALID)
        assertThat(check("9 != field.priority")).isEqualTo(VALUE_INVALID)
        assertThat(check("'' != field.cf_f_text")).isEqualTo(VALUE_INVALID)
    }

    @Test
    fun `option and user are compared by id`() {
        val select = jdbc.sql("SELECT id FROM field_definition WHERE key = 'f-select'").query(UUID::class.java).single()
        val option = data.option(select, "Rot", 0)
        val archived = data.option(select, "Blau", 1)
        jdbc.sql("UPDATE field_option SET archived = true WHERE id = :id").param("id", archived).update()
        val foreign = data.option(data.field("f-far", "select"), "Rot", 0)
        val account = data.user("anna")
        assertAll(null, "field.cf_f_select", equality, "'$archived'")
        assertAll(VALUE_INVALID, "field.cf_f_select", equality, "'$foreign'", "'$account'")
        for (field in listOf("field.cf_f_select", "field.cf_f_user", "field.owner", "field.reporter")) {
            val known = if (field == "field.cf_f_select") option else account
            assertAll(null, field, equality, "'$known'", "null")
            // Eine ID, die nichts bezeichnet: `!=` wäre bei jedem Ticket wahr.
            assertAll(VALUE_INVALID, field, equality, "'$id'")
            if (known == account) assertAll(VALUE_INVALID, field, equality, "'$option'")
            assertAll(OPERATOR_INVALID, field, order, "'$known'", "null")
            // Der Wert am Ticket hat immer Kleinbuchstaben; eine andere Schreibweise wäre nie gleich und immer ungleich.
            assertAll(VALUE_INVALID, field, equality, "'x'", "''", "'1-1-1-1-1'")
            assertAll(VALUE_INVALID, field, equality, "'${known.toString().uppercase()}'", "' $known'", "1", "true", "today()")
        }
    }

    @Test
    fun `accounts are read only when a condition names one`() {
        val unread =
            Proxy.newProxyInstance(javaClass.classLoader, arrayOf(Accounts::class.java)) { _, _, _ -> error("read") } as Accounts
        val scope = ConditionRules(fields, roles, unread).scope(null)
        val option = data.option(data.field("f-far", "select"), "Rot", 0)

        fun checked(source: String) = scope.check((checker.check(source) as CheckResult.Accepted).expr)
        for (source in listOf("field.cf_f_far == '$option'", "field.owner == null", "field.cf_f_text != 'x'", "field.priority == 1")) {
            assertThat(checked(source)).`as`(source).isNull()
        }
        assertThatThrownBy { checked("field.owner == '$id'") }.hasMessage("read")
    }

    @Test
    fun `number and priority`() {
        for (field in listOf("field.cf_f_number", "field.priority")) {
            assertAll(null, field, all, "3")
            assertAll(null, field, equality, "null")
            assertAll(OPERATOR_INVALID, field, order, "null")
            assertAll(VALUE_INVALID, field, all, "'3'", "true", "today()", "field.priority", "daysBetween(today(), today())")
        }
    }

    @Test
    fun `yes or no`() {
        for (field in listOf("field.cf_f_boolean", "field.has_description")) {
            assertAll(null, field, equality, "true", "false")
            assertAll(OPERATOR_INVALID, field, order, "true", "null")
            assertAll(VALUE_INVALID, field, equality, "'true'", "1", "today()")
        }
        assertAll(null, "field.cf_f_boolean", equality, "null")
    }

    @Test
    fun `date`() {
        assertAll(null, "field.cf_f_date", all, "today()")
        assertAll(null, "field.cf_f_date", equality, "null")
        assertAll(OPERATOR_INVALID, "field.cf_f_date", order, "null")
        assertAll(VALUE_INVALID, "field.cf_f_date", all, "'2026-12-25'", "1", "true", "now()", "field.cf_f_date")
    }

    @Test
    fun `days between dates are compared with whole numbers`() {
        for (days in listOf(
            "daysBetween(today(), field.cf_f_date)",
            "daysBetween(field.cf_f_date, now())",
            "daysBetween(field.cf_f_date, field.cf_f_date)",
        )) {
            assertAll(null, days, all, "3", "-3")
            assertAll(VALUE_INVALID, days, all, "null", "'3'", "true", "today()", "field.cf_f_number", days)
        }
        for (bad in listOf("'2026-12-25'", "1", "null", "field.cf_f_text", "field.priority", "daysBetween(today(), today())")) {
            assertThat(check("daysBetween(field.cf_f_date, $bad) > 1")).`as`(bad).isEqualTo(VALUE_INVALID)
        }
        assertThat(check("daysBetween(today(), field.cf_none) > 1")).isEqualTo(FIELD_UNKNOWN)
        assertThat(check("daysBetween(today(), field.cf_f_multi_select) > 1")).isEqualTo(FIELD_NOT_USABLE)
    }

    @Test
    fun `the field may stand on either side`() {
        assertThat(check("3 < field.priority")).isNull()
        assertThat(check("null == field.owner")).isNull()
        assertThat(check("3 <= daysBetween(field.cf_f_date, today())")).isNull()
        assertThat(check("null < field.priority")).isEqualTo(OPERATOR_INVALID)
        assertThat(check("'3' < field.priority")).isEqualTo(VALUE_INVALID)
    }

    @Test
    fun `a comparison without a field is refused`() {
        for (source in listOf("1 == 1", "null == null", "today() < now()", "daysBetween(today(), now()) == 0")) {
            assertThat(check(source)).`as`(source).isEqualTo(NO_FIELD)
        }
    }

    @Test
    fun `a multi select is not usable and unknown names are unknown`() {
        assertAll(FIELD_NOT_USABLE, "field.cf_f_multi_select", all, "'$id'", "null")
        for (name in listOf("title", "cf_", "cf_none", "f_text", "cf", "prioritys", "security_level")) {
            assertAll(FIELD_UNKNOWN, "field.$name", all, "'x'", "null", "1")
        }
        assertThat(check("field.priority == field.none")).isEqualTo(FIELD_UNKNOWN)
    }

    @Test
    fun `a definition sees its own scope only`() {
        val far = data.projectWithLevels("FAR").id
        data.field("own", "number", projectId = project)
        val source = "field.cf_own == 1"

        assertThat(check(source, project)).isNull()
        assertThat(check(source, far)).isEqualTo(FIELD_UNKNOWN)
        assertThat(check(source, null)).isEqualTo(FIELD_UNKNOWN)
        assertThat(check("field.cf_f_number == 1", project)).isNull()
    }

    /** Dieselbe Prüfung läuft vor jeder Auswertung: Sie folgt dem heutigen Stand von Feldern und Rollen. */
    @Test
    fun `deleted fields, changed types and deleted roles are noticed`() {
        val source = "field.cf_f_text != 'x'"
        assertThat(check(source)).isNull()
        jdbc.sql("UPDATE field_definition SET data_type = 'number' WHERE key = 'f-text'").update()
        assertThat(check(source)).isEqualTo(VALUE_INVALID)
        jdbc.sql("DELETE FROM field_definition WHERE key = 'f-text'").update()
        assertThat(check(source)).isEqualTo(FIELD_UNKNOWN)
        assertThat(check("field.cf_f_text == null")).isEqualTo(FIELD_UNKNOWN)

        assertThat(check("hasRole('reviewer')")).isEqualTo(ROLE_UNKNOWN)
        val role = data.role("reviewer")
        assertThat(check("hasRole('reviewer')")).isNull()
        assertThat(check("hasRole('Reviewer')")).isEqualTo(ROLE_UNKNOWN)
        jdbc.sql("DELETE FROM role WHERE id = :id").param("id", role).update()
        assertThat(check("hasRole('reviewer')")).isEqualTo(ROLE_UNKNOWN)
    }
}
