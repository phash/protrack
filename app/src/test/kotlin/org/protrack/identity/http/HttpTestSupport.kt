package org.protrack.identity.http

import jakarta.servlet.http.Cookie
import org.protrack.identity.Account
import org.protrack.identity.Accounts
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.MvcResult
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders
import org.springframework.test.web.servlet.request.RequestPostProcessor

const val SESSION_COOKIE = "SESSION"
const val PASSWORD = "correct horse battery"

/** Legt ein aktives Konto mit [PASSWORD] direkt per SQL an. */
fun activeAccount(
    accounts: Accounts,
    jdbc: JdbcClient,
    encoder: PasswordEncoder,
    login: String,
    isAdmin: Boolean = false,
    password: String = PASSWORD,
): Account {
    val a = accounts.create(login, login, isAdmin)
    jdbc
        .sql("UPDATE app_user SET status = 'active', password_hash = :h WHERE id = :id")
        .param("id", a.id)
        .param("h", encoder.encode(password))
        .update()
    return accounts.find(a.id)!!
}

fun MvcResult.sessionCookie(): Cookie? = response.getCookie(SESSION_COOKIE)

fun loginJson(
    login: String,
    password: String,
): String = """{"login":${jsonString(login)},"password":${jsonString(password)}}"""

fun jsonString(s: String): String = "\"" + s.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

/**
 * CSRF wie die Oberfläche: Cookie `XSRF-TOKEN` per `GET /api/v1/session` holen und als Cookie plus Kopfzeile
 * `X-XSRF-TOKEN` mitsenden.
 */
fun MockMvc.xsrf(): RequestPostProcessor {
    val token =
        perform(MockMvcRequestBuilders.get("/api/v1/session"))
            .andReturn()
            .response
            .getCookie(XSRF_COOKIE)!!
            .value
    return RequestPostProcessor { request ->
        val cookies = request.cookies?.toList().orEmpty() + Cookie(XSRF_COOKIE, token)
        request.setCookies(*cookies.toTypedArray())
        request.addHeader("X-XSRF-TOKEN", token)
        request
    }
}

const val XSRF_COOKIE = "XSRF-TOKEN"
