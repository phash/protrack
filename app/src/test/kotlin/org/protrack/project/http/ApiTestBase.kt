package org.protrack.project.http

import jakarta.servlet.http.Cookie
import org.assertj.core.api.Assertions.assertThat
import org.protrack.identity.Account
import org.protrack.identity.Accounts
import org.protrack.identity.http.PASSWORD
import org.protrack.identity.http.activeAccount
import org.protrack.identity.http.loginJson
import org.protrack.identity.http.sessionCookie
import org.protrack.identity.http.xsrf
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc
import org.springframework.http.HttpMethod
import org.springframework.http.MediaType
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request

/** Anmeldung, CSRF und JSON-Hilfen für die HTTP-Tests des Moduls project (Muster aus `AdminApiIT`). */
@AutoConfigureMockMvc
abstract class ApiTestBase : PostgresTestBase() {
    @Autowired lateinit var mvc: MockMvc

    @Autowired lateinit var accounts: Accounts

    @Autowired lateinit var encoder: PasswordEncoder

    protected fun active(
        login: String,
        isAdmin: Boolean = false,
    ): Account = activeAccount(accounts, jdbc, encoder, login, isAdmin)

    protected fun loggedIn(login: String): Cookie {
        val result =
            mvc
                .perform(
                    post("/api/v1/session")
                        .with(mvc.xsrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(loginJson(login, PASSWORD)),
                ).andReturn()
        assertThat(result.response.status).isEqualTo(200)
        return result.sessionCookie()!!
    }

    /** Anfrage mit Sitzung, CSRF-Token (außer [csrf] false), optionalem JSON-Körper und optionaler Kopfzeile `If-Match`. */
    protected fun call(
        method: HttpMethod,
        path: String,
        cookie: Cookie,
        body: String? = null,
        csrf: Boolean = true,
        ifMatch: String? = null,
    ): MvcResult {
        val builder = request(method, path).cookie(cookie)
        if (csrf) builder.with(mvc.xsrf())
        ifMatch?.let { builder.header("If-Match", it) }
        body?.let { builder.contentType(MediaType.APPLICATION_JSON).content(it) }
        return mvc.perform(builder).andReturn()
    }

    protected val MvcResult.status: Int get() = response.status

    protected val MvcResult.json: String get() = response.contentAsString

    /** Wert des Feldes `key` einer `problem+json`-Antwort. */
    protected val MvcResult.key: String? get() = Regex("\"key\":\"([^\"]+)\"").find(json)?.groupValues?.get(1)

    /** Erster Wert des Feldes [field] (Zeichenkette) in der Antwort. */
    protected fun MvcResult.field(field: String): String = Regex("\"$field\":\"([^\"]+)\"").find(json)!!.groupValues[1]
}
