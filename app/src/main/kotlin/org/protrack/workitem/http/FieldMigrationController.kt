package org.protrack.workitem.http

import org.protrack.common.http.ApiDoc
import org.protrack.common.http.ApiErrors
import org.protrack.common.http.PlainId
import org.protrack.common.http.UnreadBody
import org.protrack.common.http.etag
import org.protrack.common.http.expectedRevision
import org.protrack.project.CurrentActor
import org.protrack.workitem.FieldMigrations
import org.protrack.workitem.MigrationReport
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController
import java.util.UUID

private const val ADMIN = "/admin/fields/{id}/migration"
private const val PROJECT = "/projects/{key}/fields/{id}/migration"

/**
 * Datentyp eines Felds wechseln (Spec S1-2b 7.5), global für Administratoren und im Projekt mit „Migration starten“; die Rechte
 * prüft [FieldMigrations]. Der Lauf verlangt `If-Match` mit der Revision des Felds und nennt die neue im `ETag`.
 */
@RestController
@RequestMapping("/api/v1", produces = [MediaType.APPLICATION_JSON_VALUE])
class FieldMigrationController(
    private val migrations: FieldMigrations,
    private val scope: ProjectScope,
    private val currentActor: CurrentActor,
) {
    @ApiDoc("Wechsel des Datentyps proben, globales Feld")
    @ApiErrors("field.notFound", "fieldMigration.notAllowed", "fieldMigration.tooLarge", "fieldMigration.tooManyOptions")
    @PostMapping("$ADMIN/dry-run")
    fun dryRunGlobal(
        @PathVariable id: PlainId,
        @RequestBody body: UnreadBody<MigrationDryRunBody>,
    ): MigrationReport = dryRun(null, id, body)

    @ApiDoc("Datentyp wechseln, globales Feld", etag = true)
    @ApiErrors(
        "field.notFound",
        "fieldMigration.notAllowed",
        "fieldMigration.tooLarge",
        "fieldMigration.tooManyOptions",
        "field.revisionConflict",
        "fieldMigration.reportOutdated",
        "fieldMigration.impossibleValues",
        "fieldMigration.tooSlow",
    )
    @PostMapping(ADMIN)
    fun runGlobal(
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody body: UnreadBody<MigrationRunBody>,
    ): ResponseEntity<MigrationReport> = run(null, id, ifMatch, body)

    @ApiDoc("Wechsel des Datentyps proben, Projektfeld")
    @ApiErrors("auth.forbidden", "field.notFound", "fieldMigration.notAllowed", "fieldMigration.tooLarge", "fieldMigration.tooManyOptions")
    @PostMapping("$PROJECT/dry-run")
    fun dryRunInProject(
        @PathVariable key: String,
        @PathVariable id: PlainId,
        @RequestBody body: UnreadBody<MigrationDryRunBody>,
    ): MigrationReport = dryRun(scope.readableTypes(key).first, id, body)

    private fun dryRun(
        projectId: UUID?,
        id: PlainId,
        body: UnreadBody<MigrationDryRunBody>,
    ): MigrationReport {
        val actor = currentActor.require()
        return migrations.dryRun(actor, projectId, id.value, MigrationDryRunBody.request(body.read(MigrationDryRunBody)))
    }

    @ApiDoc("Datentyp wechseln, Projektfeld", etag = true)
    @ApiErrors(
        "auth.forbidden",
        "field.notFound",
        "fieldMigration.notAllowed",
        "fieldMigration.tooLarge",
        "fieldMigration.tooManyOptions",
        "field.revisionConflict",
        "fieldMigration.reportOutdated",
        "fieldMigration.impossibleValues",
        "fieldMigration.tooSlow",
    )
    @PostMapping(PROJECT)
    fun runInProject(
        @PathVariable key: String,
        @PathVariable id: PlainId,
        @RequestHeader("If-Match", required = false) ifMatch: String?,
        @RequestBody body: UnreadBody<MigrationRunBody>,
    ): ResponseEntity<MigrationReport> = run(scope.readableTypes(key).first, id, ifMatch, body)

    private fun run(
        projectId: UUID?,
        id: PlainId,
        ifMatch: String?,
        unread: UnreadBody<MigrationRunBody>,
    ): ResponseEntity<MigrationReport> {
        val revision = expectedRevision(ifMatch)
        val body = unread.read(MigrationRunBody)
        val report =
            migrations.run(
                currentActor.require(),
                projectId,
                id.value,
                revision,
                MigrationRunBody.request(body),
                body[MigrationRunBody.onImpossible],
                body[MigrationRunBody.expectedImpossible],
                body[MigrationRunBody.expectedClearedDefaults],
            )
        // Ein Lauf, der gelingt, erhöht die Revision immer um 1.
        return ResponseEntity.ok().eTag(etag(revision + 1)).body(report)
    }
}
