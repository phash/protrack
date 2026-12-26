package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.BeforeEach
import org.protrack.common.Actor
import org.protrack.project.PermissionAction
import org.protrack.project.PermissionAction.ADMINISTER
import org.protrack.project.PermissionAction.CREATE
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.VIEW
import org.protrack.project.ProjectAccess
import org.protrack.testsupport.PostgresTestBase
import org.protrack.testsupport.TestData
import org.springframework.beans.factory.annotation.Autowired
import java.util.UUID

/** Projekt mit den Stufen public, internal, secret (Rang 0 bis 2), Benutzern je Freigabe und verschachtelbaren Typen. */
abstract class WorkItemTreeTestBase : PostgresTestBase() {
    @Autowired protected lateinit var items: WorkItems

    @Autowired protected lateinit var access: ProjectAccess

    protected data class Entry(
        val field: String,
        val old: String?,
        val new: String?,
        val cause: String,
        val causeItem: UUID?,
    )

    protected lateinit var project: TestData.ProjectIds
    protected lateinit var schemeId: UUID
    protected lateinit var schemeLevels: List<UUID>
    protected lateinit var phase: UUID
    protected lateinit var epic: UUID
    protected lateinit var story: UUID
    protected lateinit var subtask: UUID

    /** Alle Rechte bis „secret“, auch „verwalten“. */
    protected lateinit var lead: Actor

    /** Alle Rechte bis „internal“, auch „verwalten“. */
    protected lateinit var deputy: Actor

    /** Ansehen, anlegen und bearbeiten bis „secret“, ohne „verwalten“. */
    protected lateinit var editor: Actor

    /** Ansehen, anlegen und bearbeiten bis „internal“, ohne „verwalten“. */
    protected lateinit var member: Actor

    /** Nur ansehen, bis „public“. */
    protected lateinit var guest: Actor

    @BeforeEach
    fun treeScenario() {
        val write = setOf(VIEW, CREATE, EDIT)
        val grants: Map<String, Pair<Set<PermissionAction>, Int>> =
            mapOf(
                "lead" to (write + ADMINISTER to 2),
                "deputy" to (write + ADMINISTER to 1),
                "editor" to (write to 2),
                "member" to (write to 1),
                "guest" to (setOf(VIEW) to 0),
            )
        val roles = grants.keys.associateWith { data.role(it) }
        val permissions = data.permissionScheme("std", grants.entries.associate { (key, grant) -> roles.getValue(key) to grant.first })
        val scheme =
            data.securityScheme(
                "std",
                listOf("public", "internal", "secret"),
                grants.entries.associate { (key, grant) -> roles.getValue(key) to grant.second },
            )
        schemeId = scheme.id
        schemeLevels = scheme.levelIds
        project = data.project("PT", permissions, scheme.id)
        val actors =
            roles.mapValues { (key, role) ->
                val user = data.user(key)
                val group = data.group("$key-g")
                data.groupMember(group, user)
                data.member(project.id, role, group)
                Actor.human(user)
            }
        lead = actors.getValue("lead")
        deputy = actors.getValue("deputy")
        editor = actors.getValue("editor")
        member = actors.getValue("member")
        guest = actors.getValue("guest")

        phase = data.type("phase", setOf("container"))
        allowParent(phase, phase)
        epic = data.type("epic", setOf("container"), parents = setOf(phase))
        story = data.type("story", parents = setOf(epic, phase))
        subtask = data.type("subtask", setOf("subitem"), parents = setOf(story))
    }

    private fun allowParent(
        type: UUID,
        parent: UUID,
    ) {
        jdbc
            .sql("INSERT INTO work_item_type_parent (type_id, parent_type_id) VALUES (:type, :parent)")
            .param("type", type)
            .param("parent", parent)
            .update()
    }

    protected val Actor.id: UUID get() = principalId!!

    /** Agent im Auftrag dieses Menschen mit eigenem Token für alles, was Tokens dürfen; das Projekt lässt Agenten lesen und schreiben. */
    protected fun Actor.agent(): Actor {
        data.agentLimit(project.id)
        return Actor.agent(id, data.token(id))
    }

    protected fun level(rank: Int) = project.securityLevelIds[rank]

    protected fun failure(block: () -> Unit) = catchThrowableOfType(WorkItemException::class.java) { block() }?.let { it.key to it.status }

    /** Legt ein Ticket an den Diensten vorbei an; ein Kind hat die Stufe seines Elternteils. */
    protected fun item(
        type: UUID,
        parent: WorkItem? = null,
        rank: Int = 0,
        owner: Actor? = null,
    ): WorkItem {
        val id = data.workItem(project.id, type, parent?.securityLevelId ?: level(rank), parent?.id)
        jdbc
            .sql("UPDATE work_item SET owner_id = CAST(:owner AS uuid), title = 'T' || number WHERE id = :id")
            .param("owner", owner?.id)
            .param("id", id)
            .update()
        return items.find(lead, project.id, numberOf(id))
    }

    private fun numberOf(id: UUID) =
        jdbc
            .sql("SELECT number FROM work_item WHERE id = :id")
            .param("id", id)
            .query(Long::class.java)
            .single()

    protected fun reload(item: WorkItem) = items.find(lead, project.id, item.number)

    protected fun setLevel(
        item: WorkItem,
        rank: Int,
        actor: Actor = lead,
        revision: Long = item.revision,
    ) = items.setSecurityLevel(actor, project.id, item.number, revision, schemeLevels[rank])

    protected fun move(
        item: WorkItem,
        parent: WorkItem?,
        actor: Actor = lead,
        revision: Long = item.revision,
    ) = items.move(actor, project.id, item.number, revision, parent?.number)

    protected fun history(item: WorkItem): List<Entry> =
        jdbc
            .sql(
                """
                SELECT field, old_value #>> '{}' AS old, new_value #>> '{}' AS new, cause_kind, cause_work_item_id
                  FROM activity WHERE work_item_id = :id ORDER BY created_at
                """.trimIndent(),
            ).param("id", item.id)
            .query { rs, _ ->
                Entry(
                    rs.getString("field"),
                    rs.getString("old"),
                    rs.getString("new"),
                    rs.getString("cause_kind"),
                    rs.getObject("cause_work_item_id", UUID::class.java),
                )
            }.list()

    protected fun historySize() = jdbc.sql("SELECT count(*) FROM activity").query(Long::class.java).single()

    private data class Row(
        val id: UUID,
        val number: Long,
        val parentId: UUID?,
        val path: String,
        val levelId: UUID,
        val ownerId: UUID?,
    )

    /** Regeln, die nach jeder Operation für alle Tickets des Projekts gelten (Spec 7.4). */
    protected fun assertTreeValid() {
        val rows =
            jdbc
                .sql("SELECT id, number, parent_id, path::text AS path, security_level_id, owner_id FROM work_item WHERE project_id = :id")
                .param("id", project.id)
                .query { rs, _ ->
                    Row(
                        rs.getObject("id", UUID::class.java),
                        rs.getLong("number"),
                        rs.getObject("parent_id", UUID::class.java),
                        rs.getString("path"),
                        rs.getObject("security_level_id", UUID::class.java),
                        rs.getObject("owner_id", UUID::class.java),
                    )
                }.list()
        val byId = rows.associateBy { it.id }
        val viewable =
            rows.mapNotNull { it.ownerId }.distinct().associateWith { access.levelsVisibleTo(it, project.id) }
        rows.forEach { row ->
            val chain = generateSequence(row) { it.parentId?.let(byId::getValue) }.take(rows.size + 1).toList()
            assertThat(chain.size).`as`("Kreis über ${row.number}").isLessThanOrEqualTo(rows.size)
            assertThat(row.path).`as`("Pfad von ${row.number}").isEqualTo(chain.reversed().joinToString(".") { "${it.number}" })
            row.parentId?.let {
                assertThat(row.levelId).`as`("Stufe von ${row.number}").isEqualTo(byId.getValue(it).levelId)
            }
            row.ownerId?.let { assertThat(viewable.getValue(it)).`as`("Verantwortlicher von ${row.number}").contains(row.levelId) }
        }
    }
}
