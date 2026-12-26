package org.protrack.web

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.TokenAccess
import org.springframework.core.io.ClassPathResource
import org.springframework.http.MediaType
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RestController

/**
 * Liefert die eingecheckte Beschreibung der Schnittstelle (Spec S1-7 4.7), angemeldeten Menschen und Tokens; ein Projekt braucht der Aufruf
 * nicht. Die Datei entsteht nur im Test, der sie prüft; der Bau legt sie zu den Ressourcen.
 */
@RestController
class OpenApiController {
    private val file by lazy { ClassPathResource("api/openapi.json").contentAsByteArray }

    @ApiDoc("Diese Beschreibung")
    @ApiErrors()
    @TokenAccess("view")
    @GetMapping("/api/v1/openapi.json", produces = [MediaType.APPLICATION_JSON_VALUE])
    fun document(): ByteArray = file
}
