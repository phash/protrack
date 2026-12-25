package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.TestData
import org.protrack.testsupport.whileOpen
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import tools.jackson.databind.JsonNode
import tools.jackson.databind.json.JsonMapper
import java.math.BigDecimal
import java.time.LocalDate
import java.util.UUID

/** Felder, Auswahlwerte und Bindungen (Spec S1-2b 6.1); die Werte am Ticket prüft [CustomValuesIT]. */
class FieldsIT : PostgresTestBase() {
    @Autowired lateinit var fields: Fields

    @Autowired lateinit var types: WorkItemTypes

    @Autowired lateinit var transactions: PlatformTransactionManager

    @Autowired lateinit var json: JsonMapper

    private lateinit var projectA: TestData.ProjectIds
    private lateinit var a: UUID
    private lateinit var b: UUID

    @BeforeEach
    fun projects() {
        projectA = data.projectWithLevels("AA")
        a = projectA.id
        b = data.projectWithLevels("BB").id
    }

    private fun failure(block: () -> Unit) = catchThrowableOfType(WorkItemException::class.java) { block() }?.let { it.key to it.status }

    private fun json(raw: String): JsonNode = json.readTree(raw)

    private fun field(
        key: String,
        type: FieldType = FieldType.TEXT,
        project: UUID? = null,
        validation: String? = null,
    ) = fields.create(project, FieldDraft(key, "Name $key", type, validation?.let(::json)))

    private fun select(
        vararg names: String,
        type: FieldType = FieldType.SELECT,
        project: UUID? = null,
    ): Field = field("select", type, project).let { fields.setOptions(project, it.id, 1, names.map { n -> OptionDraft(null, n) }) }

    private fun reload(field: Field): Field {
        val listed = field.projectId?.let { fields.usableIn(it, withUsage = true) } ?: fields.global()
        return listed.single { it.id == field.id }
    }

    private fun Field.drafts() = options.map { OptionDraft(it.id, it.name, it.archived) }

    private fun setOptions(
        field: Field,
        drafts: List<OptionDraft>,
        revision: Long = field.revision,
    ) = fields.setOptions(field.projectId, field.id, revision, drafts)

    private fun bind(
        type: UUID,
        field: Field,
        scope: UUID? = null,
        required: Boolean = false,
        default: String? = null,
        position: Int = 0,
    ) = fields.bind(scope, type, field.id, required, default?.let(::json), position)

    /** Ticket im Projekt `AA` mit [custom], an den Diensten vorbei. */
    private fun ticket(
        type: UUID,
        custom: String,
    ): UUID {
        val id = data.workItem(a, type, projectA.securityLevelIds[0])
        custom(id, custom)
        return id
    }

    private fun custom(
        id: UUID,
        custom: String,
    ) = jdbc
        .sql("UPDATE work_item SET custom = CAST(:custom AS jsonb) WHERE id = :id")
        .param("custom", custom)
        .param("id", id)
        .update()

    @Test
    fun `create returns the field as it is stored`() {
        val created = fields.create(a, FieldDraft("amount", "  Betrag ", FieldType.NUMBER, json("""{"min":0.10,"max":1e2}""")))

        assertThat(created).isEqualTo(
            Field(
                id = created.id,
                key = "amount",
                name = "Betrag",
                dataType = FieldType.NUMBER,
                projectId = a,
                validation = FieldValidation.Number(BigDecimal("0.1"), BigDecimal("100")),
                options = emptyList(),
                inUse = false,
                revision = 1,
            ),
        )
        assertThat(fields.usableIn(a, withUsage = true)).containsExactly(created)
        val due = field("due", FieldType.DATE, validation = """{"earliest":"2026-01-01"}""")
        assertThat(due.validation).isEqualTo(FieldValidation.Date(LocalDate.of(2026, 1, 1), null))
    }

    @Test
    fun `lists contain only the fields of the scope, by key`() {
        field("zeta")
        field("own", project = a)
        field("alpha")
        field("other", project = b)

        assertThat(fields.global().map { it.key }).containsExactly("alpha", "zeta")
        assertThat(fields.usableIn(a, withUsage = false).map { it.key }).containsExactly("alpha", "own", "zeta")
        assertThat(fields.usableIn(b, withUsage = false).map { it.key }).containsExactly("alpha", "other", "zeta")
    }

    @Test
    fun `keys have the fixed form and do not overlap between global and project fields`() {
        for (key in listOf("", "a", "1a", "Ab", "a_b", "ab\n", "a".repeat(33), "a\u0000")) {
            assertThat(failure { field(key) }).`as`(key).isEqualTo("field.keyInvalid" to 400)
        }
        field("severity")
        field("customer", project = a)
        field("customer", project = b)

        for ((key, project) in listOf("severity" to null, "severity" to a, "customer" to a, "customer" to null)) {
            assertThat(failure { field(key, project = project) }).`as`("$key $project").isEqualTo("field.keyTaken" to 409)
        }
    }

    @Test
    fun `the same key created at the same time is taken`() {
        val result = whileOpen(transactions, jdbc, { field("customer", project = a) }) { failure { field("customer") } }

        assertThat(result).isEqualTo("field.keyTaken" to 409)
    }

    @Test
    fun `names of fields and options are checked`() {
        val select = select("A")
        val invalid = listOf("", " \n", "\u0001", "x".repeat(101))
        invalid.forEach {
            assertThat(failure { fields.create(null, FieldDraft("other", it, FieldType.TEXT)) }).isEqualTo("field.nameInvalid" to 400)
            assertThat(failure { fields.update(null, select.id, 2, FieldChange(it, null)) }).isEqualTo("field.nameInvalid" to 400)
            assertThat(failure { setOptions(select, listOf(OptionDraft(null, it))) }).isEqualTo("field.optionInvalid" to 400)
        }
        listOf("a\u0000b", "a\uD83D", "\uDE00b").forEach {
            assertThat(failure { fields.create(null, FieldDraft("other", it, FieldType.TEXT)) }).isEqualTo("request.invalid" to 400)
            assertThat(failure { fields.update(null, select.id, 2, FieldChange(it, null)) }).isEqualTo("request.invalid" to 400)
            assertThat(failure { setOptions(select, listOf(OptionDraft(null, it))) }).isEqualTo("request.invalid" to 400)
        }
        assertThat(reload(select)).isEqualTo(select)
        val longest = "\uD83D\uDE00".repeat(100)
        assertThat(setOptions(select, listOf(OptionDraft(null, " $longest "))).options.map { it.name }).containsExactly(longest)
    }

    @Test
    fun `update sets name and validation with the expected revision`() {
        val field = field("note")

        val changed = fields.update(null, field.id, 1, FieldChange(" Notiz ", json("""{"maxLength":5}""")))

        assertThat(changed).isEqualTo(field.copy(name = "Notiz", validation = FieldValidation.Text(5), revision = 2))
        assertThat(fields.update(null, field.id, 2, FieldChange("Notiz", json("""{"maxLength":5}""")))).isEqualTo(changed)
        assertThat(failure { fields.update(null, field.id, 1, FieldChange("x", null)) }).isEqualTo("field.revisionConflict" to 412)
        assertThat(failure { fields.update(null, field.id, 2, FieldChange("x", json("""{"min":1}"""))) })
            .isEqualTo("field.validationInvalid" to 400)
        assertThat(failure { field("other", validation = """{"maxLength":0}""") }).isEqualTo("field.validationInvalid" to 400)
        assertThat(reload(field)).isEqualTo(changed)
    }

    @Test
    fun `a field outside the scope is not found`() {
        val global = field("severity", FieldType.SELECT)
        val own = field("customer", FieldType.SELECT, a)
        val type = data.type("task")

        for ((id, scope) in listOf(global.id to a, own.id to null, own.id to b, UUID.randomUUID() to a)) {
            val calls =
                listOf<() -> Unit>(
                    { fields.update(scope, id, 1, FieldChange("x", null)) },
                    { fields.delete(scope, id) },
                    { fields.setOptions(scope, id, 1, emptyList()) },
                )
            calls.forEach { assertThat(failure(it)).isEqualTo("field.notFound" to 404) }
        }
        for ((id, scope) in listOf(own.id to null, own.id to b, UUID.randomUUID() to a)) {
            assertThat(failure { fields.bind(scope, type, id, false, null, 0) }).isEqualTo("field.notFound" to 404)
            assertThat(failure { fields.unbind(scope, type, id) }).isEqualTo("field.notFound" to 404)
        }
    }

    @Test
    fun `a field is deleted only without binding and without values`() {
        val field = field("note")
        val type = data.type("task")
        bind(type, field)
        val item = ticket(type, """{"${field.id}":"x"}""")
        assertThat(reload(field).inUse).isTrue()
        assertThat(failure { fields.delete(null, field.id) }).isEqualTo("field.inUse" to 409)

        fields.unbind(null, type, field.id)
        assertThat(reload(field).inUse).isTrue()
        assertThat(failure { fields.delete(null, field.id) }).isEqualTo("field.inUse" to 409)

        custom(item, "{}")
        bind(type, field)
        assertThat(reload(field).inUse).isTrue()
        assertThat(failure { fields.delete(null, field.id) }).isEqualTo("field.inUse" to 409)

        fields.unbind(null, type, field.id)
        assertThat(reload(field).inUse).isFalse()
        fields.delete(null, field.id)
        assertThat(fields.global()).isEmpty()
    }

    @Test
    fun `options keep the given order, can swap names and disappear when unused`() {
        val field = select("Hoch", "Mittel", "Tief")
        val (high, middle, low) = field.options
        assertThat(field.revision).isEqualTo(2)
        assertThat(field.options.map { it.position }).containsExactly(0, 1, 2)

        val changed =
            setOptions(
                field,
                listOf(OptionDraft(low.id, "Hoch"), OptionDraft(high.id, "Tief"), OptionDraft(null, "Mittel", archived = true)),
            )

        assertThat(changed.revision).isEqualTo(3)
        assertThat(changed.options.map { Triple(it.name, it.position, it.archived) })
            .containsExactly(Triple("Hoch", 0, false), Triple("Tief", 1, false), Triple("Mittel", 2, true))
        assertThat(changed.options.map { it.id }).startsWith(low.id, high.id).doesNotContain(middle.id)
        assertThat(setOptions(changed, changed.drafts())).isEqualTo(changed)
        assertThat(failure { setOptions(changed, emptyList(), revision = 2) }).isEqualTo("field.revisionConflict" to 412)
        assertThat(setOptions(changed, emptyList()).options).isEmpty()
    }

    @Test
    fun `invalid option lists change nothing`() {
        val field = select("Rot", "Blau")
        val red = field.options[0]
        val other = field("other", FieldType.SELECT).let { setOptions(it, listOf(OptionDraft(null, "X"))) }.options.single()
        val invalid =
            listOf(
                listOf(OptionDraft(null, "Rot"), OptionDraft(null, " Rot ")),
                listOf(OptionDraft(red.id, "Rot"), OptionDraft(red.id, "Blau")),
                listOf(OptionDraft(other.id, "X")),
                listOf(OptionDraft(UUID.randomUUID(), "X")),
            )
        invalid.forEach { assertThat(failure { setOptions(field, it) }).`as`("$it").isEqualTo("field.optionInvalid" to 400) }
        assertThat(failure { setOptions(field("text"), listOf(OptionDraft(null, "X")), 1) }).isEqualTo("field.optionInvalid" to 400)
        assertThat(reload(field)).isEqualTo(field)
        assertThat(setOptions(field, field.drafts() + OptionDraft(null, "rot")).options).hasSize(3)
    }

    @Test
    fun `an archived option keeps its name and the name stays taken`() {
        val field = select("Rot", "Blau")
        val (red, blue) = field.options
        val blueDraft = OptionDraft(blue.id, "Blau")
        assertThat(failure { setOptions(field, listOf(OptionDraft(red.id, "Alt", archived = true), blueDraft)) })
            .isEqualTo("field.optionInvalid" to 400)

        val archived = setOptions(field, listOf(OptionDraft(red.id, "Rot", archived = true), blueDraft))

        assertThat(failure { setOptions(archived, archived.drafts() + OptionDraft(null, "Rot")) }).isEqualTo("field.optionInvalid" to 400)
        assertThat(failure { setOptions(archived, listOf(OptionDraft(red.id, "Alt", archived = true), blueDraft)) })
            .isEqualTo("field.optionInvalid" to 400)
        // Aufheben und zugleich umbenennen, auch wenn der alte Name im selben Aufruf neu vergeben wird.
        for (extra in listOf(emptyList(), listOf(OptionDraft(null, "Rot")))) {
            assertThat(failure { setOptions(archived, listOf(OptionDraft(red.id, "Alt"), blueDraft) + extra) })
                .isEqualTo("field.optionInvalid" to 400)
        }
        assertThat(reload(archived)).isEqualTo(archived)
        assertThat(setOptions(archived, listOf(OptionDraft(red.id, "Rot"), blueDraft)).options.map { it.archived }).containsOnly(false)
    }

    @Test
    fun `at most 200 options`() {
        val field = field("select", FieldType.SELECT)
        val drafts = List(201) { OptionDraft(null, "Wert $it") }

        assertThat(failure { setOptions(field, drafts) }).isEqualTo("field.limitReached" to 409)
        assertThat(setOptions(field, drafts.take(200)).options).hasSize(200)
    }

    @Test
    fun `an option used by a ticket or a default is archived instead of deleted`() {
        val type = data.type("task")
        for (dataType in listOf(FieldType.SELECT, FieldType.MULTI_SELECT)) {
            val key = dataType.key.replace('_', '-')
            val field = field(key, dataType).let { setOptions(it, listOf("Rot", "Blau", "Grau").map { n -> OptionDraft(null, n) }) }
            val (red, blue, gray) = field.options

            fun value(option: FieldOption) = if (dataType == FieldType.SELECT) "\"${option.id}\"" else "[\"${option.id}\"]"
            ticket(type, """{"${field.id}":${value(red)}}""")
            bind(type, field, default = value(blue))

            val used = reload(field)
            assertThat(used.options.map { it.inUse }).`as`(key).containsExactly(true, true, false)
            for (removed in listOf(red, blue)) {
                assertThat(failure { setOptions(used, used.drafts().filter { it.id != removed.id }) })
                    .`as`("$key ${removed.name}")
                    .isEqualTo("field.optionInUse" to 409)
            }
            val archived = setOptions(used, listOf(OptionDraft(red.id, "Rot", true), OptionDraft(blue.id, "Blau", true)))
            assertThat(archived.options.map { it.id }).doesNotContain(gray.id)
        }
    }

    @Test
    fun `in a project only the usage of its own fields is told, and only on demand`() {
        val type = data.type("task")
        val global = select("Rot")
        val own = field("own", FieldType.SELECT, a).let { setOptions(it, listOf("Rot", "Blau").map { n -> OptionDraft(null, n) }) }
        val red = own.options[0].id
        ticket(type, """{"${own.id}":"$red","${global.id}":"${global.options[0].id}"}""")

        fun usage(fields: List<Field>) = fields.associate { it.key to (it.inUse to it.options.map(FieldOption::inUse)) }

        assertThat(usage(fields.usableIn(a, withUsage = true)))
            .isEqualTo(mapOf("own" to (true to listOf(true, false)), "select" to (null to listOf(null))))
        assertThat(usage(fields.usableIn(a, withUsage = false)))
            .isEqualTo(mapOf("own" to (null to listOf(null, null)), "select" to (null to listOf(null))))
        assertThat(usage(fields.global())).isEqualTo(mapOf("select" to (true to listOf(true))))
    }

    /** 330 volle Auswahlfelder: mehr Werte, als eine Anweisung an PostgreSQL Parameter haben darf (65 535). */
    @Test
    fun `the usage of more options than a statement has parameters is told`() {
        jdbc
            .sql(
                """
                WITH f AS (INSERT INTO field_definition (id, key, name, data_type, project_id)
                           SELECT gen_random_uuid(), 'f' || g, 'F', 'select', :project FROM generate_series(1, 330) g RETURNING id)
                INSERT INTO field_option (id, field_id, name, position)
                SELECT gen_random_uuid(), f.id, 'Wert ' || n, n FROM f, generate_series(0, 199) n
                """.trimIndent(),
            ).param("project", a)
            .update()
        val (fieldId, optionId) =
            jdbc
                .sql("SELECT field_id, id FROM field_option LIMIT 1")
                .query { rs, _ -> rs.getObject(1, UUID::class.java) to rs.getObject(2, UUID::class.java) }
                .single()
        ticket(data.type("task"), """{"$fieldId":"$optionId"}""")

        val listed = fields.usableIn(a, withUsage = true)

        assertThat(listed.flatMap { it.options }).hasSize(66_000)
        assertThat(listed.filter { it.inUse == true }.map { it.id }).containsExactly(fieldId)
        assertThat(listed.flatMap { it.options }.filter { it.inUse == true }.map { it.id }).containsExactly(optionId)
    }

    /** Eine zweite Änderung in derselben Transaktion darf wieder Namen tauschen. */
    @Test
    fun `options can be reordered twice in one transaction`() {
        val field = select("Rot", "Blau")
        val (red, blue) = field.options
        TransactionTemplate(transactions).executeWithoutResult {
            setOptions(field, listOf(OptionDraft(red.id, "Blau"), OptionDraft(blue.id, "Rot")))
            setOptions(field, listOf(OptionDraft(blue.id, "Blau"), OptionDraft(red.id, "Rot")), revision = 3)
        }
        assertThat(reload(field).options.map { it.name to it.id }).containsExactly("Blau" to blue.id, "Rot" to red.id)
    }

    @Test
    fun `the scope of a binding follows from field and type`() {
        val globalType = data.type("task")
        val ownType = data.type("audit", projectId = a)
        val global = field("severity")
        val own = field("customer", project = a)

        assertThat(bind(globalType, global).projectId).isNull()
        assertThat(bind(globalType, own, scope = a, position = 1).projectId).isEqualTo(a)
        assertThat(bind(ownType, global, scope = a).projectId).isEqualTo(a)
        assertThat(bind(ownType, own, scope = a).projectId).isEqualTo(a)

        assertThat(fields.bindings(null, globalType).map { it.fieldId }).containsExactly(global.id)
        assertThat(fields.bindings(a, globalType).map { it.fieldId }).containsExactly(global.id, own.id)
        assertThat(fields.bindings(b, globalType).map { it.fieldId }).containsExactly(global.id)
    }

    /** Als globale Bindung gälte das Projektfeld in jedem Projekt (Anti-Ziel der Spec). */
    @Test
    fun `a project field cannot be bound globally`() {
        val type = data.type("task")
        val own = field("customer", project = a)

        assertThat(failure { bind(type, own, scope = null) }).isEqualTo("field.notFound" to 404)
        assertThat(jdbc.sql("SELECT count(*) FROM field_binding").query(Long::class.java).single()).isZero()
    }

    @Test
    fun `a project binds and unbinds nothing that is global on both sides`() {
        val type = data.type("task")
        val global = field("severity")
        bind(type, global)

        assertThat(failure { bind(type, global, scope = a, required = true) }).isEqualTo("auth.forbidden" to 403)
        assertThat(failure { fields.unbind(a, type, global.id) }).isEqualTo("auth.forbidden" to 403)
        assertThat(fields.bindings(null, type).single().required).isFalse()
    }

    @Test
    fun `a type outside the scope is not found`() {
        val foreign = data.type("audit", projectId = b)
        val own = field("customer", project = a)
        val global = field("severity")

        assertThat(failure { bind(foreign, own, scope = a) }).isEqualTo("type.notFound" to 404)
        assertThat(failure { bind(foreign, global) }).isEqualTo("type.notFound" to 404)
        assertThat(failure { fields.unbind(a, foreign, own.id) }).isEqualTo("type.notFound" to 404)
        for (scope in listOf(null, a)) assertThat(failure { fields.bindings(scope, foreign) }).isEqualTo("type.notFound" to 404)
    }

    @Test
    fun `binding again changes the values of the binding`() {
        val type = data.type("task")
        val field = field("amount", FieldType.NUMBER, validation = """{"max":10}""")
        bind(type, field, default = "1.50")

        val changed = bind(type, field, required = true, default = "2", position = 3)

        assertThat(changed).isEqualTo(FieldBinding(type, field.id, null, true, json("2"), 3))
        assertThat(fields.bindings(null, type)).containsExactly(changed)
        assertThat(failure { bind(type, field, default = "11") }).isEqualTo("field.valueInvalid" to 400)
        assertThat(failure { bind(type, field, default = "\"2\"") }).isEqualTo("field.valueInvalid" to 400)
        assertThat(failure { bind(type, field, position = -1) }).isEqualTo("request.invalid" to 400)
        assertThat(fields.bindings(null, type)).containsExactly(changed)
        assertThat(bind(type, field, default = "null").defaultValue).isNull()

        fields.unbind(null, type, field.id)
        assertThat(failure { fields.unbind(null, type, field.id) }).isEqualTo("field.notFound" to 404)
    }

    @Test
    fun `an archived default stays when the binding is changed but cannot be chosen anew`() {
        val type = data.type("task")
        val field = select("Rot", "Blau")
        val (red, blue) = field.options
        bind(type, field, default = "\"${red.id}\"")
        setOptions(field, field.drafts().map { it.copy(archived = true) })

        assertThat(bind(type, field, default = "\"${red.id}\"", position = 2).position).isEqualTo(2)
        assertThat(failure { bind(type, field, default = "\"${blue.id}\"") }).isEqualTo("field.valueInvalid" to 400)
    }

    @Test
    fun `at most 50 fields per type and project`() {
        val type = data.type("task")
        repeat(49) { data.binding(type, data.field("global-$it", "text")) }
        val own = field("own", project = a)
        bind(type, own, scope = a)
        val second = field("second", project = a)
        val global = field("global")

        assertThat(failure { bind(type, second, scope = a) }).isEqualTo("field.limitReached" to 409)
        assertThat(failure { bind(type, global) }).isEqualTo("field.limitReached" to 409)
        assertThat(bind(type, own, scope = a, position = 7).position).isEqualTo(7)
        assertThat(bind(type, field("other", project = b), scope = b).projectId).isEqualTo(b)

        fields.unbind(a, type, own.id)
        assertThat(failure { bind(type, global) }).`as`("Projekt BB hat schon 50").isEqualTo("field.limitReached" to 409)
    }

    @Test
    fun `deleting a type removes its bindings`() {
        val field = field("severity")
        val type = types.create(null, TypeDraft("risk", "Risiko", "flag", emptySet(), emptySet(), true)).id
        val kept = data.type("task")
        bind(type, field)
        bind(kept, field)

        types.delete(null, type)

        assertThat(jdbc.sql("SELECT type_id FROM field_binding").query(UUID::class.java).list()).containsExactly(kept)
    }
}
