package org.protrack.workitem

import java.util.UUID

/**
 * Ereignis: der Typ [typeId] wird gleich gelöscht. [WorkItemTypes.delete] veröffentlicht es synchron in seiner Transaktion, nach
 * allen Prüfungen und unter der Sperre des Typs; Zuhörer entfernen darin ihre Verweise. Scheitert ein Zuhörer oder das Löschen,
 * rollt alles gemeinsam zurück.
 */
data class WorkItemTypeDeleting(
    val typeId: UUID,
)
