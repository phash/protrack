package org.protrack.query.http

import com.fasterxml.jackson.annotation.JsonInclude
import org.protrack.common.http.Described
import org.protrack.query.AgentToken
import org.protrack.query.Person
import org.protrack.query.QueryFieldInfo
import org.protrack.query.QueryOption
import org.protrack.query.SearchCount
import org.protrack.query.SearchPage
import org.protrack.query.SearchRow
import java.util.UUID

/** Seite der Trefferliste; [next] null = letzte Seite, [count] null = nicht verlangt. */
data class SearchPageResponse(
    val rows: List<SearchRowResponse>,
    @Described("Für `after` der nächsten Seite; `null` auf der letzten.")
    val next: String?,
    @Described("`null`, wenn nicht verlangt.")
    val count: SearchCount?,
) {
    companion object {
        fun of(page: SearchPage) = SearchPageResponse(page.rows.map(SearchRowResponse::of), page.next, page.count)
    }
}

/** Zeile der Trefferliste. [parent] null heißt: kein Elternteil oder eines, das der Aufrufer nicht sieht. */
data class SearchRowResponse(
    val id: UUID,
    val projectKey: String,
    val number: Long,
    val title: String,
    val type: SearchRow.Type,
    val parent: SearchRow.Parent?,
    val status: Status,
    val priority: Int?,
    val owner: PersonResponse?,
) {
    data class Status(
        val id: UUID,
        val name: String,
        val category: String,
    )

    companion object {
        fun of(r: SearchRow) =
            SearchRowResponse(
                r.id,
                r.projectKey,
                r.number,
                r.title,
                r.type,
                r.parent,
                Status(
                    r.status.id,
                    r.status.name,
                    r.status.category.name
                        .lowercase(),
                ),
                r.priority,
                r.owner?.let(PersonResponse::of),
            )
    }
}

/** Konto oder, in der Auswahl der Tokens, ein Token; nur dort steht [principalName], der Mensch, in dessen Auftrag er handelt. */
data class PersonResponse(
    val id: UUID,
    val displayName: String,
    @Described("Nur bei Tokens: der Mensch, in dessen Auftrag er handelt.")
    @field:JsonInclude(JsonInclude.Include.NON_NULL)
    val principalName: String? = null,
) {
    companion object {
        fun of(a: AgentToken) = PersonResponse(a.id, a.name, a.principalName)

        fun of(p: Person) = PersonResponse(p.id, p.displayName)
    }
}

/**
 * Feld für den Filter-Baukasten: [field] steht so in einer Bedingung, [ops] sind seine Vergleiche in fester Reihenfolge. [name] haben
 * nur freie Felder.
 */
data class QueryFieldResponse(
    @Described("Steht so in einer Bedingung.")
    val field: String,
    val name: String?,
    val dataType: String,
    val ops: List<String>,
    val options: List<Option>,
) {
    data class Option(
        val id: UUID,
        val name: String,
        val archived: Boolean,
        val category: String?,
        val workflow: String?,
        val project: String?,
    )

    companion object {
        fun of(f: QueryFieldInfo) =
            QueryFieldResponse(f.field.key, f.name, f.dataType.key, f.ops.sorted().map { it.key }, f.options.map(::option))

        private fun option(o: QueryOption) = Option(o.id, o.name, o.archived, o.category?.name?.lowercase(), o.workflow, o.project)
    }
}
