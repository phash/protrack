package org.protrack.workitem.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.workitem.FieldDraft
import org.protrack.workitem.FieldType
import org.protrack.workitem.Fields
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpMethod.POST
import java.util.UUID

private const val ADMIN = "/api/v1/admin/fields"
private const val PROJECT = "/api/v1/projects/PT/fields"
private const val DRY = """{"target":"number","createMissingOptions":false}"""

class FieldMigrationApiIT : WorkItemApiTestBase() {
    @Autowired lateinit var fields: Fields

    private fun allowMigration() {
        jdbc
            .sql(
                "INSERT INTO permission_scheme_grant (scheme_id, role_id, action) " +
                    "SELECT s.id, r.id, 'start_migration' FROM permission_scheme s, role r WHERE s.key = 'std' AND r.key = 'lead'",
            ).update()
    }

    private fun field(
        s: Setup,
        scope: UUID?,
    ): UUID =
        fields.create(scope, FieldDraft("field", "Feld", FieldType.TEXT)).id.also {
            fields.bind(scope, s.epic, it, false, null, 0)
        }

    private fun value(
        number: Long,
        field: UUID,
        value: String,
    ) = jdbc
        .sql("UPDATE work_item SET custom = jsonb_build_object(CAST(:field AS text), :value) WHERE number = :number")
        .param("field", "$field")
        .param("value", value)
        .param("number", number)
        .update()

    private fun run(
        onImpossible: String = "\"clear\"",
        impossible: String = "1",
        clearedDefaults: String = "0",
    ) = """{"target":"number","createMissingOptions":false,"onImpossible":$onImpossible,"expectedImpossible":$impossible,""" +
        """"expectedClearedDefaults":$clearedDefaults}"""

    @Test
    fun `dry run and run of a project field`() {
        val s = Setup()
        allowMigration()
        val field = field(s, s.project.id)
        value(s.ticket(), field, "5")
        val bad = s.ticket()
        value(bad, field, "x")
        val path = "$PROJECT/$field/migration"
        val report =
            """{"total":2,"convertible":1,"impossible":1,"examples":[{"projectKey":"PT","number":$bad,"value":"x"}],""" +
                """"missingOptions":[],"otherMissingOptions":0,"clearedDefaults":0}"""

        val planned = call(POST, "$path/dry-run", s.lea, DRY)
        assertThat(planned.status to planned.json).isEqualTo(200 to report)

        val refused = call(POST, path, s.lea, run(onImpossible = "\"abort\""), ifMatch = "\"1\"")
        assertThat(refused.status to refused.key).isEqualTo(409 to "fieldMigration.impossibleValues")
        val outdated = call(POST, path, s.lea, run(impossible = "0"), ifMatch = "\"1\"")
        assertThat(outdated.status to outdated.key).isEqualTo(409 to "fieldMigration.reportOutdated")

        val defaults = call(POST, path, s.lea, run(clearedDefaults = "1"), ifMatch = "\"1\"")
        assertThat(defaults.status to defaults.key).isEqualTo(409 to "fieldMigration.reportOutdated")

        val done = call(POST, path, s.lea, run(), ifMatch = "\"1\"")
        assertThat(done.status to done.json).isEqualTo(200 to report)
        assertThat(done.etag).isEqualTo("\"2\"")
        assertThat(
            fields.usableIn(s.project.id, withUsage = false).single().let { it.dataType to it.revision },
        ).isEqualTo(FieldType.NUMBER to 2L)

        val stale = call(POST, path, s.lea, run(), ifMatch = "\"1\"")
        assertThat(stale.status to stale.key).isEqualTo(412 to "field.revisionConflict")
        val same = call(POST, "$path/dry-run", s.lea, DRY)
        assertThat(same.status to same.key).isEqualTo(400 to "fieldMigration.notAllowed")
    }

    @Test
    fun `a global field over the admin path, without tickets the administrator cannot see`() {
        val s = Setup()
        val field = field(s, null)
        value(s.ticket(), field, "x")

        val planned = call(POST, "$ADMIN/$field/migration/dry-run", loggedIn("root"), DRY)
        assertThat(planned.status).isEqualTo(200)
        assertThat(planned.tree["impossible"].intValue() to planned.tree["examples"].size()).isEqualTo(1 to 0)
        assertThat(call(POST, "$ADMIN/$field/migration", loggedIn("root"), run(), ifMatch = "\"1\"").status).isEqualTo(200)
    }

    @Test
    fun `rights per path`() {
        val s = Setup()
        val own = field(s, s.project.id)
        val root = loggedIn("root")

        fun both(
            path: String,
            cookie: Cookie,
        ) = listOf(
            call(POST, "$path/migration/dry-run", cookie, DRY),
            call(POST, "$path/migration", cookie, run(), ifMatch = "\"1\""),
        ).map { it.status to it.key }.distinct().single()

        // Noch hat niemand „Migration starten“; Verwalten und Admin-Kennzeichen genügen nicht.
        listOf(s.lea, s.mia, root).forEach { assertThat(both("$PROJECT/$own", it)).isEqualTo(403 to "auth.forbidden") }
        allowMigration()
        listOf(s.mia, loggedIn("vic"), root).forEach { assertThat(both("$PROJECT/$own", it)).isEqualTo(403 to "auth.forbidden") }
        assertThat(both("$PROJECT/$own", loggedIn("otto"))).isEqualTo(404 to "project.notFound")
        assertThat(both("$ADMIN/$own", s.lea).first).isEqualTo(403)
        assertThat(both("$ADMIN/$own", root)).isEqualTo(404 to "field.notFound")
        assertThat(both("$PROJECT/${UUID(7, 7)}", s.lea)).isEqualTo(404 to "field.notFound")
        assertThat(call(POST, "$PROJECT/$own/migration/dry-run", s.lea, DRY, csrf = false).status).isEqualTo(403)
    }

    @Test
    fun `malformed requests are 400`() {
        val s = Setup()
        allowMigration()
        val path = "$PROJECT/${field(s, s.project.id)}/migration"

        listOf(
            "{}",
            "[]",
            """{"target":"number"}""",
            """{"target":"Number","createMissingOptions":false}""",
            """{"target":null,"createMissingOptions":false}""",
            """{"target":"nu\u0000mber","createMissingOptions":false}""",
            """{"target":"number","createMissingOptions":"false"}""",
            """{"target":"number","target":"date","createMissingOptions":false}""",
            """{"target":"number","createMissingOptions":false,"onImpossible":"clear"}""",
        ).forEach { body ->
            val result = call(POST, "$path/dry-run", s.lea, body)
            assertThat(result.status to result.key).`as`(body).isEqualTo(400 to "request.invalid")
        }
        listOf(
            DRY,
            run(onImpossible = "\"CLEAR\""),
            run(onImpossible = "null"),
            run(clearedDefaults = "null"),
            run(clearedDefaults = "-1"),
            run().replace(""","expectedClearedDefaults":0""", ""),
            run(impossible = "null"),
            run(impossible = "-1"),
            run(impossible = "1.0"),
        ).forEach { body ->
            val result = call(POST, path, s.lea, body, ifMatch = "\"1\"")
            assertThat(result.status to result.key).`as`(body).isEqualTo(400 to "request.invalid")
        }
        val missing = call(POST, path, s.lea, run())
        assertThat(missing.status to missing.key).isEqualTo(428 to "request.ifMatchMissing")
    }
}
