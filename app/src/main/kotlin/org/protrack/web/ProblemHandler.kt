package org.protrack.web

import org.protrack.identity.IdentityException
import org.protrack.project.ProjectException
import org.protrack.workitem.WorkItemException
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.core.AuthenticationException
import org.springframework.web.bind.MethodArgumentNotValidException
import org.springframework.web.bind.MissingServletRequestParameterException
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException
import java.net.URI

/** Fachliche und Eingabefehler als `application/problem+json` mit Katalogschlüssel `key`. */
@RestControllerAdvice
class ProblemHandler {
    @ExceptionHandler(IdentityException::class)
    fun identity(e: IdentityException): ResponseEntity<ProblemDetail> = problem(HttpStatusCode.valueOf(e.status), e.key)

    @ExceptionHandler(ProjectException::class)
    fun project(e: ProjectException): ResponseEntity<ProblemDetail> = problem(HttpStatusCode.valueOf(e.status), e.key)

    @ExceptionHandler(WorkItemException::class)
    fun workItem(e: WorkItemException): ResponseEntity<ProblemDetail> = problem(HttpStatusCode.valueOf(e.status), e.key)

    /** Jede fehlgeschlagene Anmeldung gleich: verrät nicht, ob der Anmeldename existiert. */
    @ExceptionHandler(AuthenticationException::class)
    fun authentication(
        @Suppress("UNUSED_PARAMETER") e: AuthenticationException,
    ): ResponseEntity<ProblemDetail> = problem(HttpStatus.UNAUTHORIZED, Problems.AUTH_INVALID)

    @ExceptionHandler(
        HttpMessageNotReadableException::class,
        MethodArgumentNotValidException::class,
        MethodArgumentTypeMismatchException::class,
        MissingServletRequestParameterException::class,
    )
    fun invalidRequest(
        @Suppress("UNUSED_PARAMETER") e: Exception,
    ): ResponseEntity<ProblemDetail> = problem(HttpStatus.BAD_REQUEST, Problems.REQUEST_INVALID)

    private fun problem(
        status: HttpStatusCode,
        key: String,
    ): ResponseEntity<ProblemDetail> {
        val detail = ProblemDetail.forStatus(status)
        detail.type = ABOUT_BLANK
        detail.setProperty("key", key)
        return ResponseEntity.status(status).body(detail)
    }

    private companion object {
        val ABOUT_BLANK: URI = URI.create("about:blank")
    }
}
