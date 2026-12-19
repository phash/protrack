package org.protrack.identity

import java.util.UUID

/**
 * Ereignis: die Gruppe [groupId] wird gleich gelöscht. [Groups.delete] veröffentlicht es synchron in seiner Transaktion,
 * bevor es die Gruppe löscht; Zuhörer entfernen darin ihre Verweise auf die Gruppe (z. B. Projektmitgliedschaften,
 * Spec S1-1b 7.3). Scheitert ein Zuhörer oder das Löschen, rollt alles gemeinsam zurück.
 */
data class GroupDeleting(
    val groupId: UUID,
)
