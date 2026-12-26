package org.protrack.project.http

import ch.qos.logback.classic.Level
import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.protrack.common.Actor
import org.protrack.identity.http.PASSWORD
import org.protrack.identity.http.jsonString
import org.protrack.identity.http.xsrf
import org.protrack.project.AccessTokens
import org.protrack.project.CurrentActor
import org.protrack.project.PermissionAction.ADMINISTER
import org.protrack.project.PermissionAction.VIEW
import org.protrack.testsupport.TestData
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.http.HttpMethod
import org.springframework.http.HttpMethod.DELETE
import org.springframework.http.HttpMethod.GET
import org.springframework.http.HttpMethod.POST
import org.springframework.http.HttpMethod.PUT
import org.springframework.http.MediaType
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request
import java.time.Duration
import java.time.Instant
import java.time.OffsetDateTime
import java.util.UUID

/**
 * Verwaltung der Tokens über REST (Spec S1-7 4.1, 4.2). `mia` verwaltet das Projekt PT, `vic` sieht es nur, `otto` gehört nicht dazu, `root`
 * ist Administrator ohne Mitgliedschaft.
 */
class AccessTokenApiIT : ApiTestBase() {
    @Autowired lateinit var tokens: AccessTokens

    private lateinit var project: TestData.ProjectIds
    private lateinit var mia: UUID
    private lateinit var vic: UUID

    @BeforeEach
    fun people() {
        val manager = data.role("manager")
        val viewer = data.role("viewer")
        val scheme = data.permissionScheme("std", mapOf(manager to setOf(VIEW, ADMINISTER), viewer to setOf(VIEW)))
        project = data.project("PT", scheme, data.securityScheme("std", listOf("public")).id)
        mia = active("mia").id
        vic = active("vic").id
        active("otto")
        active("root", isAdmin = true)
        for ((role, person) in mapOf(manager to mia, viewer to vic)) {
            val group = data.group("g-$person".take(20))
            data.groupMember(group, person)
            data.member(project.id, role, group)
        }
    }

    private fun create(
        cookie: Cookie,
        body: String = """{"name":"CI","allProjects":true}""",
    ): MvcResult = call(POST, "/api/v1/tokens", cookie, body)

    private fun MvcResult.secret() = field("secret")

    /** Für Vergleiche, deren Text bei einem Fehler im Testbericht stünde. */
    private val MvcResult.masked get() = json.replace(secret(), "***")

    private fun isValid(secret: String) = tokens.authenticate(secret) != null

    private val MvcResult.outcome get() = status to key

    @Test
    fun `the plain text comes once, in an answer nobody stores`() {
        val cookie = loggedIn("vic")

        val created = create(cookie, """{"name":" CI ","projectIds":["${project.id}"],"actions":["edit"],"validDays":7}""")

        assertThat(created.status).isEqualTo(201)
        assertThat(created.response.getHeaders("Cache-Control")).containsExactly("no-store")
        val secret = created.secret()
        assertThat(tokens.authenticate(secret)?.userId).isEqualTo(vic)
        val listed = call(GET, "/api/v1/tokens", cookie)
        assertThat(listed.status).isEqualTo(200)
        assertThat(secret in listed.json).isFalse()
        assertThat(listed.json).doesNotContain("secret")
        val token = """"name":"CI","allProjects":false,"projectIds":["${project.id}"],"actions":["view","edit"]"""
        assertThat(created.masked).contains(token)
        assertThat(listed.json).contains(token).contains("\"revokedAt\":null").contains(created.field("id"))
        val lifetime = Duration.between(Instant.parse(listed.field("createdAt")), Instant.parse(listed.field("expiresAt")))
        assertThat(lifetime).isEqualTo(Duration.ofDays(7))
    }

    @Test
    fun `without further details a token only views and lasts 30 days`() {
        val created = create(loggedIn("vic"))

        assertThat(created.masked).contains(""""allProjects":true,"projectIds":null,"actions":["view"]""")
        val lifetime = Duration.between(Instant.parse(created.field("createdAt")), Instant.parse(created.field("expiresAt")))
        assertThat(lifetime).isEqualTo(Duration.ofDays(30))
    }

    @Test
    fun `an invalid body creates nothing`() {
        val cookie = loggedIn("vic")
        val id = project.id
        val bad =
            mapOf(
                "" to "request.invalid",
                "[]" to "request.invalid",
                "{" to "request.invalid",
                """{"allProjects":true}""" to "request.invalid",
                """{"name":null,"allProjects":true}""" to "request.invalid",
                """{"name":5,"allProjects":true}""" to "request.invalid",
                """{"name":"a\u0000b","allProjects":true}""" to "request.invalid",
                """{"name":"a","allProjects":true,"userId":"$mia"}""" to "request.invalid",
                """{"name":"a","name":"b","allProjects":true}""" to "request.invalid",
                """{"name":"a","allProjects":"true"}""" to "request.invalid",
                """{"name":"a","allProjects":true,"projectIds":["$id"]}""" to "request.invalid",
                """{"name":"a","projectIds":["1-1-1-1-1"]}""" to "request.invalid",
                """{"name":"a","projectIds":"$id"}""" to "request.invalid",
                """{"name":"a","allProjects":true,"actions":["fly"]}""" to "request.invalid",
                """{"name":"a","allProjects":true,"actions":[null]}""" to "request.invalid",
                """{"name":"a","allProjects":true,"validDays":"5"}""" to "request.invalid",
                """{"name":"a","allProjects":true,"validDays":1.5}""" to "request.invalid",
                """{"name":"a","allProjects":true,"validDays":0}""" to "token.validityInvalid",
                """{"name":"a","allProjects":true,"validDays":91}""" to "token.validityInvalid",
                """{"name":" ","allProjects":true}""" to "token.nameInvalid",
                """{"name":"a","allProjects":true,"actions":["administer"]}""" to "token.actionBlocked",
                """{"name":"a"}""" to "token.projectsInvalid",
                """{"name":"a","allProjects":false}""" to "token.projectsInvalid",
                """{"name":"a","projectIds":[]}""" to "token.projectsInvalid",
            )
        for ((body, key) in bad) assertThat(create(cookie, body).outcome).describedAs(body).isEqualTo(400 to key)
        assertThat(create(loggedIn("otto"), """{"name":"a","projectIds":["$id"]}""").outcome).isEqualTo(404 to "project.notFound")
        assertThat(tokenCount()).isZero()
    }

    private fun tokenCount() = jdbc.sql("SELECT count(*) FROM access_token").query(Int::class.java).single()

    /** Sonst entstünde ein Token, dessen Klartext niemand bekommt. */
    @Test
    fun `an Accept without JSON creates nothing`() {
        val builder = request(POST, "/api/v1/tokens").cookie(loggedIn("vic")).accept(MediaType.TEXT_PLAIN)
        val body = """{"name":"a","allProjects":true}"""
        val answer = mvc.perform(builder.with(mvc.xsrf()).contentType(MediaType.APPLICATION_JSON).content(body)).andReturn()

        assertThat(answer.status).isEqualTo(406)
        assertThat(tokenCount()).isZero()
    }

    @Test
    fun `creating needs a login and a CSRF token`() {
        assertThat(call(POST, "/api/v1/tokens", loggedIn("vic"), "{}", csrf = false).outcome).isEqualTo(403 to "auth.forbidden")
        assertThat(create(Cookie("SESSION", "x")).outcome).isEqualTo(401 to "auth.required")
        assertThat(call(GET, "/api/v1/tokens", Cookie("SESSION", "x")).outcome).isEqualTo(401 to "auth.required")
    }

    @Test
    fun `a foreign token looks like a missing one, also to an administrator among his own`() {
        val cookie = loggedIn("vic")
        val created = create(cookie)
        val path = "/api/v1/tokens/${created.field("id")}"
        val missing = UUID.randomUUID()

        for (stranger in listOf("mia", "root")) {
            val foreign = call(DELETE, path, loggedIn(stranger))
            assertThat(foreign.outcome).describedAs(stranger).isEqualTo(404 to "token.notFound")
            val unknown = call(DELETE, "/api/v1/tokens/$missing", loggedIn(stranger))
            assertThat(foreign.json.replace(created.field("id"), "")).isEqualTo(unknown.json.replace("$missing", ""))
            assertThat(call(GET, "/api/v1/tokens", loggedIn(stranger)).json).isEqualTo("[]")
        }
        assertThat(isValid(created.secret())).isTrue()

        assertThat(call(DELETE, path, cookie).status).isEqualTo(204)
        assertThat(call(DELETE, path, cookie).status).isEqualTo(204)
        assertThat(isValid(created.secret())).isFalse()
        assertThat(call(GET, "/api/v1/tokens", cookie).json).contains("\"revokedAt\":\"")
        assertThat(call(DELETE, "/api/v1/tokens/1-1-1-1-1", cookie).outcome).isEqualTo(400 to "request.invalid")
    }

    @Test
    fun `administrators see and revoke the tokens of any account, nobody else does`() {
        val created = create(loggedIn("vic"))
        val list = "/api/v1/admin/users/$vic/tokens"
        val revoke = "/api/v1/admin/tokens/${created.field("id")}"

        assertThat(call(GET, list, loggedIn("mia")).outcome).isEqualTo(403 to "auth.forbidden")
        assertThat(call(DELETE, revoke, loggedIn("mia")).outcome).isEqualTo(403 to "auth.forbidden")
        assertThat(isValid(created.secret())).isTrue()

        val root = loggedIn("root")
        assertThat(call(GET, list, root).json).contains(created.field("id")).doesNotContain("secret")
        val unknown = UUID.randomUUID()
        assertThat(call(GET, "/api/v1/admin/users/$unknown/tokens", root).outcome).isEqualTo(404 to "user.notFound")
        assertThat(call(DELETE, "/api/v1/admin/tokens/$unknown", root).outcome).isEqualTo(404 to "token.notFound")
        assertThat(call(DELETE, revoke, root).status).isEqualTo(204)
        assertThat(isValid(created.secret())).isFalse()
    }

    @Test
    fun `only who administers the project sees, blocks and unblocks the tokens used there`() {
        val token = data.token(vic)
        data.tokenUse(project.id, token, Instant.parse("2026-12-24T10:00:00Z"))
        val list = "/api/v1/projects/PT/tokens"
        val block = "$list/$token/block"
        val createdAt =
            jdbc
                .sql("SELECT created_at FROM access_token")
                .query(OffsetDateTime::class.java)
                .single()
                .toInstant()
        val blocked = { jdbc.sql("SELECT count(*) FROM project_token_block").query(Int::class.java).single() }

        for ((person, answer) in mapOf("vic" to (403 to "auth.forbidden"), "otto" to (404 to "project.notFound"))) {
            val cookie = loggedIn(person)
            for ((method, path) in listOf(GET to list, PUT to block, DELETE to block)) {
                assertThat(call(method, path, cookie).outcome).describedAs("$person $method").isEqualTo(answer)
            }
        }
        assertThat(blocked()).isZero()

        for (person in listOf("mia", "root")) {
            val cookie = loggedIn(person)

            fun entry(isBlocked: Boolean) =
                """[{"id":"$token","name":"token","user":{"id":"$vic","displayName":"vic"},""" +
                    """"createdAt":"$createdAt","lastUsedAt":"2026-12-24T10:00:00Z","isBlocked":$isBlocked,"valid":true}]"""
            assertThat(call(GET, list, cookie).json).isEqualTo(entry(false))
            repeat(2) { assertThat(call(PUT, block, cookie).status).isEqualTo(204) }
            assertThat(call(GET, list, cookie).json).isEqualTo(entry(true))
            repeat(2) { assertThat(call(DELETE, block, cookie).status).isEqualTo(204) }
            assertThat(call(GET, list, cookie).json).isEqualTo(entry(false))
            // Gültig, aber hier nie benutzt: wie unbekannt.
            for (id in listOf(data.token(vic), UUID.randomUUID())) {
                assertThat(call(PUT, "$list/$id/block", cookie).outcome).isEqualTo(404 to "token.notFound")
                assertThat(call(DELETE, "$list/$id/block", cookie).outcome).isEqualTo(404 to "token.notFound")
            }
        }
    }

    /** Kein Ablauf und kein Grund: Das ist Sache des Menschen, dem der Token gehört. */
    @Test
    fun `the project learns only that a token is no longer valid`() {
        val token = data.token(vic)
        data.tokenUse(project.id, token)
        tokens.revoke(CurrentActor.Caller(Actor.human(vic), isAdmin = false), token)

        val listed = call(GET, "/api/v1/projects/PT/tokens", loggedIn("mia")).json
        assertThat(listed).contains("\"valid\":false").doesNotContain("expiresAt", "revokedAt")
    }

    @Test
    fun `the lists of an account name the latest use and no project`() {
        val cookie = loggedIn("vic")
        val created = create(cookie)
        assertThat(created.masked).contains("\"lastUsedAt\":null", "\"valid\":true")
        val lists = listOf("/api/v1/tokens" to cookie, "/api/v1/admin/users/$vic/tokens" to loggedIn("root"))
        for ((path, viewer) in lists) assertThat(call(GET, path, viewer).json).contains("\"lastUsedAt\":null", "\"valid\":true")

        val hidden = data.project("QQ", data.permissionScheme("other", emptyMap()), project.securitySchemeId()).id
        data.tokenUse(hidden, UUID.fromString(created.field("id")), Instant.parse("2026-12-24T10:00:00Z"))
        for ((path, viewer) in lists) {
            val listed = call(GET, path, viewer).json
            assertThat(listed).contains("\"lastUsedAt\":\"2026-12-24T10:00:00Z\"").doesNotContain("$hidden", "QQ")
        }

        jdbc.sql("UPDATE access_token SET created_at = now() - interval '2 hours', expires_at = now() - interval '1 hour'").update()
        for ((path, viewer) in lists) assertThat(call(GET, path, viewer).json).contains("\"valid\":false", "\"revokedAt\":null")
    }

    private fun TestData.ProjectIds.securitySchemeId(): UUID =
        jdbc
            .sql("SELECT security_scheme_id FROM project WHERE id = :id")
            .param("id", id)
            .query(UUID::class.java)
            .single()

    private fun changePassword(
        cookie: Cookie,
        old: String,
        new: String,
        more: String = "",
    ) = call(PUT, "/api/v1/session/password", cookie, """{"oldPassword":${jsonString(old)},"newPassword":${jsonString(new)}$more}""")

    @Test
    fun `an own password change revokes the tokens only on request`() {
        val secret = create(loggedIn("vic")).secret()

        for (more in listOf("", ""","revokeTokens":false""")) {
            assertThat(changePassword(loggedIn("vic"), PASSWORD, "brand new password", more).status).isEqualTo(204)
            assertThat(isValid(secret)).describedAs(more).isTrue()
            resetPassword()
        }
        assertThat(changePassword(loggedIn("vic"), PASSWORD, "brand new password", ""","revokeTokens":true""").status).isEqualTo(204)
        assertThat(isValid(secret)).isFalse()
    }

    private fun resetPassword() =
        jdbc
            .sql("UPDATE app_user SET password_hash = :hash WHERE id = :id")
            .param("hash", encoder.encode(PASSWORD))
            .param("id", vic)
            .update()

    /** Ein Schreibfehler im Feld ließe sonst Tokens gültig, ohne dass es jemand merkt. */
    @Test
    fun `a password change with an unknown or malformed field changes nothing`() {
        val cookie = loggedIn("vic")
        for (more in listOf(""","revokeToken":true""", ""","revokeTokens":"true"""", ""","newPassword":"brand new password"""")) {
            assertThat(changePassword(cookie, PASSWORD, "brand new password", more).outcome)
                .describedAs(more)
                .isEqualTo(400 to "request.invalid")
        }
        assertThat(loggedIn("vic")).isNotNull()
    }

    /** Ohne Vorgabe in der Anwendung protokolliert der Server ab INFO; hier steht alles auf TRACE. */
    @Test
    fun `no log line, error or listing contains the plain text`() {
        val root = LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME) as Logger
        val loggers = listOf("org.springframework.web", "org.springframework.security", "org.springframework.jdbc", "org.protrack")
        val levels = loggers.map { LoggerFactory.getLogger(it) as Logger }.associateWith { it.level }
        val appender = ListAppender<ILoggingEvent>().also { it.start() }
        root.addAppender(appender)
        val cookie = loggedIn("vic")
        val secret: String
        try {
            levels.keys.forEach { it.level = Level.TRACE }
            secret = create(cookie).secret()
            for (open in listOf("/api/v1/me", "/api/v1/projects")) {
                val answer = mvc.perform(request(GET, open).header("Authorization", "Bearer $secret")).andReturn()
                assertThat(answer.status to (secret in answer.json)).isEqualTo(200 to false)
            }
            for (header in listOf("Bearer $secret", "Bearer ${secret}x", "Basic $secret")) {
                for ((method, path) in listOf<Pair<HttpMethod, String>>(GET to "/api/v1/tokens", DELETE to "/x", POST to "/error")) {
                    val answer = mvc.perform(request(method, path).header("Authorization", header)).andReturn()
                    assertThat(answer.status).isIn(401, 403)
                    assertThat(secret in answer.json).isFalse()
                }
            }
        } finally {
            levels.forEach { (logger, level) -> logger.level = level }
            root.detachAppender(appender)
        }
        val lines = appender.list.toList().map { "${it.formattedMessage} ${it.throwableProxy?.message}" }
        assertThat(lines).anyMatch { it.startsWith("Writing [") }.anyMatch { "INSERT INTO access_token" in it }
        assertThat(lines.filter { secret in it }.map { it.replace(secret, "***") }).isEmpty()
    }
}
