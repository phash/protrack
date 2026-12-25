package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.workitem.FieldType.BOOLEAN
import org.protrack.workitem.FieldType.DATE
import org.protrack.workitem.FieldType.MULTI_SELECT
import org.protrack.workitem.FieldType.NUMBER
import org.protrack.workitem.FieldType.SELECT
import org.protrack.workitem.FieldType.TEXT
import org.protrack.workitem.FieldType.USER
import org.protrack.workitem.MigrationReport.Example
import org.protrack.workitem.internal.JdbcFieldMigrations
import java.util.UUID

/** Wechsel des Datentyps mit Probelauf (Spec S1-2b 7.4, 7.5). */
class FieldMigrationIT : FieldMigrationTestBase() {
    /** Wandelt [value] um, prüft Probelauf gegen Lauf und liefert den neuen Wert. */
    private fun converted(
        field: Field,
        target: FieldType,
        value: String,
    ): String? {
        val item = itemWith(field, value)
        val planned = dryRun(field, target)
        assertThat(planned.total to planned.convertible).isEqualTo(1L to 1L)
        assertThat(run(field, target)).isEqualTo(planned)
        assertThat(current(field).dataType).isEqualTo(target)
        return stored(item.id, field)?.toString()
    }

    /** Alles, was eine Migration ändern kann. */
    private fun state(): List<Any> =
        listOf(
            "SELECT id, custom::text, revision FROM work_item ORDER BY id",
            "SELECT id, data_type, validation::text, revision FROM field_definition ORDER BY id",
            "SELECT * FROM field_option ORDER BY id",
            "SELECT type_id, default_value::text FROM field_binding ORDER BY type_id",
            "SELECT id FROM activity ORDER BY id",
        ).map { jdbc.sql(it).query().listOfRows() }

    @Test
    fun `text becomes a number without losing a digit`() {
        assertThat(converted(boundField(TEXT), NUMBER, "\"0.1\"")).isEqualTo("0.1")
    }

    /** Läse die Migration als `double`, gälte die Zahl als unwandelbar und „leeren“ löschte sie. */
    @Test
    fun `a number becomes text without losing a digit`() {
        assertThat(converted(boundField(NUMBER), TEXT, "0.1")).isEqualTo("\"0.1\"")
    }

    @Test
    fun `a boolean becomes text`() {
        assertThat(converted(boundField(BOOLEAN), TEXT, "true")).isEqualTo("\"true\"")
    }

    @Test
    fun `text becomes a boolean`() {
        assertThat(converted(boundField(TEXT), BOOLEAN, "\"false\"")).isEqualTo("false")
    }

    @Test
    fun `text becomes a date and back, and the tickets stay as they are`() {
        val field = boundField(TEXT)
        val item = itemWith(field, "\"2026-12-25\"")

        assertThat(run(field, DATE).convertible).isEqualTo(1)
        assertThat(run(field, TEXT).convertible).isEqualTo(1)

        assertThat(reload(item)).isEqualTo(item)
        assertThat(history(item)).isEmpty()
        assertThat(current(field).revision).isEqualTo(3)
    }

    @Test
    fun `a selection becomes text, archived options included, and its options go`() {
        val field = boundField(SELECT, "Rot", "Blau")
        val (red, blue) = field.options
        fields.setOptions(null, field.id, 2, listOf(OptionDraft(red.id, "Rot", archived = true), OptionDraft(blue.id, "Blau")))

        assertThat(converted(field, TEXT, "\"${red.id}\"")).isEqualTo("\"Rot\"")

        assertThat(jdbc.sql("SELECT count(*) FROM field_option").query(Long::class.java).single()).isZero()
    }

    @Test
    fun `several options become text in the order of their position`() {
        val field = boundField(MULTI_SELECT, "Rot", "Blau")
        val (red, blue) = field.options

        assertThat(converted(field, TEXT, """["${blue.id}","${red.id}"]""")).isEqualTo("\"Rot, Blau\"")
    }

    @Test
    fun `a selection becomes a list and back, options stay with their archive state`() {
        val field = boundField(SELECT, "Rot", "Blau")
        val (red, blue) = field.options
        fields.setOptions(null, field.id, 2, listOf(OptionDraft(red.id, "Rot", archived = true), OptionDraft(blue.id, "Blau")))
        val item = itemWith(field, "\"${red.id}\"")
        val before = current(field).options

        run(field, MULTI_SELECT)
        assertThat(stored(item.id, field)).isEqualTo(json("""["${red.id}"]"""))
        run(field, SELECT)

        assertThat(stored(item.id, field)).isEqualTo(json("\"${red.id}\""))
        assertThat(current(field).options).isEqualTo(before)
    }

    @Test
    fun `a list with two options does not become a selection`() {
        val field = boundField(MULTI_SELECT, "Rot", "Blau")
        val value = field.options.joinToString(",", "[", "]") { "\"${it.id}\"" }
        val item = itemWith(field, value)

        assertThat(dryRun(field, SELECT, actor = admin).impossible).isEqualTo(1)
        run(field, SELECT, onImpossible = OnImpossible.CLEAR, impossible = 1)

        assertThat(stored(item.id, field)).isNull()
    }

    @Test
    fun `an account becomes its name, whoever migrates, and an unknown one is impossible`() {
        val field = boundField(USER, scope = project.id)
        val item = itemWith(field, "\"${guest.id}\"")
        itemWith(field, "\"${UUID(7, 7)}\"")

        run(field, TEXT, actor = deputy, onImpossible = OnImpossible.CLEAR, impossible = 1)

        assertThat(stored(item.id, field)).isEqualTo(json("\"guest\""))
    }

    @Test
    fun `text chooses existing options, archived ones too, and creates the missing ones on request`() {
        val field = boundField(TEXT, scope = project.id)
        // Ein Textfeld hat über die Dienste keine Auswahlwerte; hier steht einer, damit der archivierte Treffer prüfbar ist.
        val old = data.option(field.id, "Alt", 0)
        jdbc.sql("UPDATE field_option SET archived = true").update()
        val items = listOf("Rot", "Alt", "Blau", "Rot").map { itemWith(field, "\"$it\"") }

        val without = dryRun(field, SELECT)
        assertThat(without.impossible to without.missingOptions).isEqualTo(3L to listOf("Blau", "Rot"))
        val planned = dryRun(field, SELECT, create = true)
        assertThat(planned.impossible to planned.missingOptions).isEqualTo(0L to listOf("Blau", "Rot"))
        assertThat(run(field, SELECT, create = true)).isEqualTo(planned)

        val options = current(field).options
        assertThat(options.map { Triple(it.name, it.position, it.archived) })
            .containsExactly(Triple("Alt", 0, true), Triple("Blau", 1, false), Triple("Rot", 2, false))
        val ids = options.associate { it.name to json("\"${it.id}\"") }
        assertThat(items.map { stored(it.id, field) }).containsExactly(ids["Rot"], json("\"$old\""), ids["Blau"], ids["Rot"])
    }

    /** Ein Name nur aus unsichtbaren Tickets zählt nicht zur Grenze: Sonst verriete ihn der Fehler. */
    @Test
    fun `at most 200 options, counting only those to be created`() {
        val field = boundField(TEXT, scope = project.id)
        data.option(field.id, "Name 0", 0)
        bulk(200, "'Name ' || n", field)
        itemWith(field, "\"geheim\"", rank = 2)
        val before = state()

        for (call in listOf({ dryRun(field, SELECT, create = true) }, { run(field, SELECT, create = true, impossible = 1) })) {
            assertThat(failure { call() }).isEqualTo("fieldMigration.tooManyOptions" to 409)
        }
        assertThat(state()).isEqualTo(before)
        val without = dryRun(field, SELECT)
        assertThat(without.missingOptions.size to without.otherMissingOptions).isEqualTo(200 to 0)
        assertThat(dryRun(field, SELECT, actor = deputy).otherMissingOptions).isEqualTo(1)

        jdbc.sql("UPDATE work_item SET custom = '{}' WHERE number = 200").update()
        val done = run(field, SELECT, create = true, onImpossible = OnImpossible.CLEAR, impossible = 1, actor = deputy)
        assertThat(done.missingOptions.size to done.otherMissingOptions).isEqualTo(199 to 1)
        assertThat(current(field).options).hasSize(200)
    }

    @Test
    fun `an option is created only from a visible ticket or a default`() {
        val field = boundField(TEXT, scope = project.id, default = "\"Vorgabe\"")
        val open = itemWith(field, "\"offen\"", rank = 1)
        val secret = itemWith(field, "\"geheim\"", rank = 2)
        // Zuerst in einem unsichtbaren, dann in einem sichtbaren Ticket.
        val both = listOf(2, 0).map { itemWith(field, "\"beides\"", rank = it) }

        val planned = dryRun(field, SELECT, create = true, actor = deputy)

        assertThat(listOf(planned.total, planned.convertible, planned.impossible)).containsExactly(4, 3, 1)
        assertThat(planned.missingOptions to planned.otherMissingOptions).isEqualTo(listOf("Vorgabe", "beides", "offen") to 1)
        assertThat(planned.examples).isEmpty()
        assertThat(failure { run(field, SELECT, create = true, impossible = 1, actor = deputy) })
            .isEqualTo("fieldMigration.impossibleValues" to 409)
        val done = run(field, SELECT, create = true, onImpossible = OnImpossible.CLEAR, impossible = 1, actor = deputy)

        assertThat(done).isEqualTo(planned)
        val options = current(field).options.associate { it.name to json("\"${it.id}\"") }
        assertThat(options.keys).containsExactly("Vorgabe", "beides", "offen")
        assertThat((both + open + secret).map { stored(it.id, field) })
            .containsExactly(options["beides"], options["beides"], options["offen"], null)
    }

    @Test
    fun `an administrator without a role creates no option from tickets`() {
        val field = boundField(TEXT)
        itemWith(field, "\"Rot\"")

        val done = run(field, SELECT, create = true, onImpossible = OnImpossible.CLEAR, impossible = 1)

        assertThat(done.missingOptions to done.otherMissingOptions).isEqualTo(emptyList<String>() to 1)
        assertThat(current(field).options).isEmpty()
    }

    /** `bind` ändert die Revision des Felds nicht, und Standardwerte haben keine Historie. */
    @Test
    fun `a default set after the dry run is not lost without confirmation`() {
        val field = boundField(TEXT)
        val planned = dryRun(field, NUMBER)
        fields.bind(null, story, field.id, false, json("\"x\""), 0)
        val before = state()

        for (onImpossible in OnImpossible.entries) {
            assertThat(failure { run(field, NUMBER, onImpossible = onImpossible, clearedDefaults = planned.clearedDefaults) })
                .isEqualTo("fieldMigration.reportOutdated" to 409)
        }

        assertThat(state()).isEqualTo(before)
        assertThat(run(field, NUMBER, clearedDefaults = 1).clearedDefaults).isEqualTo(1)
    }

    @Test
    fun `an error after the first block leaves everything unchanged`() {
        val field = boundField(TEXT, default = "\"7\"")
        bulk(2_500, "n::text", field)
        val before = state()
        jdbc
            .sql(
                "CREATE FUNCTION test_fail() RETURNS trigger LANGUAGE plpgsql " +
                    "AS ${'$'}${'$'} BEGIN RAISE EXCEPTION 'test_fail'; END ${'$'}${'$'}",
            ).update()
        try {
            jdbc
                .sql(
                    "CREATE TRIGGER test_fail BEFORE UPDATE ON work_item FOR EACH ROW WHEN (NEW.number = 1500) " +
                        "EXECUTE FUNCTION test_fail()",
                ).update()
            assertThatThrownBy { run(field, NUMBER) }.hasStackTraceContaining("test_fail")
        } finally {
            jdbc.sql("DROP FUNCTION test_fail CASCADE").update()
        }

        assertThat(state()).isEqualTo(before)
        assertThat(run(field, NUMBER).total).isEqualTo(2_500)
    }

    @Test
    fun `every conversion outside the table is refused`() {
        val field = boundField(NUMBER)

        for (target in listOf(NUMBER, DATE, BOOLEAN, SELECT, MULTI_SELECT, USER)) {
            assertThat(failure { dryRun(field, target) }).isEqualTo("fieldMigration.notAllowed" to 400)
            assertThat(failure { run(field, target) }).isEqualTo("fieldMigration.notAllowed" to 400)
        }
    }

    @Test
    fun `a dry run changes nothing, nor does any refused run`() {
        val field = boundField(TEXT, default = "\"x\"", validation = """{"maxLength":10}""")
        itemWith(field, "\"1\"")
        itemWith(field, "\"x\"")
        val before = state()

        assertThat(dryRun(field, NUMBER).let { listOf(it.total, it.convertible, it.impossible) }).containsExactly(2, 1, 1)
        assertThat(failure { run(field, NUMBER, impossible = 1, clearedDefaults = 1) }).isEqualTo("fieldMigration.impossibleValues" to 409)
        for (wrong in listOf(0L, 2L)) {
            assertThat(
                failure { run(field, NUMBER, impossible = wrong, clearedDefaults = 1) },
            ).isEqualTo("fieldMigration.reportOutdated" to 409)
            assertThat(failure { run(field, NUMBER, onImpossible = OnImpossible.CLEAR, impossible = wrong, clearedDefaults = 1) })
                .isEqualTo("fieldMigration.reportOutdated" to 409)
        }
        assertThat(failure { run(field, NUMBER, impossible = 1, revision = 7) }).isEqualTo("field.revisionConflict" to 412)

        assertThat(state()).isEqualTo(before)
    }

    @Test
    fun `clearing empties the value, with history and one revision per changed ticket`() {
        val field = boundField(TEXT)
        val good = itemWith(field, "\"5\"")
        val bad = itemWith(field, "\"fünf\"")
        val without = item(epic)

        val planned = dryRun(field, NUMBER)
        assertThat(run(field, NUMBER, onImpossible = OnImpossible.CLEAR, impossible = 1)).isEqualTo(planned)

        assertThat(listOf(good, bad, without).map { reload(it).revision - it.revision }).containsExactly(1, 1, 0)
        assertThat(reload(good).fields).isEqualTo(mapOf(field.id to json("5")))
        assertThat(reload(bad).fields).isEmpty()
        val name = "custom:${field.id}"
        assertThat(history(good)).containsExactly(Entry(name, "5", "5", "field_migration", null))
        assertThat(history(bad)).containsExactly(Entry(name, "fünf", null, "field_migration", null))
        val entry = items.activity(lead, project.id, good.number, null, 10).single()
        assertThat(entry.principalId to entry.oldValue).isEqualTo(admin.id to "5")
        assertThat(entry.newValue).isEqualTo(5)
    }

    @Test
    fun `values without a binding and other fields of a ticket`() {
        val field = boundField(TEXT)
        val other = fields.create(null, FieldDraft("other", "Anderes", TEXT))
        val item = itemWith(field, "\"5\"")
        jdbc.sql("UPDATE work_item SET custom = custom || jsonb_build_object(:id, 'bleibt')").param("id", "${other.id}").update()
        fields.unbind(null, epic, field.id)

        assertThat(run(field, NUMBER).total).isEqualTo(1)

        fields.bind(null, epic, field.id, false, null, 0)
        assertThat(reload(item).fields).isEqualTo(mapOf(field.id to json("5")))
        assertThat(stored(item.id, other)).isEqualTo(json("\"bleibt\""))
    }

    @Test
    fun `a global field is migrated in every project`() {
        val field = boundField(TEXT)
        val here = itemWith(field, "\"1\"")
        val far = data.projectWithLevels("FAR")
        val there = data.workItem(far.id, epic, far.securityLevelIds[0]).also { put(it, field, "\"2\"") }

        assertThat(run(field, NUMBER).total).isEqualTo(2)

        assertThat(stored(here.id, field) to stored(there, field)).isEqualTo(json("1") to json("2"))
    }

    @Test
    fun `defaults are converted or cleared and the validation is reset`() {
        val field = boundField(TEXT, default = "\"7\"", validation = """{"maxLength":4}""")
        fields.bind(null, story, field.id, true, json("\"x\""), 0)

        assertThat(dryRun(field, NUMBER).clearedDefaults).isEqualTo(1)
        assertThat(run(field, NUMBER, clearedDefaults = 1).clearedDefaults).isEqualTo(1)

        assertThat(fields.bindings(null, epic).single().defaultValue).isEqualTo(json("7"))
        assertThat(fields.bindings(null, story).single().let { it.defaultValue to it.required }).isEqualTo(null to true)
        assertThat(current(field).validation).isEqualTo(FieldValidation.Number(null, null))
        assertThat(current(field).revision).isEqualTo(field.revision + 1)
        assertThat(items.create(lead, project.id, NewWorkItem(epic, "T")).fields).isEqualTo(mapOf(field.id to json("7")))
    }

    @Test
    fun `an option named only by a default is created too`() {
        val field = boundField(TEXT, default = "\"Rot\"")

        val report = run(field, SELECT, create = true)

        assertThat(report.missingOptions to report.clearedDefaults).isEqualTo(listOf("Rot") to 0)
        val red = current(field).options.single()
        assertThat(fields.bindings(null, epic).single().defaultValue).isEqualTo(json("\"${red.id}\""))
    }

    @Test
    fun `examples and names come only from visible tickets, numbers from all`() {
        val field = boundField(TEXT, scope = project.id)
        val open = itemWith(field, "\"offen\"", rank = 1)
        itemWith(field, "\"geheim\"", rank = 2)
        // Der Name kommt zuerst in einem unsichtbaren, dann in einem sichtbaren Ticket vor.
        itemWith(field, "\"beides\"", rank = 2)
        val both = itemWith(field, "\"beides\"", rank = 0)

        val report = dryRun(field, SELECT, actor = deputy)

        assertThat(report.total to report.impossible).isEqualTo(4L to 4L)
        assertThat(report.examples)
            .containsExactly(Example("PT", open.number, json("\"offen\"")), Example("PT", both.number, json("\"beides\"")))
        assertThat(report.missingOptions to report.otherMissingOptions).isEqualTo(listOf("beides", "offen") to 1)
        assertThat(dryRun(field, SELECT, create = true, actor = deputy).let { it.missingOptions to it.otherMissingOptions })
            .isEqualTo(listOf("beides", "offen") to 1)
        val done = run(field, SELECT, onImpossible = OnImpossible.CLEAR, impossible = 4, actor = deputy)
        assertThat(done).isEqualTo(report)
    }

    @Test
    fun `at most 20 examples`() {
        val field = boundField(TEXT, scope = project.id)
        val numbers = List(21) { itemWith(field, "\"x\"").number }

        val report = dryRun(field, NUMBER)

        assertThat(report.impossible).isEqualTo(21)
        assertThat(report.examples.map { it.number }).isEqualTo(numbers.take(20))
    }

    @Test
    fun `a project field needs start migration, a global field the administrator`() {
        val own = boundField(TEXT, scope = project.id)
        val global = fields.create(null, FieldDraft("global", "Global", TEXT))
        val stranger = Actor.human(data.user("stranger"))

        fun both(
            field: Field,
            actor: Actor,
            scope: UUID? = field.projectId,
        ) = listOf(
            failure { migrations.dryRun(actor, scope, field.id, MigrationRequest(NUMBER)) },
            failure { migrations.run(actor, scope, field.id, 7, MigrationRequest(NUMBER), OnImpossible.ABORT, 0, 0) },
        ).distinct().single()

        listOf(editor, guest, admin).forEach { assertThat(both(own, it)).isEqualTo("auth.forbidden" to 403) }
        listOf(stranger, Actor.SYSTEM).forEach { assertThat(both(own, it)).isEqualTo("project.notFound" to 404) }
        listOf(lead, stranger, Actor.SYSTEM).forEach { assertThat(both(global, it)).isEqualTo("auth.forbidden" to 403) }
        assertThat(both(global, lead, project.id)).isEqualTo("field.notFound" to 404)
        assertThat(both(own, admin, null)).isEqualTo("field.notFound" to 404)
        // Die harte Sperre der Agentengrenze gilt auch im Auftrag eines Berechtigten.
        assertThat(both(own, Actor.agent(lead.id, UUID(7, 7)))).isEqualTo("auth.forbidden" to 403)
        assertThat(both(global, Actor.agent(admin.id, UUID(7, 7)))).isEqualTo("auth.forbidden" to 403)
        assertThat(failure { dryRun(own, NUMBER, actor = deputy) }).isNull()
        assertThat(failure { dryRun(global, NUMBER) }).isNull()
    }

    @Test
    fun `2500 tickets in several blocks`() {
        val field = boundField(TEXT)
        bulk(2_500, "CASE WHEN n % 1000 = 0 THEN 'x' ELSE n::text END", field)

        val planned = dryRun(field, NUMBER)
        assertThat(listOf(planned.total, planned.convertible, planned.impossible)).containsExactly(2_500, 2_498, 2)
        assertThat(run(field, NUMBER, onImpossible = OnImpossible.CLEAR, impossible = 2)).isEqualTo(planned)

        val sums =
            jdbc
                .sql(
                    "SELECT count(*) FILTER (WHERE custom -> :id = to_jsonb(number)) || ' ' || count(*) FILTER (WHERE custom = '{}') " +
                        "|| ' ' || min(revision) || ' ' || max(revision) FROM work_item",
                ).param("id", "${field.id}")
                .query(String::class.java)
                .single()
        assertThat(sums).isEqualTo("2498 2 2 2")
        assertThat(historySize()).isEqualTo(2_500)
    }

    @Test
    fun `100000 tickets are accepted, one more is refused`() {
        val field = boundField(TEXT)
        bulk(100_001, "'1'", field)

        assertThat(failure { dryRun(field, NUMBER) }).isEqualTo("fieldMigration.tooLarge" to 409)
        assertThat(failure { run(field, NUMBER) }).isEqualTo("fieldMigration.tooLarge" to 409)

        jdbc.sql("DELETE FROM work_item WHERE number = 1").update()
        assertThat(dryRun(field, NUMBER).total).isEqualTo(100_000)
    }

    @Test
    fun `tickets with a value are found through the index`() {
        val field = boundField(TEXT)
        bulk(20_000, "'1'", fields.create(null, FieldDraft("other", "Anderes", TEXT)))
        jdbc.sql("VACUUM ANALYZE work_item").update()

        val plan =
            jdbc
                .sql("EXPLAIN ${JdbcFieldMigrations.VALUES}")
                .param("fieldId", "${field.id}")
                .param("limit", 100_001)
                .query(String::class.java)
                .list()

        assertThat(plan.joinToString("\n")).contains("work_item_custom_gin")
    }
}
