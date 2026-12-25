package org.protrack.project

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowableOfType
import org.junit.jupiter.api.Test
import org.protrack.identity.Group
import org.protrack.identity.Groups
import org.protrack.identity.IdentityException
import org.protrack.project.PermissionAction.ADMINISTER
import org.protrack.project.PermissionAction.APPROVE
import org.protrack.project.PermissionAction.EDIT
import org.protrack.project.PermissionAction.VIEW
import org.protrack.project.internal.JdbcProjects
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class ProjectsIT : PostgresTestBase() {
    @Autowired lateinit var projects: Projects

    @Autowired lateinit var permissionSchemes: PermissionSchemes

    @Autowired lateinit var groups: Groups

    @Autowired lateinit var transactionManager: PlatformTransactionManager

    private fun failure(block: () -> Unit) = catchThrowableOfType(ProjectException::class.java) { block() }

    private fun keyAndStatus(block: () -> Unit) = failure(block).let { it.key to it.status }

    /** Rechteschema mit Rolle `lead` (alle Aktionen) und `dev` (ansehen, bearbeiten), Sichtbarkeitsschema mit drei Stufen. */
    private inner class Setup {
        val lead = data.role("lead")
        val dev = data.role("dev")
        val permissionScheme = data.permissionScheme("std", mapOf(lead to PermissionAction.entries.toSet(), dev to setOf(VIEW, EDIT)))
        val securityScheme = data.securityScheme("std", listOf("public", "internal", "secret"))
        val group = data.group("team")

        fun newProject(
            key: String = "PT",
            timeZone: String = "Europe/Berlin",
            lead: Membership? = null,
        ) = NewProject(key, "Projekt $key", timeZone, permissionScheme, securityScheme.id, lead)
    }

    /** Schlüssel und Rang der Projektstufen über die View, die Trigger und Rechteprüfung lesen. */
    private fun projectLevels(projectId: UUID) =
        jdbc
            .sql("SELECT key, rank FROM v_project_security_level_v1 WHERE project_id = :p ORDER BY rank")
            .param("p", projectId)
            .query { rs, _ -> rs.getString("key") to rs.getInt("rank") }
            .list()

    @Test
    fun `create, find and list`() {
        val s = Setup()
        val p = projects.create(s.newProject("PT"))
        assertThat(p.key).isEqualTo("PT")
        assertThat(p.name).isEqualTo("Projekt PT")
        assertThat(p.timeZone).isEqualTo("Europe/Berlin")
        assertThat(p.permissionSchemeId).isEqualTo(s.permissionScheme)
        assertThat(p.securitySchemeId).isEqualTo(s.securityScheme.id)
        val long = projects.create(s.newProject("ABCDEFGHIJ"))
        assertThat(projects.findByKey("PT")).isEqualTo(p)
        assertThat(projects.findByKey("XX")).isNull()
        assertThat(projects.find(p.id)).isEqualTo(p)
        assertThat(keyAndStatus { projects.find(UUID.randomUUID()) }).isEqualTo("project.notFound" to 404)
        assertThat(projects.list()).containsExactly(long, p)
    }

    @Test
    fun `key and time zone rules`() {
        val s = Setup()
        listOf("P", "1AB", "pt", "ABCDEFGHIJK", "P-T").forEach { key ->
            assertThat(keyAndStatus { projects.create(s.newProject(key)) }).`as`(key).isEqualTo("project.keyInvalid" to 400)
        }
        projects.create(s.newProject("PT"))
        assertThat(keyAndStatus { projects.create(s.newProject("PT")) }).isEqualTo("project.keyTaken" to 409)
        // Nur IANA-Kennungen (Spec 7.3); `ZoneId.of` nähme auch feste Versätze und Präfixformen an.
        listOf("Mars/Base", "+01:00", "Z", "UTC+1").forEach { zone ->
            assertThat(keyAndStatus { projects.create(s.newProject("QQ", timeZone = zone)) })
                .`as`(zone)
                .isEqualTo("project.timeZoneInvalid" to 400)
        }
        assertThat(projects.list().map { it.key }).containsExactly("PT")
    }

    @Test
    fun `create makes one project level per scheme level and rank 0 the default`() {
        val s = Setup()
        val p = projects.create(s.newProject())
        assertThat(projectLevels(p.id)).containsExactly("public" to 0, "internal" to 1, "secret" to 2)
        assertThat(p.defaultLevelId).isEqualTo(s.securityScheme.levelIds[0])
    }

    @Test
    fun `create with unknown schemes is 404`() {
        val s = Setup()
        val unknownPermission = s.newProject().copy(permissionSchemeId = UUID.randomUUID())
        val unknownSecurity = s.newProject().copy(securitySchemeId = UUID.randomUUID())
        assertThat(keyAndStatus { projects.create(unknownPermission) }).isEqualTo("scheme.notFound" to 404)
        assertThat(keyAndStatus { projects.create(unknownSecurity) }).isEqualTo("scheme.notFound" to 404)
    }

    @Test
    fun `lead needs a role with administer and an existing group`() {
        val s = Setup()
        assertThat(keyAndStatus { projects.create(s.newProject(lead = Membership(s.dev, s.group))) })
            .isEqualTo("project.leadRoleNotAdmin" to 400)
        val noGroup =
            catchThrowableOfType(IdentityException::class.java) {
                projects.create(s.newProject(lead = Membership(s.lead, UUID.randomUUID())))
            }
        assertThat(noGroup.key to noGroup.status).isEqualTo("group.notFound" to 404)
        assertThat(projects.list()).isEmpty()
        val p = projects.create(s.newProject(lead = Membership(s.lead, s.group)))
        assertThat(projects.members(p.id)).containsExactly(Membership(s.lead, s.group))
        assertThat(projects.create(s.newProject("QQ")).let { projects.members(it.id) }).isEmpty()
    }

    @Test
    fun `update changes name and time zone`() {
        val s = Setup()
        val p = projects.create(s.newProject())
        val updated = projects.update(p.id, "Neu", "America/New_York")
        assertThat(updated).isEqualTo(p.copy(name = "Neu", timeZone = "America/New_York"))
        assertThat(keyAndStatus { projects.update(p.id, "x", "Mars/Base") }).isEqualTo("project.timeZoneInvalid" to 400)
        assertThat(keyAndStatus { projects.update(p.id, "x", "+01:00") }).isEqualTo("project.timeZoneInvalid" to 400)
        assertThat(keyAndStatus { projects.update(UUID.randomUUID(), "x", "UTC") }).isEqualTo("project.notFound" to 404)
    }

    @Test
    fun `assignSecurityScheme replaces the project levels`() {
        val s = Setup()
        val p = projects.create(s.newProject())
        val other = data.securityScheme("other", listOf("open", "closed"))
        val switched = projects.assignSecurityScheme(p.id, other.id, other.levelIds[1])
        assertThat(switched.securitySchemeId).isEqualTo(other.id)
        assertThat(switched.defaultLevelId).isEqualTo(other.levelIds[1])
        assertThat(projectLevels(p.id)).containsExactly("open" to 0, "closed" to 1)
        assertThat(projects.findByKey("PT")).isEqualTo(switched)
    }

    @Test
    fun `assignSecurityScheme errors`() {
        val s = Setup()
        val p = projects.create(s.newProject())
        val other = data.securityScheme("other", listOf("open"))
        assertThat(keyAndStatus { projects.assignSecurityScheme(p.id, other.id, s.securityScheme.levelIds[0]) })
            .isEqualTo("project.levelNotInScheme" to 400)
        assertThat(keyAndStatus { projects.assignSecurityScheme(p.id, UUID.randomUUID(), other.levelIds[0]) })
            .isEqualTo("scheme.notFound" to 404)
        assertThat(keyAndStatus { projects.assignSecurityScheme(UUID.randomUUID(), other.id, other.levelIds[0]) })
            .isEqualTo("project.notFound" to 404)
        val level =
            jdbc
                .sql("SELECT id FROM security_level WHERE project_id = :p AND scheme_level_id = :l")
                .param("p", p.id)
                .param("l", s.securityScheme.levelIds[0])
                .query(UUID::class.java)
                .single()
        data.workItem(p.id, data.type("task"), level)
        assertThat(keyAndStatus { projects.assignSecurityScheme(p.id, other.id, other.levelIds[0]) })
            .isEqualTo("project.hasWorkItems" to 409)
        assertThat(projects.findByKey("PT")).isEqualTo(p)
        assertThat(projectLevels(p.id)).containsExactly("public" to 0, "internal" to 1, "secret" to 2)
    }

    @Test
    fun `setDefaultLevel accepts only levels of the project scheme`() {
        val s = Setup()
        val p = projects.create(s.newProject())
        assertThat(projects.setDefaultLevel(p.id, s.securityScheme.levelIds[2]).defaultLevelId).isEqualTo(s.securityScheme.levelIds[2])
        val other = data.securityScheme("other", listOf("open"))
        assertThat(keyAndStatus { projects.setDefaultLevel(p.id, other.levelIds[0]) }).isEqualTo("project.levelNotInScheme" to 400)
        assertThat(keyAndStatus { projects.setDefaultLevel(UUID.randomUUID(), other.levelIds[0]) }).isEqualTo("project.notFound" to 404)
        assertThat(projects.findByKey("PT")!!.defaultLevelId).isEqualTo(s.securityScheme.levelIds[2])
    }

    @Test
    fun `members are added idempotently and removed`() {
        val s = Setup()
        val p = projects.create(s.newProject())
        val other = data.group("other")
        projects.addMember(p.id, Membership(s.dev, s.group))
        projects.addMember(p.id, Membership(s.dev, s.group))
        projects.addMember(p.id, Membership(s.lead, other))
        assertThat(projects.members(p.id)).containsExactlyInAnyOrder(Membership(s.dev, s.group), Membership(s.lead, other))
        projects.removeMember(p.id, Membership(s.dev, s.group))
        projects.removeMember(p.id, Membership(s.dev, s.group))
        assertThat(projects.members(p.id)).containsExactly(Membership(s.lead, other))
    }

    @Test
    fun `member errors`() {
        val s = Setup()
        val p = projects.create(s.newProject())
        val outsider = data.role("outsider")
        assertThat(keyAndStatus { projects.addMember(p.id, Membership(outsider, s.group)) }).isEqualTo("member.roleNotInScheme" to 400)
        assertThat(keyAndStatus { projects.addMember(p.id, Membership(UUID.randomUUID(), s.group)) })
            .isEqualTo("member.roleNotInScheme" to 400)
        val noGroup = catchThrowableOfType(IdentityException::class.java) { projects.addMember(p.id, Membership(s.dev, UUID.randomUUID())) }
        assertThat(noGroup.key).isEqualTo("group.notFound")
        assertThat(keyAndStatus { projects.addMember(UUID.randomUUID(), Membership(s.dev, s.group)) }).isEqualTo("project.notFound" to 404)
        assertThat(keyAndStatus { projects.members(UUID.randomUUID()) }).isEqualTo("project.notFound" to 404)
        assertThat(projects.members(p.id)).isEmpty()
    }

    @Test
    fun `group deleted between check and insert is group not found`() {
        val s = Setup()
        val p = projects.create(s.newProject())
        val vanished = UUID.randomUUID()
        // identity meldet die Gruppe noch, die Zeile fehlt aber schon: wie ein gleichzeitiges Löschen.
        val staleGroups =
            object : Groups by groups {
                override fun list() = groups.list() + Group(vanished, "gone", "gone", emptyList())
            }
        val stale = JdbcProjects(jdbc, staleGroups)
        assertThat(keyAndStatus { stale.addMember(p.id, Membership(s.dev, vanished)) }).isEqualTo("group.notFound" to 404)
        assertThat(keyAndStatus { stale.create(s.newProject("QQ", lead = Membership(s.lead, vanished))) })
            .isEqualTo("group.notFound" to 404)
    }

    /**
     * Rennen zwischen `Groups.delete` und `Projects.addMember`: Die Mitgliedschaft ist eingefügt, aber noch nicht bestätigt,
     * während die Gruppe gelöscht wird. Das Löschen wartet auf die Gruppenzeile und entfernt danach auch die neue
     * Mitgliedschaft, statt am Fremdschlüssel zu scheitern.
     */
    @Test
    fun `group delete waits for a concurrent addMember and removes its membership`() {
        val s = Setup()
        val p = projects.create(s.newProject())
        val inserted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(2)
        try {
            val adding =
                pool.submit {
                    TransactionTemplate(transactionManager).executeWithoutResult {
                        projects.addMember(p.id, Membership(s.dev, s.group))
                        inserted.countDown()
                        release.await(WAIT_SECONDS, TimeUnit.SECONDS)
                    }
                }
            assertThat(inserted.await(WAIT_SECONDS, TimeUnit.SECONDS)).isTrue()
            val deleting = pool.submit { groups.delete(s.group) }
            awaitLockOnGroupRow()
            release.countDown()
            adding.get(WAIT_SECONDS, TimeUnit.SECONDS)
            deleting.get(WAIT_SECONDS, TimeUnit.SECONDS)
        } finally {
            release.countDown()
            pool.shutdownNow()
        }
        assertThat(projects.members(p.id)).isEmpty()
        assertThat(groups.list().map { it.id }).doesNotContain(s.group)
    }

    /** Wartet, bis eine andere Verbindung auf eine Sperre an `user_group` wartet. */
    private fun awaitLockOnGroupRow() {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(WAIT_SECONDS)
        while (
            jdbc
                .sql("SELECT count(*) FROM pg_stat_activity WHERE wait_event_type = 'Lock' AND query ILIKE '%user_group%'")
                .query(Long::class.java)
                .single() == 0L
        ) {
            check(System.nanoTime() < deadline) { "Das Löschen der Gruppe wartet nicht auf die Gruppenzeile." }
            Thread.sleep(20)
        }
    }

    @Test
    fun `assignPermissionScheme switches the scheme`() {
        val s = Setup()
        val p = projects.create(s.newProject())
        val other = data.permissionScheme("other", emptyMap())
        assertThat(projects.assignPermissionScheme(p.id, other).permissionSchemeId).isEqualTo(other)
        assertThat(keyAndStatus { projects.assignPermissionScheme(p.id, UUID.randomUUID()) }).isEqualTo("scheme.notFound" to 404)
        assertThat(keyAndStatus { projects.assignPermissionScheme(UUID.randomUUID(), other) }).isEqualTo("project.notFound" to 404)
    }

    @Test
    fun `agent limit is copied at creation and not changed by scheme default`() {
        val s = Setup()
        permissionSchemes.update(s.permissionScheme, "std", AgentLimitMode.READ)
        val p = projects.create(s.newProject())
        assertThat(projects.agentLimit(p.id)).isEqualTo(AgentLimit(AgentLimitMode.READ, null))
        permissionSchemes.update(s.permissionScheme, "std", AgentLimitMode.READ_WRITE)
        val other = permissionSchemes.create("other", "Andere")
        permissionSchemes.update(other.id, "Andere", AgentLimitMode.READ_WRITE)
        projects.assignPermissionScheme(p.id, other.id)
        assertThat(projects.agentLimit(p.id)).isEqualTo(AgentLimit(AgentLimitMode.READ, null))
    }

    @Test
    fun `agent limit rejects blocked actions`() {
        val s = Setup()
        val p = projects.create(s.newProject())
        assertThat(projects.agentLimit(p.id)).isEqualTo(AgentLimit(AgentLimitMode.OFF, null))
        assertThat(keyAndStatus { projects.setAgentLimit(p.id, AgentLimit(AgentLimitMode.READ_WRITE, setOf(APPROVE))) })
            .isEqualTo("agentLimit.actionBlocked" to 400)
        assertThat(keyAndStatus { projects.setAgentLimit(p.id, AgentLimit(AgentLimitMode.READ_WRITE, setOf(VIEW, ADMINISTER))) })
            .isEqualTo("agentLimit.actionBlocked" to 400)
        assertThat(keyAndStatus { projects.setAgentLimit(p.id, AgentLimit(AgentLimitMode.READ, setOf(VIEW))) })
            .isEqualTo("agentLimit.actionsOnlyReadWrite" to 400)
        assertThat(keyAndStatus { projects.setAgentLimit(p.id, AgentLimit(AgentLimitMode.READ_WRITE, emptySet())) })
            .isEqualTo("agentLimit.actionsEmpty" to 400)
        assertThat(projects.agentLimit(p.id)).isEqualTo(AgentLimit(AgentLimitMode.OFF, null))
        val limited = AgentLimit(AgentLimitMode.READ_WRITE, setOf(VIEW, EDIT))
        assertThat(projects.setAgentLimit(p.id, limited)).isEqualTo(limited)
        assertThat(projects.agentLimit(p.id)).isEqualTo(limited)
        val readOnly = AgentLimit(AgentLimitMode.READ, null)
        assertThat(projects.setAgentLimit(p.id, AgentLimit(AgentLimitMode.READ, emptySet()))).isEqualTo(readOnly)
        val all = AgentLimit(AgentLimitMode.READ_WRITE, null)
        assertThat(projects.setAgentLimit(p.id, all)).isEqualTo(all)
        assertThat(keyAndStatus { projects.agentLimit(UUID.randomUUID()) }).isEqualTo("project.notFound" to 404)
        assertThat(keyAndStatus { projects.setAgentLimit(UUID.randomUUID(), limited) }).isEqualTo("project.notFound" to 404)
    }

    private companion object {
        const val WAIT_SECONDS = 30L
    }
}
