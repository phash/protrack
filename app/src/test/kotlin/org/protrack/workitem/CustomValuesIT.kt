package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.springframework.beans.factory.annotation.Autowired
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.util.UUID

/** Werte freier Felder beim Anlegen und Ändern von Tickets (Spec S1-2b 6.2). */
class CustomValuesIT : WorkItemTreeTestBase() {
    @Autowired lateinit var fields: Fields

    @Autowired lateinit var json: JsonMapper

    private lateinit var note: Field

    @BeforeEach
    fun boundText() {
        note = field("note")
        bind(note)
    }

    private fun json(raw: String): JsonNode = json.readTree(raw)

    private fun field(
        key: String,
        type: FieldType = FieldType.TEXT,
        scope: UUID? = null,
        validation: String? = null,
    ) = fields.create(scope, FieldDraft(key, key, type, validation?.let(::json)))

    private fun select(
        vararg names: String,
        type: FieldType = FieldType.SELECT,
    ) = field("select", type).let { fields.setOptions(null, it.id, 1, names.map { n -> OptionDraft(null, n) }) }

    private fun bind(
        field: Field,
        required: Boolean = false,
        default: String? = null,
        type: UUID = epic,
        scope: UUID? = field.projectId,
    ) = fields.bind(scope, type, field.id, required, default?.let(::json), 0)

    private fun create(
        vararg values: Pair<Field, String>,
        actor: Actor = lead,
        parent: Long? = null,
        type: UUID = epic,
    ) = items.create(
        actor,
        project.id,
        NewWorkItem(type, "T", parentNumber = parent, fields = values.associate { (f, v) -> f.id to json(v) }),
    )

    private fun set(
        item: WorkItem,
        vararg values: Pair<Field, String?>,
        actor: Actor = lead,
    ) = items.update(
        actor,
        project.id,
        item.number,
        item.revision,
        WorkItemChange(fields = values.associate { (f, v) -> f.id to v?.let(::json) }),
    )

    private fun stored(item: WorkItem) =
        jdbc
            .sql("SELECT custom::text FROM work_item WHERE id = :id")
            .param("id", item.id)
            .query(String::class.java)
            .single()

    private fun entries(item: WorkItem) =
        items.activity(lead, project.id, item.number, null, 100).map {
            Triple(it.field, it.oldValue, it.newValue)
        }

    @Test
    fun `values are written, changed and cleared with history`() {
        val item = create(note to "\"alt\"")
        assertThat(item.fields).isEqualTo(mapOf(note.id to json("\"alt\"")))
        assertThat(entries(item)).containsExactly(Triple("created", null, null))

        val changed = set(item, note to "\"neu\"")
        assertThat(changed.fields).isEqualTo(mapOf(note.id to json("\"neu\"")))
        assertThat(changed.revision).isEqualTo(2)
        val cleared = set(changed, note to null)
        assertThat(cleared.fields).isEmpty()
        assertThat(stored(cleared)).isEqualTo("{}")

        val key = "custom:${note.id}"
        assertThat(entries(cleared))
            .containsExactly(Triple(key, "neu", null), Triple(key, "alt", "neu"), Triple("created", null, null))
        assertThat(items.roots(lead, project.id, null, 10).single().fields).isEmpty()
    }

    @Test
    fun `title and values change together with one revision`() {
        val item = create()
        val change = WorkItemChange(title = Change.Set("Neu"), fields = mapOf(note.id to json("\"x\"")))

        val changed = items.update(lead, project.id, item.number, 1, change)

        assertThat(changed.revision).isEqualTo(2)
        assertThat(entries(changed).map { it.first }).containsExactly("custom:${note.id}", "title", "created")
    }

    @Test
    fun `the same value changes neither history nor revision`() {
        val amount = field("amount", FieldType.NUMBER).also { bind(it) }
        val multi = select("Rot", "Blau", type = FieldType.MULTI_SELECT).also { bind(it) }
        val (red, blue) = multi.options.map { it.id }
        val item = create(amount to "1.50", multi to """["$blue","$red"]""", note to "\"x\"")
        fields.setOptions(null, multi.id, multi.revision, listOf(OptionDraft(blue, "Blau"), OptionDraft(red, "Rot")))

        val same = set(item, amount to "15e-1", multi to """["$red","$blue"]""", note to "\"x\"")

        assertThat(same).isEqualTo(item)
        assertThat(set(create(), note to null, amount to "null").revision).isEqualTo(1)
        assertThat(entries(item)).hasSize(1)
    }

    /** `0.1` allein fände einen Umweg über `double` nicht. */
    @Test
    fun `numbers keep every digit in ticket and history`() {
        val amount = field("amount", FieldType.NUMBER).also { bind(it) }
        val numbers =
            listOf(
                "0.1" to "0.1",
                "0.000001" to "0.000001",
                "12345678901234.5" to "12345678901234.5",
                "123456789012345" to "123456789012345",
                "1e2" to "100",
            )
        var item = create()
        for ((input, expected) in numbers) {
            item = set(item, amount to input)
            assertThat(
                item.fields
                    .getValue(amount.id)
                    .decimalValue()
                    .toPlainString(),
            ).isEqualTo(expected)
            assertThat(reload(item).fields.getValue(amount.id)).isEqualTo(json(expected))
        }

        val history = items.activity(lead, project.id, item.number, null, 100).filter { it.field != "created" }.reversed()
        assertThat(history.map { BigDecimal("${it.newValue}").toPlainString() }).isEqualTo(numbers.map { it.second })
        assertThat(history.map { it.newValue }).noneMatch { it is Double }
    }

    @Test
    fun `an unknown and an unbound field answer alike`() {
        val unbound = field("unbound")
        val item = create()

        for (id in listOf(unbound.id, UUID.randomUUID())) {
            for (value in listOf(json("\"x\""), json("null"), json("[]"))) {
                assertThat(failure { items.create(lead, project.id, NewWorkItem(epic, "T", fields = mapOf(id to value))) })
                    .isEqualTo("field.unknown" to 400)
                assertThat(failure { items.update(lead, project.id, item.number, 1, WorkItemChange(fields = mapOf(id to value))) })
                    .isEqualTo("field.unknown" to 400)
            }
            assertThat(failure { items.update(lead, project.id, item.number, 1, WorkItemChange(fields = mapOf(id to null))) })
                .isEqualTo("field.unknown" to 400)
        }
        assertThat(reload(item)).isEqualTo(item)
    }

    @Test
    fun `a field of another project at a global type does not exist here`() {
        val other = data.projectWithLevels("XX").id
        val foreign = field("foreign", scope = other)
        bind(foreign, required = true, default = "\"x\"")
        val own = field("own", scope = project.id)
        bind(own, default = "\"y\"")

        val item = create()

        assertThat(item.fields.keys).containsExactly(own.id)
        assertThat(failure { set(item, foreign to "\"x\"") }).isEqualTo("field.unknown" to 400)
        assertThat(failure { create(foreign to "\"x\"") }).isEqualTo("field.unknown" to 400)
        jdbc.sql("UPDATE work_item SET custom = CAST(:c AS jsonb)").param("c", """{"${foreign.id}":"z"}""").update()
        assertThat(reload(item).fields).isEmpty()
    }

    @Test
    fun `unbinding hides values and binding again shows them`() {
        val other = field("other").also { bind(it) }
        val item = create(note to "\"bleibt\"")
        fields.unbind(null, epic, note.id)

        val hidden = reload(item)
        assertThat(hidden.fields).isEmpty()
        assertThat(failure { set(hidden, note to null) }).isEqualTo("field.unknown" to 400)
        val changed = set(hidden, other to "\"x\"")
        set(changed, other to null)

        bind(note)
        assertThat(reload(item).fields).isEqualTo(mapOf(note.id to json("\"bleibt\"")))
    }

    @Test
    fun `a default fills only a missing field and only on creation`() {
        val old = create()
        bind(note, required = true, default = "\"vor\"")

        assertThat(create().fields).isEqualTo(mapOf(note.id to json("\"vor\"")))
        assertThat(create(note to "\"selbst\"").fields).isEqualTo(mapOf(note.id to json("\"selbst\"")))
        for (empty in listOf("null", "\" \"")) assertThat(failure { create(note to empty) }).isEqualTo("field.required" to 400)
        val renamed = items.update(lead, project.id, old.number, 1, WorkItemChange(title = Change.Set("Neu")))
        assertThat(renamed.fields).isEmpty()

        bind(note, required = false, default = "\"vor\"")
        assertThat(create(note to "null").fields).isEmpty()
    }

    @Test
    fun `a new required field leaves old tickets editable but cannot be emptied`() {
        val other = field("other").also { bind(it) }
        val old = create()
        bind(note, required = true)

        val renamed = items.update(lead, project.id, old.number, 1, WorkItemChange(title = Change.Set("Neu")))
        val touched = set(renamed, other to "\"x\"")
        assertThat(touched.revision).isEqualTo(3)
        assertThat(failure { create() }).isEqualTo("field.required" to 400)
        assertThat(failure { set(touched, note to null) }).isEqualTo("field.required" to 400)
        val filled = set(touched, note to "\"da\"")
        for (empty in listOf(null, "null", "\"\"")) assertThat(failure { set(filled, note to empty) }).isEqualTo("field.required" to 400)
        assertThat(reload(old)).isEqualTo(filled)
    }

    @Test
    fun `a stricter validation applies only to submitted fields`() {
        val other = field("other").also { bind(it) }
        val item = create(note to "\"lang genug\"")
        fields.update(null, note.id, 1, FieldChange("note", json("""{"maxLength":3}""")))

        val changed = set(item, other to "\"x\"")

        assertThat(changed.fields.getValue(note.id)).isEqualTo(json("\"lang genug\""))
        assertThat(failure { set(changed, note to "\"vier\"") }).isEqualTo("field.valueInvalid" to 400)
        assertThat(set(changed, note to "\"neu\"").fields.getValue(note.id)).isEqualTo(json("\"neu\""))
    }

    @Test
    fun `an archived option stays but cannot be chosen anew`() {
        val field = select("Rot", "Blau").also { bind(it) }
        val (red, blue) = field.options.map { it.id }
        val item = create(field to "\"$red\"")
        fields.setOptions(null, field.id, field.revision, listOf(OptionDraft(red, "Rot", archived = true), OptionDraft(blue, "Blau")))

        assertThat(set(item, field to "\"$red\"", note to "\"x\"").fields.getValue(field.id)).isEqualTo(json("\"$red\""))
        assertThat(failure { create(field to "\"$red\"") }).isEqualTo("field.valueInvalid" to 400)
        val blueItem = set(reload(item), field to "\"$blue\"")
        assertThat(failure { set(blueItem, field to "\"$red\"") }).isEqualTo("field.valueInvalid" to 400)
    }

    @Test
    fun `a default that became invalid does not fill`() {
        val option = select("Rot")
        bind(option, default = "\"${option.options.single().id}\"")
        fields.setOptions(null, option.id, option.revision, listOf(OptionDraft(option.options.single().id, "Rot", archived = true)))
        bind(note, default = "\"lang genug\"")
        fields.update(null, note.id, 1, FieldChange("note", json("""{"maxLength":3}""")))

        assertThat(create().fields).isEmpty()

        bind(option, required = true, default = "\"${option.options.single().id}\"")
        assertThat(failure { create() }).isEqualTo("field.required" to 400)
    }

    @Test
    fun `a user field takes only accounts that see the ticket`() {
        val user = field("reviewer", FieldType.USER).also { bind(it) }
        val stranger = data.user("stranger")
        val secret = item(epic, rank = 2)
        val public = create()

        for (id in listOf(member.id, stranger, UUID.randomUUID())) {
            assertThat(failure { set(secret, user to "\"$id\"") }).isEqualTo("field.valueInvalid" to 400)
        }
        for (id in listOf(stranger, UUID.randomUUID())) {
            assertThat(failure { create(user to "\"$id\"") }).isEqualTo("field.valueInvalid" to 400)
        }
        assertThat(set(secret, user to "\"${editor.id}\"").fields).isEqualTo(mapOf(user.id to json("\"${editor.id}\"")))
        assertThat(set(public, user to "\"${guest.id}\"").fields).isEqualTo(mapOf(user.id to json("\"${guest.id}\"")))
    }

    @Test
    fun `a new ticket checks accounts against the level of its parent or the default level`() {
        val user = field("reviewer", FieldType.USER).also { bind(it) }
        val parent = item(phase, rank = 1)

        assertThat(failure { create(user to "\"${guest.id}\"", parent = parent.number) }).isEqualTo("field.valueInvalid" to 400)
        assertThat(create(user to "\"${member.id}\"", parent = parent.number).fields).hasSize(1)
        assertThat(create(user to "\"${guest.id}\"").fields).hasSize(1)

        bind(user, default = "\"${guest.id}\"")
        assertThat(create(parent = parent.number).fields).isEmpty()
        assertThat(create().fields).hasSize(1)
        jdbc
            .sql("UPDATE project SET default_level_id = :level WHERE id = :id")
            .param("level", schemeLevels[1])
            .param("id", project.id)
            .update()
        assertThat(create().fields).isEmpty()
        assertThat(failure { create(user to "\"${guest.id}\"") }).isEqualTo("field.valueInvalid" to 400)
    }

    @Test
    fun `an account that lost sight stays until it is changed`() {
        val user = field("reviewer", FieldType.USER).also { bind(it) }
        val root = item(epic)
        val filled = set(root, user to "\"${guest.id}\"")
        val raised = setLevel(filled, 2)
        assertThat(raised.fields).isEqualTo(filled.fields)

        val kept = set(raised, user to "\"${guest.id}\"", note to "\"x\"")

        assertThat(kept.fields).hasSize(2)
        assertThat(entries(kept).first().first).isEqualTo("custom:${note.id}")
        assertThat(failure { set(kept, user to "\"${member.id}\"") }).isEqualTo("field.valueInvalid" to 400)
    }

    @Test
    fun `an error in a field does not reveal an invisible parent or ticket`() {
        val user = field("reviewer", FieldType.USER).also { bind(it) }
        bind(note, required = true)
        val hidden = item(phase, rank = 2)
        val hiddenEpic = item(epic, rank = 2)
        val inputs =
            listOf(
                emptyArray(),
                arrayOf(note to "1"),
                arrayOf(note to "\"x\"", user to "\"${guest.id}\""),
                arrayOf(note to "\"x\"", user to "\"${editor.id}\""),
                arrayOf(field("unbound") to "1"),
            )

        for (values in inputs) {
            for (parent in listOf(hidden.number, 999)) {
                assertThat(failure { create(*values, actor = member, parent = parent) }).isEqualTo("workItem.notFound" to 404)
            }
            for (target in listOf(hiddenEpic, hiddenEpic.copy(number = 999))) {
                assertThat(failure { set(target, *values, actor = member) }).isEqualTo("workItem.notFound" to 404)
            }
        }
        assertThat(failure { set(item(epic), note to "1", actor = guest) }).isEqualTo("auth.forbidden" to 403)
    }

    @Test
    fun `a stale revision is reported before the values`() {
        val item = create()

        assertThat(failure { set(item.copy(revision = 7), note to "1") }).isEqualTo("workItem.revisionConflict" to 412)
    }

    @Test
    fun `moving keeps the values`() {
        val item = create(note to "\"x\"")

        assertThat(move(item, item(phase)).fields).isEqualTo(item.fields)
    }
}
