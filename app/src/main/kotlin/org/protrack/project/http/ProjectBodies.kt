package org.protrack.project.http

import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyType

/** Eigenes Schema: Nach einem Schreibfehler in [lead] entstünde ein Projekt ohne Leitung. */
object NewProjectBody : BodySchema("NewProject") {
    val key = required("key", BodyType.TEXT)
    val name = required("name", BodyType.TEXT)
    val timeZone = required("timeZone", BodyType.TEXT)
    val permissionSchemeId = required("permissionSchemeId", BodyType.ID)
    val securitySchemeId = required("securitySchemeId", BodyType.ID)
    val lead =
        optional("lead", BodyType.objectOf(ProjectLeadBody), "Erstes Mitglied; seine Rolle muss im Rechteschema „verwalten“ haben.")
}

object ProjectLeadBody : BodySchema("ProjectLead") {
    val roleId = required("roleId", BodyType.ID)
    val groupId = required("groupId", BodyType.ID)
}

/** Eigenes Schema: Beide Felder dürfen fehlen, ein Schreibfehler bliebe sonst unbemerkt. Der Schlüssel eines Projekts ändert sich nie. */
object ProjectChangeBody : BodySchema("ProjectChange") {
    val name = optional("name", BodyType.TEXT)
    val timeZone = optional("timeZone", BodyType.TEXT)
}

/** [levelId] muss dastehen: `null` löscht die Freigabe, und ein Schreibfehler soll das nicht tun. */
object ClearanceBody : BodySchema("ClearanceChange") {
    val levelId = nullable("levelId", BodyType.ID, "`null` löscht die Freigabe.")
}
