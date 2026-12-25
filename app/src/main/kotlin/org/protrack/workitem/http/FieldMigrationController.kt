package org.protrack.workitem.http

import org.protrack.common.Actor
import org.protrack.common.http.JsonBody
import org.protrack.common.http.PlainId
import org.protrack.common.http.etag
import org.protrack.common.http.expectedRevision
import org.protrack.common.http.invalidRequest
import org.protrack.identity.CurrentAccount
import org.protrack.workitem.FieldMigrations
import org.protrack.workitem.FieldType
import org.protrack.workitem.MigrationReport
import org.protrack.workitem.MigrationRequest
import org.protrack.workitem.OnImpossible
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.JsonNode
import java.util.UUID

private const val ADMIN = "/admin/fields/{id}/migration"
private const val PROJECT = "/projects/{key}/fields/{id}/migration"
private val REQUEST_FIELDS = setOf("target", "createMissingOptions")

/**
 * Datentyp eines Felds wechseln (Spec S1-2b 7.5), global für Administratoren und im Projekt mit „Migration starten“; die Rechte
 * prüft [FieldMigrations]. Der Lauf verlangt `If-Match` mit der Revision des Felds und nennt die neue im `ETag`.
 */
@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class FieldMigrationController(
    private val migrations: FieldMigrations,
    private val scope: ProjectScope,
    private val currentAccount: CurrentAccount,
) {
    @PostMapping("$ADMIN/dry-run")
    fun dryRunGlobal(
        @PathVariable id: PlainId,
        @RequestBody node: JsonNode,
    ): MigrationReport = migrations.dryRun(actor(), null, id.value, request(JsonBody(node, REQUEST_FIELDS)))

    @PostMapping(ADMIN)
    fun runGlobal(
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody node: JsonNode,
    ): ResponseEntity<MigrationReport> = run(null, id, ifMatch, node)

    @PostMapping("$PROJECT/dry-run")
    fun dryRunInProject(
        @PathVariable key: String,
        @PathVariable id: PlainId,
        @RequestBody node: JsonNode,
    ): MigrationReport {
        val (projectId) = scope.readableTypes(key)
        return migrations.dryRun(actor(), projectId, id.value, request(JsonBody(node, REQUEST_FIELDS)))
    }

    @PostMapping(PROJECT)
    fun runInProject(
        @PathVariable key: String,
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody node: JsonNode,
    ): ResponseEntity<MigrationReport> = run(scope.readableTypes(key).first, id, ifMatch, node)

    private fun run(
        projectId: UUID?,
        id: PlainId,
        ifMatch: String?,
        node: JsonNode,
    ): ResponseEntity<MigrationReport> {
        val revision = expectedRevision(ifMatch)
        val body = JsonBody(node, REQUEST_FIELDS + setOf("onImpossible", "expectedImpossible", "expectedClearedDefaults"))
        val onImpossible = OnImpossible.entries.find { it.name.lowercase() == body.text("onImpossible") } ?: throw invalidRequest()
        val expected = body.optionalLong("expectedImpossible")?.takeIf { it >= 0 } ?: throw invalidRequest()
        val defaults = body.optionalInt("expectedClearedDefaults")?.takeIf { it >= 0 } ?: throw invalidRequest()
        val report = migrations.run(actor(), projectId, id.value, revision, request(body), onImpossible, expected, defaults)
        // Ein Lauf, der gelingt, erhöht die Revision immer um 1.
        return ResponseEntity.ok().eTag(etag(revision + 1)).body(report)
    }

    private fun request(body: JsonBody) =
        MigrationRequest(FieldType.fromKey(body.text("target")) ?: throw invalidRequest(), body.boolean("createMissingOptions"))

    private fun actor() = Actor.human(currentAccount.require().id)
}
