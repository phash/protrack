package org.protrack.query

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

/**
 * Vergleicht die Übersetzung in SQL mit [SearchModel]: dieselben zufälligen Bäume für fünf Nutzer mit verschiedener Sicht. Zeilen,
 * Reihenfolge, Zahl und Seiten müssen gleich sein. Scheitert ein Vergleich, nennt er Saat, Baum und Nutzer; mit [WORLD_SEEDS] nur
 * noch dieser Saat entsteht derselbe Fall wieder.
 */
class WorkItemSearchRandomIT : SearchTestBase() {
    @Test
    fun `random trees find the same tickets as the model, for every user`() {
        val search = searchAt()
        var trees = 0
        var found = 0
        var cut = 0
        val pairs = mutableMapOf<Pair<String, QueryOp>, Int>()
        for (seed in WORLD_SEEDS) {
            cleanDatabase()
            val world = SearchWorld(data, jdbc, seed)
            val titles =
                jdbc
                    .sql("SELECT DISTINCT lower(title) AS t FROM work_item ORDER BY t")
                    .query(String::class.java)
                    .list()
            val model = SearchModel(world, titles.withIndex().associate { (i, title) -> title!! to i })
            repeat(TREES_PER_WORLD) { round ->
                val project = if (round % 2 == 0) null else world.projects[round / 2 % 3]
                val where = world.tree(project)
                val sort = world.sort()
                conditions(where).forEach { pairs.merge(world.nameOf(it.field) to it.op, 1, Int::plus) }
                world.users.forEachIndexed { i, user ->
                    val case = "Saat $seed, Runde $round, Nutzer $i, Projekt ${project?.key}, Sortierung $sort\n$where\n"
                    if (project != null && !world.sees(user, project)) {
                        assertThat(failure { search.run(user, project.id, where) }.key).describedAs(case).isEqualTo("project.notFound")
                        return@forEachIndexed
                    }
                    val expected = model.search(user, project, where, sort)
                    val rows =
                        try {
                            if (round % 4 < 2) {
                                search
                                    .run(user, project?.id, where, sort)
                                    .also {
                                        assertThat(it.count).describedAs(case).isEqualTo(SearchCount(expected.size, false))
                                        assertThat(it.next).describedAs(case).isNull()
                                    }.rows
                            } else {
                                search.pages(user, project?.id, where, sort, limit = 4 + round % 9)
                            }
                        } catch (e: Exception) {
                            throw AssertionError(case, e)
                        }
                    assertThat(rows.map { "${it.projectKey}-${it.number}" }).describedAs(case).isEqualTo(expected.map { "$it" })
                    found += rows.size
                    if (expected.isNotEmpty() && expected.size < model.search(user, project, null).size) cut++
                }
                trees++
            }
        }
        // Sonst bewiese der Vergleich nichts: Viele Bäume müssen einen Teil der Tickets treffen.
        assertThat(trees).isGreaterThanOrEqualTo(2_000)
        assertThat(found).isGreaterThan(10_000)
        assertThat(cut).isGreaterThan(2_000)
        assertThat(pairs.keys).isEqualTo(SearchWorld.SPEC_PAIRS)
        assertThat(pairs.filterValues { it < 10 }).isEmpty()
    }

    private fun conditions(node: QueryNode): List<QueryNode.Condition> =
        when (node) {
            is QueryNode.And -> node.children.flatMap(::conditions)
            is QueryNode.Or -> node.children.flatMap(::conditions)
            is QueryNode.Not -> conditions(node.child)
            is QueryNode.Condition -> listOf(node)
        }

    private companion object {
        val WORLD_SEEDS = 20261226L..20261235L
        const val TREES_PER_WORLD = 200
    }
}
