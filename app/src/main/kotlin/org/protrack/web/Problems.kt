package org.protrack.web

import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType

/** Schreibt `application/problem+json` außerhalb von Spring MVC (Filter, Einstiegspunkt); [key] ist ein fester Katalogschlüssel. */
internal object Problems {
    const val AUTH_REQUIRED = "auth.required"
    const val AUTH_FORBIDDEN = "auth.forbidden"
    const val AUTH_INVALID = "auth.invalid"
    const val REQUEST_INVALID = "request.invalid"
    const val REQUEST_TOO_LARGE = "request.tooLarge"
    const val SERVER_ERROR = "server.error"
    const val TOKEN_FORBIDDEN = "token.forbidden"
    const val TOKEN_INVALID = "token.invalid"

    private val KEY = Regex("[a-zA-Z._]+")

    fun write(
        response: HttpServletResponse,
        status: HttpStatus,
        key: String,
        cause: String? = null,
        action: String? = null,
    ) {
        require(listOfNotNull(key, cause, action).all(KEY::matches)) { "unexpected problem key" }
        val more = cause?.let { ""","cause":"$it"""" }.orEmpty() + action?.let { ""","action":"$it"""" }.orEmpty()
        response.status = status.value()
        response.contentType = MediaType.APPLICATION_PROBLEM_JSON_VALUE
        response.writer.write(
            """{"type":"about:blank","title":"${status.reasonPhrase}","status":${status.value()},"key":"$key"$more}""",
        )
    }
}
