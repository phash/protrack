package org.protrack.identity.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.identity.LinkInfo
import org.protrack.identity.PasswordLinks
import org.springframework.http.HttpStatus
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.ResponseStatus
import org.springframework.web.bind.annotation.RestController

data class RedeemRequest(
    val password: String,
)

/** Einladungs- und Rücksetzlinks ohne Anmeldung prüfen und einlösen. */
@RestController
@RequestMapping("/api/v1/password-links/{token}")
class PasswordLinkController(
    private val links: PasswordLinks,
) {
    @ApiDoc("Einladungs- oder Rücksetzlink prüfen")
    @ApiErrors("link.invalid")
    @GetMapping
    fun inspect(
        @PathVariable token: String,
    ): LinkInfo = links.inspect(token)

    @ApiDoc("Link einlösen und das Passwort setzen", description = "Beendet alle Sitzungen des Kontos und widerruft seine Tokens.")
    @ApiErrors("link.invalid", "password.tooShort", "password.tooLong")
    @PostMapping
    @ResponseStatus(HttpStatus.NO_CONTENT)
    fun redeem(
        @PathVariable token: String,
        @RequestBody body: RedeemRequest,
    ) {
        links.redeem(token, body.password)
    }
}
