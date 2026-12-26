package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Umhängen und ein Wechsel der Stufe leeren einen Verantwortlichen, der das Ticket danach nicht mehr sieht. Ändern sich dagegen nur Rechte,
 * bleibt er eingetragen (Konzept 9, Spec S1-7 4.6): Am Ticket selbst hat niemand etwas geändert.
 */
class OwnerWithoutSightIT : WorkItemTreeTestBase() {
    @Test
    fun `an owner stays when changed rights take the sight away, and the ticket stays usable`() {
        val changes =
            mapOf(
                "membership" to "DELETE FROM project_member WHERE group_id = (SELECT id FROM user_group WHERE key = 'member-g')",
                "group" to "DELETE FROM group_member WHERE user_id = '${editor.id}'",
                "right" to "DELETE FROM permission_scheme_grant WHERE role_id = (SELECT id FROM role WHERE key = 'guest')",
                "clearance" to "DELETE FROM security_scheme_clearance WHERE role_id = (SELECT id FROM role WHERE key = 'deputy')",
                "account" to "UPDATE app_user SET status = 'locked' WHERE id = '${editor.id}'",
            )
        val owners = listOf(member, editor, guest, deputy, editor)
        val tickets = owners.mapIndexed { i, owner -> item(epic, rank = if (i == 3) 1 else 0, owner = owner) }

        for ((name, sql) in changes) assertThat(jdbc.sql(sql).update()).`as`(name).isPositive()

        for ((i, name) in changes.keys.withIndex()) {
            val ticket = tickets[i]
            assertThat(reload(ticket)).`as`(name).isEqualTo(ticket)
            if (name != "account") assertThat(ticket.securityLevelId).`as`(name).isNotIn(access.levelsVisibleTo(owners[i].id, project.id))
            // Auch wer die Maske samt Verantwortlichem zurückschickt, scheitert nicht an ihm.
            val change = WorkItemChange(title = Change.Set("neu"), ownerId = Change.Set(ticket.ownerId))
            val changed = items.update(lead, project.id, ticket.number, ticket.revision, change)
            assertThat(changed).`as`(name).isEqualTo(ticket.copy(title = "neu", revision = 2))
            assertThat(items.children(lead, project.id, ticket.number, null, 10)).isEmpty()
        }
        assertThat(items.roots(lead, project.id, null, 10).map { it.ownerId }).isEqualTo(owners.map { it.id })
    }
}
