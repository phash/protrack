package org.protrack.workflow

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

/** Vorlagen nach Spec S1-3, 7.6. */
class WorkflowTemplatesTest {
    @Test fun `there are four templates with fixed keys`() {
        assertThat(WorkflowTemplates.all.map { it.key to it.name })
            .containsExactly("simple" to "Einfach", "software" to "Software", "bug" to "Bug", "approval" to "Freigabe")
    }

    @Test fun `every template satisfies all rules and starts in its first status`() {
        assertThat(WorkflowTemplates.all).isNotEmpty()
        for (t in WorkflowTemplates.all) {
            val model = t.toModel(UUID.randomUUID(), UUID.randomUUID()) { UUID.randomUUID() }
            assertThat(WorkflowRules.check(model)).describedAs(t.key).isEmpty()
            assertThat(t.initial).isEqualTo(t.statuses.first().key)
            assertThat(model.version).isEqualTo(1)
            assertThat(t.transitions).allMatch { it.condition == null && it.timerAfter == null }
        }
    }

    @Test fun `toModel takes ids from the caller`() {
        val definition = UUID.randomUUID()
        val version = UUID.randomUUID()
        val template = template("simple")
        val ids = template.statuses.associate { it.key to UUID.randomUUID() }

        val model = template.toModel(definition, version, ids::getValue)

        assertThat(model.definitionId).isEqualTo(definition)
        assertThat(model.definitionVersionId).isEqualTo(version)
        assertThat(model.statuses.associate { it.key to it.id }).isEqualTo(ids)
    }

    @Test fun `simple`() {
        assertThat(statuses("simple")).containsExactly("Offen", "In Arbeit", "Erledigt (E)")
        assertThat(ways("simple")).containsExactlyInAnyOrder("Offen > In Arbeit", "In Arbeit > Erledigt", "In Arbeit > Offen")
    }

    @Test fun `software`() {
        assertThat(statuses("software")).containsExactly("Offen", "In Arbeit", "Review", "Erledigt (E)", "Verworfen (E)")
        assertThat(ways("software")).containsExactlyInAnyOrder(
            "Offen > In Arbeit",
            "In Arbeit > Review",
            "Review > Erledigt",
            "In Arbeit > Offen",
            "Review > In Arbeit",
            "Offen > Verworfen",
            "In Arbeit > Verworfen",
            "Review > Verworfen",
        )
    }

    @Test fun `bug`() {
        assertThat(statuses("bug")).containsExactly("Neu", "Bestätigt", "In Arbeit", "Review", "Behoben (E)", "Abgelehnt (E)")
        assertThat(ways("bug")).containsExactlyInAnyOrder(
            "Neu > Bestätigt",
            "Bestätigt > In Arbeit",
            "In Arbeit > Review",
            "Review > Behoben",
            "In Arbeit > Bestätigt",
            "Review > In Arbeit",
            "Neu > Abgelehnt",
            "Bestätigt > Abgelehnt",
            "In Arbeit > Abgelehnt",
            "Review > Abgelehnt",
        )
    }

    @Test fun `approval`() {
        assertThat(statuses("approval")).containsExactly("Entwurf", "In Prüfung", "Freigegeben (E)", "Abgelehnt (E)")
        assertThat(ways("approval")).containsExactlyInAnyOrder(
            "Entwurf > In Prüfung",
            "In Prüfung > Freigegeben",
            "In Prüfung > Entwurf",
            "In Prüfung > Abgelehnt",
        )
    }

    private fun template(key: String) = WorkflowTemplates.all.single { it.key == key }

    private fun statuses(key: String) = template(key).statuses.map { if (it.isEnd) "${it.name} (E)" else it.name }

    private fun ways(key: String): List<String> {
        val names = template(key).statuses.associate { it.key to it.name }
        return template(key).transitions.map { "${names[it.from]} > ${names[it.to]}" }
    }
}
