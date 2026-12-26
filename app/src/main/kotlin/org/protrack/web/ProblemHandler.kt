package org.protrack.web

import jakarta.servlet.http.HttpServletResponse
import org.apache.tomcat.util.http.InvalidParameterException
import org.protrack.common.http.RequestException
import org.protrack.identity.IdentityException
import org.protrack.project.ProjectException
import org.protrack.project.TokenForbiddenException
import org.protrack.project.TokenInvalidException
import org.protrack.query.QueryException
import org.protrack.workflow.RuleViolation
import org.protrack.workflow.WorkflowException
import org.protrack.workitem.WorkItemException
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.HttpStatusCode
import org.springframework.http.MediaType
import org.springframework.http.ProblemDetail
import org.springframework.http.ResponseEntity
import org.springframework.http.converter.HttpMessageNotReadableException
import org.springframework.security.core.AuthenticationException
import org.springframework.web.ErrorResponse
import org.springframework.web.HttpMediaTypeNotAcceptableException
import org.springframework.web.HttpMediaTypeNotSupportedException
import org.springframework.web.HttpRequestMethodNotSupportedException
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

    /** Mit Ursache und fehlender Aktion, sonst wie die Antwort des Tors ([TokenGate]). */
    @ExceptionHandler(TokenForbiddenException::class)
    fun tokenForbidden(
        e: TokenForbiddenException,
        response: HttpServletResponse,
    ) = forbidToken(response, e.reason, e.action.key)

    /** Der Token endete während der Anfrage; dieselbe Antwort wie von [TokenAuthenticationFilter]. */
    @ExceptionHandler(TokenInvalidException::class)
    fun tokenInvalid(response: HttpServletResponse) = refuseToken(response)

    @ExceptionHandler(WorkItemException::class)
    fun workItem(e: WorkItemException): ResponseEntity<ProblemDetail> = problem(HttpStatusCode.valueOf(e.status), e.key)

    /**
     * `workflow.modelInvalid` nennt alle Verstöße auf einmal: `violations` mit Regel und dem Schlüssel des betroffenen Status oder
     * Übergangs (beide null, wenn die Regel die ganze Definition meint) und `conditions` mit Übergang und Art des Problems.
     */
    @ExceptionHandler(WorkflowException::class)
    fun workflow(e: WorkflowException): ResponseEntity<ProblemDetail> {
        val answer = problem(HttpStatusCode.valueOf(e.status), e.key)
        if (e.key == "workflow.modelInvalid") {
            answer.body!!.setProperty("violations", e.violations.map(::violation))
            answer.body!!.setProperty("conditions", e.conditions.map { ConditionBody(it.transition.value, it.problem.name.lowercase()) })
        }
        return answer
    }

    data class ViolationBody(
        val rule: String,
        val status: String?,
        val transition: String?,
    )

    data class ConditionBody(
        val transition: String,
        val problem: String,
    )

    /** Die Regeln über Übergänge heißen alle `TRANSITION_…`; jeder andere Schlüssel ist der eines Status. */
    private fun violation(v: RuleViolation): ViolationBody {
        val isTransition = v.rule.name.startsWith("TRANSITION_")
        return ViolationBody(v.rule.name.lowercase(), v.subject.takeUnless { isTransition }, v.subject.takeIf { isTransition })
    }

    /** `path` nennt die Stelle in der Anfrage, `problem` die Art des Fehlers; beide fehlen, wo es sie nicht gibt. */
    @ExceptionHandler(QueryException::class)
    fun query(e: QueryException): ResponseEntity<ProblemDetail> {
        val answer = problem(HttpStatusCode.valueOf(e.status), e.key)
        e.path?.let { answer.body!!.setProperty("path", it) }
        e.problem?.let { answer.body!!.setProperty("problem", it.key) }
        return answer
    }

    @ExceptionHandler(RequestException::class)
    fun request(e: RequestException): ResponseEntity<ProblemDetail> {
        val headers = HttpHeaders()
        e.retryAfterSeconds?.let { headers.set(HttpHeaders.RETRY_AFTER, "$it") }
        return problem(HttpStatusCode.valueOf(e.status), e.key, headers)
    }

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
        // Von Tomcat, etwa bei `?text=%zz`. Unbehandelt stünde der Wert samt Stapelspur im Protokoll.
        InvalidParameterException::class,
    )
    fun invalidRequest(
        @Suppress("UNUSED_PARAMETER") e: Exception,
    ): ResponseEntity<ProblemDetail> = problem(HttpStatus.BAD_REQUEST, Problems.REQUEST_INVALID)

    /** 405, 406 und 415: Status und Kopfzeilen (`Allow`, `Accept`) von Spring, sonst käme die Antwort ohne Körper. */
    @ExceptionHandler(
        HttpRequestMethodNotSupportedException::class,
        HttpMediaTypeNotAcceptableException::class,
        HttpMediaTypeNotSupportedException::class,
    )
    fun unsupported(e: Exception): ResponseEntity<ProblemDetail> {
        val response = e as ErrorResponse
        return problem(response.statusCode, Problems.REQUEST_INVALID, response.headers)
    }

    /** Der Inhaltstyp steht fest, damit ein Fehler auch dann einen Körper hat, wenn `Accept` kein JSON nennt. */
    private fun problem(
        status: HttpStatusCode,
        key: String,
        headers: HttpHeaders = HttpHeaders.EMPTY,
    ): ResponseEntity<ProblemDetail> {
        val detail = ProblemDetail.forStatus(status)
        detail.type = ABOUT_BLANK
        detail.setProperty("key", key)
        return ResponseEntity
            .status(status)
            .headers(headers)
            .contentType(MediaType.APPLICATION_PROBLEM_JSON)
            .body(detail)
    }

    private companion object {
        val ABOUT_BLANK: URI = URI.create("about:blank")
    }
}
