package org.protrack.perf.data

import org.postgresql.PGConnection
import java.sql.Connection
import java.time.Duration
import java.time.Instant
import java.util.SplittableRandom
import java.util.UUID
import javax.sql.DataSource

/**
 * Fills the ProTrack tables deterministically per COPY (plan, task 12). All random draws come in a fixed order from one
 * SplittableRandom(profile.seed); the work items are a replayable sequence and are never held as a list in memory.
 */
class CopyDataGenerator(
    private val openWorkflow: OpenWorkflowWriter = CopyOpenWorkflowWriter,
) : DataGenerator {
    override fun generate(
        profile: DatasetProfile,
        dataSource: DataSource,
    ) {
        val layout = DatasetLayout(profile)
        val network = ArrayList<Pair<UUID, Int>>(profile.hotProjectNetworkTasks)
        lateinit var master: MasterData
        lateinit var afterItems: Pass
        dataSource.connection.use { c ->
            c.autoCommit = true
            val filled =
                c.createStatement().use { s ->
                    s.executeQuery("SELECT EXISTS (SELECT 1 FROM work_item)").use {
                        it.next() &&
                            it.getBoolean(1)
                    }
                }
            check(!filled) { "database is not empty" }
            master = MasterData(profile, layout, seededTypeIds(c))
            master.write(c)
            afterItems = Pass(profile, layout, master)
            PgCopy.copy(
                c,
                "work_item",
                listOf(
                    "id",
                    "project_id",
                    "number",
                    "type_id",
                    "title",
                    "custom",
                    "parent_id",
                    "path",
                    "owner_id",
                    "reporter_id",
                    "priority",
                    "security_level_id",
                ),
                afterItems.items().map { item ->
                    if (item.startAt != null) network += item.id to item.number
                    val p = item.projectIndex
                    listOf(
                        item.id,
                        master.projectIds[p],
                        item.number,
                        master.typeIds.getValue(item.typeKey),
                        "Item ${master.projectKey(p)}-${item.number}",
                        "{\"k\": ${item.number % 10}}",
                        item.parentId,
                        item.path,
                        master.userIds[item.ownerIndex],
                        master.userIds[item.reporterIndex],
                        item.priority,
                        master.securityLevelIds[p][item.securityRank],
                    )
                },
            )
            PgCopy.copy(
                c,
                "work_item_workflow",
                listOf("work_item_id", "project_id", "status_id", "definition_version_id"),
                Pass(profile, layout, master).items().filterNot { it.open }.map { item ->
                    listOf(
                        item.id,
                        master.projectIds[item.projectIndex],
                        master.statusId(item.definitionKey, item.statusKey),
                        master.versionIds.getValue(item.definitionKey to 1),
                    )
                },
            )
        }
        // Everything the writer needs is committed; it works on its own connections of the DataSource.
        openWorkflow.write(
            Pass(profile, layout, master).items().filter { it.open }.map { openItem(master, it) },
            dataSource,
        )
        dataSource.connection.use { c ->
            c.autoCommit = true
            PgCopy.copy(
                c,
                "work_item_schedule",
                listOf("work_item_id", "start_at", "end_at", "duration_min"),
                Pass(profile, layout, master).items().map { listOf(it.id, it.startAt, it.endAt, it.durationMin) },
            )
            PgCopy.copy(
                c,
                "work_item_agile",
                listOf("work_item_id", "project_id", "status_key", "rank"),
                Pass(profile, layout, master).items().map { item ->
                    // Copy of the workflow status key (ADR 0008): drawn status of closed items, stored status of open ones.
                    val statusKey = if (item.open) openWorkflow.storedStatusKey(openItem(master, item)) else item.statusKey
                    listOf(item.id, master.projectIds[item.projectIndex], statusKey, item.number.toString(36).padStart(8, '0'))
                },
            )
            PgCopy.copy(
                c,
                "dependency",
                listOf("id", "project_id", "predecessor_id", "successor_id", "type", "lag_min"),
                afterItems.dependencies(network, profile.hotProjectDependencies).map { (pred, succ) ->
                    listOf(afterItems.ids.next(), master.projectIds[0], pred, succ, "FS", 0)
                },
            )
            // VACUUM sets the visibility map, so index-only scans on the fresh tables need no heap fetches (task 56).
            c.createStatement().use { it.execute("VACUUM ANALYZE") }
        }
    }

    /** Ids of the fixed types from V0024; the load looks up the type `task` by its key, so the generator adds no types of its own. */
    private fun seededTypeIds(c: Connection): Map<String, UUID> {
        val ids =
            c.createStatement().use { s ->
                s.executeQuery("SELECT key, id FROM work_item_type WHERE is_fixed").use { rs ->
                    buildMap { while (rs.next()) put(rs.getString(1), rs.getObject(2, UUID::class.java)) }
                }
            }
        val missing = Pass.TYPE_KEYS - ids.keys
        check(missing.isEmpty()) { "seeded work item types are missing: $missing" }
        return ids
    }

    private fun openItem(
        master: MasterData,
        item: GeneratedItem,
    ) = OpenWorkflowItem(item.id, master.projectIds[item.projectIndex], item.definitionKey, item.statusKey)
}

/** One generated work item; the fields are derived, never stored beyond the current row. */
internal class GeneratedItem(
    val id: UUID,
    val projectIndex: Int,
    val number: Int,
    val typeKey: String,
    val parentId: UUID?,
    val path: String,
    val securityRank: Int,
    val ownerIndex: Int,
    val reporterIndex: Int,
    val priority: Int,
    val open: Boolean,
    val definitionKey: String,
    val statusKey: String,
    val durationMin: Long?,
    val startAt: Instant?,
    val endAt: Instant?,
)

/** One replay of the random stream: a fresh SplittableRandom(seed) and ids after the master data. */
internal class Pass(
    private val profile: DatasetProfile,
    private val layout: DatasetLayout,
    private val master: MasterData,
) {
    val random = SplittableRandom(profile.seed)
    val ids = DeterministicIds(profile.seed).also { ids -> repeat(master.idCount) { ids.next() } }

    private class Epic(
        val number: Int,
        val id: UUID,
        val securityRank: Int,
    )

    fun items(): Sequence<GeneratedItem> =
        sequence {
            val nonHotOpen = profile.openWorkItems - profile.hotProjectWorkItems
            val migrationItems = layout.migrationGroups * layout.migrationGroupSize
            val stride = if (migrationItems == 0) Int.MAX_VALUE else nonHotOpen / migrationItems
            var nonHotIndex = 0L
            for (p in 0 until profile.projects) {
                val open = layout.openItemsOfProject(p)
                val total = open + layout.closedItemsOfProject(p)
                val members = master.membersOfProject[p]
                val epics = ArrayList<Epic>()
                var networkTasks = 0
                for (n in 1..total) {
                    val id = ids.next()
                    val isOpen = n <= open
                    val typeDraw = random.nextInt(100)
                    val typeKey =
                        when {
                            typeDraw < 5 -> "epic"
                            typeDraw < 8 -> "milestone"
                            random.nextBoolean() -> "story"
                            else -> "task"
                        }
                    val parent =
                        if (typeKey != "epic" && random.nextInt(100) < 60 && epics.isNotEmpty()) epics[random.nextInt(epics.size)] else null
                    val levelDraw = random.nextInt(100)
                    val drawnRank =
                        when {
                            levelDraw < 70 -> 0
                            levelDraw < 95 -> 1
                            else -> 2
                        }
                    val securityRank = parent?.let { minOf(drawnRank, it.securityRank) } ?: drawnRank
                    val priority = 1 + random.nextInt(5)
                    val owner = members[random.nextInt(members.size)]
                    val reporter = members[random.nextInt(members.size)]
                    var definitionKey = PerfWorkflowCatalog.SIMPLE_KEY
                    val statusKey =
                        if (isOpen) {
                            if (p != 0) {
                                val j = nonHotIndex++
                                if (j % stride == 0L && j / stride < migrationItems) {
                                    definitionKey = PerfWorkflowCatalog.migrationKey(((j / stride) % layout.migrationGroups).toInt() + 1)
                                }
                            }
                            val statusDraw = random.nextInt(100)
                            when {
                                statusDraw < 50 -> "open"
                                statusDraw < 85 -> "in_progress"
                                else -> "in_review"
                            }
                        } else {
                            "done"
                        }
                    var duration: Long? = null
                    var start: Instant? = null
                    var end: Instant? = null
                    if (p == 0 && isOpen && typeKey != "epic" && networkTasks < profile.hotProjectNetworkTasks) {
                        duration = 60L + random.nextInt(2_341)
                        start = NETWORK_START.plus(Duration.ofHours(networkTasks.toLong()))
                        end = start.plus(Duration.ofMinutes(duration))
                        networkTasks++
                    }
                    if (typeKey == "epic") epics += Epic(n, id, securityRank)
                    yield(
                        GeneratedItem(
                            id = id,
                            projectIndex = p,
                            number = n,
                            typeKey = typeKey,
                            parentId = parent?.id,
                            path = if (parent == null) "$n" else "${parent.number}.$n",
                            securityRank = securityRank,
                            ownerIndex = owner,
                            reporterIndex = reporter,
                            priority = priority,
                            open = isOpen,
                            definitionKey = definitionKey,
                            statusKey = statusKey,
                            durationMin = duration,
                            startAt = start,
                            endAt = end,
                        ),
                    )
                }
                check(
                    networkTasks ==
                        if (p ==
                            0
                        ) {
                            profile.hotProjectNetworkTasks
                        } else {
                            0
                        },
                ) { "hot project has only $networkTasks network tasks" }
            }
        }

    /** Distinct FS pairs between network tasks, drawn after the items; the predecessor always has the smaller number. */
    fun dependencies(
        network: List<Pair<UUID, Int>>,
        count: Int,
    ): Sequence<Pair<UUID, UUID>> {
        val n = network.size.toLong()
        require(count <= n * (n - 1) / 2) { "$count dependencies do not fit between $n network tasks" }
        val pairs = LinkedHashSet<Pair<Int, Int>>()
        while (pairs.size < count) {
            val a = random.nextInt(network.size)
            val b = random.nextInt(network.size)
            if (a == b) continue
            pairs += if (network[a].second < network[b].second) a to b else b to a
        }
        return pairs.asSequence().map { (a, b) -> network[a].first to network[b].first }
    }

    companion object {
        /** Keys of the types that [items] draws. */
        val TYPE_KEYS = setOf("epic", "story", "task", "milestone")
        private val NETWORK_START: Instant = Instant.parse("2027-01-04T07:00:00Z")
    }
}

/** Users, projects, levels, groups, roles and workflow definitions; small enough to keep in memory. [typeIds] come from the seed data. */
internal class MasterData(
    private val profile: DatasetProfile,
    private val layout: DatasetLayout,
    val typeIds: Map<String, UUID>,
) {
    private val ids = DeterministicIds(profile.seed)

    val userIds = List(profile.users) { ids.next() }
    val projectIds = List(profile.projects) { ids.next() }
    val securityLevelIds = List(profile.projects) { List(LEVELS.size) { ids.next() } }
    val groupIds = List(profile.projects) { List(ROLES.size) { ids.next() } }
    val roleIds = List(ROLES.size) { ids.next() }
    val permissionSchemeId = ids.next()
    val securitySchemeId = ids.next()
    val schemeLevelIds = List(LEVELS.size) { ids.next() }
    private val definitionKeys = listOf(PerfWorkflowCatalog.SIMPLE_KEY) + (1..layout.migrationGroups).map(PerfWorkflowCatalog::migrationKey)
    private val definitionIds = definitionKeys.associateWith { ids.next() }
    val versionIds: Map<Pair<String, Int>, UUID> =
        definitionKeys.flatMap { key -> versionsOf(key).map { (key to it) to ids.next() } }.toMap()
    private val statusIds: Map<Pair<String, String>, UUID> =
        definitionKeys.flatMap { key -> statusesOf(key).map { (key to it.first) to ids.next() } }.toMap()

    /** Number of ids drawn for the master data; work item ids follow after them. */
    val idCount =
        userIds.size + projectIds.size + securityLevelIds.sumOf { it.size } +
            groupIds.sumOf { it.size } + roleIds.size + 2 + schemeLevelIds.size +
            definitionIds.size + versionIds.size + statusIds.size

    val membersOfProject: List<IntArray> =
        (0 until profile.projects)
            .map { p ->
                (0 until profile.users).filter { u -> layout.projectsOfUser(u).any { it.first == p } }.toIntArray()
            }.onEachIndexed { p, members -> check(members.isNotEmpty()) { "project $p has no members" } }

    fun projectKey(p: Int) = "P%03d".format(p)

    fun statusId(
        definitionKey: String,
        statusKey: String,
    ): UUID = statusIds[definitionKey to statusKey] ?: error("unknown status $statusKey of workflow $definitionKey")

    fun write(c: Connection) {
        PgCopy.copy(
            c,
            "app_user",
            listOf("id", "login", "display_name"),
            userIds.asSequence().mapIndexed {
                i,
                id,
                ->
                listOf(id, "user%05d".format(i), "User %05d".format(i))
            },
        )
        PgCopy.copy(
            c,
            "user_group",
            listOf("id", "key", "name"),
            groupIds.asSequence().flatMapIndexed {
                p,
                groups,
                ->
                groups.mapIndexed { r, id ->
                    val key = "p%03d-%s".format(p, ROLES[r].key)
                    listOf(id, key, key)
                }
            },
        )
        PgCopy.copy(
            c,
            "group_member",
            listOf("group_id", "user_id"),
            userIds.asSequence().flatMapIndexed { u, userId ->
                layout.projectsOfUser(u).map { (p, role) -> listOf(groupIds[p][ROLES.indexOfFirst { it.key == role }], userId) }
            },
        )
        // Globale Rollen und je ein Rechte- und Sichtbarkeitsschema; Schlüssel mit Präfix perf_, damit sie nicht mit den Startdaten
        // aus V0023 (lead, developer, guest, standard) kollidieren. Die Reihenfolge folgt den Fremdschlüsseln.
        PgCopy.copy(
            c,
            "role",
            listOf("id", "key", "name"),
            roleIds.asSequence().mapIndexed { r, id -> listOf(id, "perf_${ROLES[r].key}", "perf_${ROLES[r].key}") },
        )
        PgCopy.copy(
            c,
            "permission_scheme",
            listOf("id", "key", "name"),
            sequenceOf(listOf(permissionSchemeId, "perf_permissions", "perf_permissions")),
        )
        PgCopy.copy(
            c,
            "permission_scheme_grant",
            listOf("scheme_id", "role_id", "action"),
            roleIds.asSequence().flatMapIndexed { r, id -> ROLES[r].actions.map { listOf(permissionSchemeId, id, it) } },
        )
        PgCopy.copy(
            c,
            "security_scheme",
            listOf("id", "key", "name"),
            sequenceOf(listOf(securitySchemeId, "perf_visibility", "perf_visibility")),
        )
        PgCopy.copy(
            c,
            "security_scheme_level",
            listOf("id", "scheme_id", "key", "name", "rank"),
            schemeLevelIds.asSequence().mapIndexed { rank, id -> listOf(id, securitySchemeId, LEVELS[rank], LEVELS[rank], rank) },
        )
        PgCopy.copy(
            c,
            "security_scheme_clearance",
            listOf("scheme_id", "role_id", "level_id"),
            roleIds.asSequence().mapIndexed { r, id -> listOf(securitySchemeId, id, schemeLevelIds[ROLES[r].clearance]) },
        )
        PgCopy.copy(
            c,
            "project",
            listOf("id", "key", "name", "time_zone", "permission_scheme_id", "security_scheme_id", "default_level_id"),
            projectIds.asSequence().mapIndexed { p, id ->
                listOf(
                    id,
                    projectKey(p),
                    "Project ${projectKey(p)}",
                    "Europe/Berlin",
                    permissionSchemeId,
                    securitySchemeId,
                    schemeLevelIds[0],
                )
            },
        )
        PgCopy.copy(
            c,
            "security_level",
            listOf("id", "project_id", "scheme_id", "scheme_level_id"),
            securityLevelIds.asSequence().flatMapIndexed {
                p,
                levels,
                ->
                levels.mapIndexed { rank, id -> listOf(id, projectIds[p], securitySchemeId, schemeLevelIds[rank]) }
            },
        )
        PgCopy.copy(
            c,
            "project_member",
            listOf("project_id", "role_id", "group_id"),
            projectIds.asSequence().flatMapIndexed {
                p,
                projectId,
                ->
                roleIds.mapIndexed { r, id -> listOf(projectId, id, groupIds[p][r]) }
            },
        )
        PgCopy.copy(
            c,
            "work_item_number_seq",
            listOf("project_id", "next_number"),
            projectIds.asSequence().mapIndexed { p, id -> listOf(id, layout.openItemsOfProject(p) + layout.closedItemsOfProject(p) + 1) },
        )
        PgCopy.copy(
            c,
            "workflow_definition",
            listOf("id", "key", "name"),
            definitionIds.entries.asSequence().map { (key, id) -> listOf(id, key, key) },
        )
        PgCopy.copy(
            c,
            "workflow_definition_version",
            listOf("id", "definition_id", "version", "bpmn_xml", "needs_engine"),
            versionIds.entries.asSequence().map { (k, id) -> listOf(id, definitionIds.getValue(k.first), k.second, "", false) },
        )
        PgCopy.copy(
            c,
            "workflow_status",
            listOf("id", "definition_id", "key", "name", "category", "is_end"),
            statusIds.entries.asSequence().map { (k, id) ->
                val status = statusesOf(k.first).first { it.first == k.second }
                listOf(id, definitionIds.getValue(k.first), status.first, status.first, status.second, status.third)
            },
        )
    }

    private fun versionsOf(key: String) = if (key == PerfWorkflowCatalog.SIMPLE_KEY) listOf(1) else listOf(1, 2)

    private fun statusesOf(key: String) =
        if (key ==
            PerfWorkflowCatalog.SIMPLE_KEY
        ) {
            PerfWorkflowCatalog.STATUSES
        } else {
            PerfWorkflowCatalog.STATUSES +
                PerfWorkflowCatalog.EXTRA_STATUS_V2
        }

    private class Role(
        val key: String,
        val clearance: Int,
        val actions: List<String>,
    )

    private companion object {
        val LEVELS = listOf("public", "internal", "confidential")
        val ROLES =
            listOf(
                Role("viewer", 0, listOf("view")),
                Role("member", 1, listOf("view", "create", "edit", "transition", "plan")),
                Role(
                    "lead",
                    2,
                    org.protrack.project.PermissionAction.entries
                        .map { it.key },
                ),
            )
    }
}

/** Streams rows into one table with `COPY … FROM STDIN WITH (FORMAT csv)`; rows are never collected into a list. */
internal object PgCopy {
    private const val CHUNK = 256 * 1024

    /** Returns the number of rows the server reports. null becomes NULL, every other value a quoted CSV field. */
    fun copy(
        connection: Connection,
        table: String,
        columns: List<String>,
        rows: Sequence<List<Any?>>,
    ): Long {
        val api = connection.unwrap(PGConnection::class.java).copyAPI
        val copyIn = api.copyIn("COPY $table (${columns.joinToString(", ")}) FROM STDIN WITH (FORMAT csv)")
        try {
            val buffer = StringBuilder(CHUNK + 4_096)
            for (row in rows) {
                require(row.size == columns.size) { "row for $table has ${row.size} values, expected ${columns.size}" }
                row.forEachIndexed { i, value ->
                    if (i > 0) buffer.append(',')
                    if (value != null) {
                        buffer.append('"').append(value.toString().replace("\"", "\"\"")).append('"')
                    }
                }
                buffer.append('\n')
                if (buffer.length >= CHUNK) {
                    val bytes = buffer.toString().toByteArray(Charsets.UTF_8)
                    copyIn.writeToCopy(bytes, 0, bytes.size)
                    buffer.setLength(0)
                }
            }
            val bytes = buffer.toString().toByteArray(Charsets.UTF_8)
            if (bytes.isNotEmpty()) copyIn.writeToCopy(bytes, 0, bytes.size)
            return copyIn.endCopy()
        } finally {
            if (copyIn.isActive) copyIn.cancelCopy()
        }
    }
}
