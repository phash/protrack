package org.protrack.workitem

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.protrack.testsupport.FreshDatabase
import org.protrack.testsupport.TestData
import org.protrack.testsupport.assertSqlState
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.UUID

private const val TICKETS = "v_workitem_search_v1"
private const val COMMENTS = "v_workitem_comment_search_v1"

/** Volltext aus V0027 (Spec S1-5 5.4, 6.2): Füllen vorhandener Zeilen, Trigger, Suchkonfiguration, große Texte und Indizes. */
class WorkItemSearchSchemaIT : FieldMigrationTestBase() {
    @Autowired lateinit var comments: Comments

    @Autowired lateinit var transactions: PlatformTransactionManager

    /** Tickets, deren Volltext in [view] den Suchtext trifft; je Treffer eine Zeile. */
    private fun found(
        text: String,
        view: String = TICKETS,
        client: JdbcClient = jdbc,
    ): List<UUID?> =
        client
            .sql("SELECT work_item_id FROM $view WHERE document @@ websearch_to_tsquery('protrack_german', :text)")
            .param("text", text)
            .query(UUID::class.java)
            .list()

    private fun matches(
        text: String,
        query: String,
    ): Boolean =
        jdbc
            .sql("SELECT work_item_search_document(NULL, :text, 'B') @@ websearch_to_tsquery('protrack_german', :query)")
            .param("text", text)
            .param("query", query)
            .query(Boolean::class.java)
            .single()

    /** Ort und Transaktion jeder Zeile im Volltext der Tickets; jedes Schreiben ändert sie, auch das desselben Werts. */
    private fun versions(): List<Map<String, Any?>> =
        jdbc
            .sql("SELECT work_item_id, ctid::text AS ctid, xmin::text AS xmin FROM work_item_search ORDER BY work_item_id")
            .query()
            .listOfRows()

    private fun create(
        title: String,
        description: String? = null,
    ) = items.create(lead, project.id, NewWorkItem(epic, title, description))

    private fun update(
        item: WorkItem,
        change: WorkItemChange,
    ) = items.update(lead, project.id, item.number, item.revision, change)

    @Test
    fun `existing tickets and comments are filled`() {
        FreshDatabase.use(jdbc, postgres) { db ->
            db.migrate("0026")
            // Größer als jeder zulässige Text, damit auch das Füllen die Grenze eines tsvector überschreitet.
            db.jdbc
                .sql(
                    "ALTER TABLE work_item DROP CONSTRAINT work_item_description_check; " +
                        "ALTER TABLE work_item_comment DROP CONSTRAINT work_item_comment_body_length_check",
                ).update()
            val old = TestData(db.jdbc)
            val project = old.projectWithLevels("PT")
            val type = old.type("own")

            fun item(
                title: String,
                description: String? = null,
            ) = old.workItem(project.id, type, project.securityLevelIds[0], title = title, description = description)
            val plain = item("Drucker")
            val described = item("Anmeldung", "Der Fehler tritt nur manchmal auf")
            val huge = item("Riesig", HUGE)
            val user = old.user("anna")
            old.comment(plain, user, "Toner bestellt")
            old.comment(plain, user, null)
            old.comment(described, user, HUGE)

            fun content(table: String) =
                db.jdbc
                    .sql("SELECT to_jsonb(t)::text FROM $table t ORDER BY id")
                    .query(String::class.java)
                    .list()
            val before = listOf("work_item", "work_item_comment").map(::content)

            db.migrate()

            assertThat(listOf("work_item", "work_item_comment").map(::content)).isEqualTo(before)
            assertThat(found("drucker", client = db.jdbc)).containsExactly(plain)
            assertThat(found("fehlern", client = db.jdbc)).containsExactly(described)
            assertThat(found("riesig anfang", client = db.jdbc)).containsExactly(huge)
            assertThat(found("schluss", client = db.jdbc)).isEmpty()
            assertThat(found("toner", COMMENTS, db.jdbc)).containsExactly(plain)
            assertThat(found("anfang", COMMENTS, db.jdbc)).containsExactly(described)
            val sizes =
                listOf(TICKETS, COMMENTS).map {
                    db.jdbc
                        .sql("SELECT count(*) FROM $it")
                        .query(Long::class.java)
                        .single()
                }
            assertThat(sizes).containsExactly(3L, 2L)
        }
    }

    @Test
    fun `text over the limit of a tsvector is saved and found by its beginning`() {
        assertSqlState("54000") {
            jdbc
                .sql("SELECT to_tsvector('protrack_german', :text)::text")
                .param("text", HUGE)
                .query()
                .singleRow()
        }
        FreshDatabase.use(jdbc, postgres) { db ->
            db.migrate()
            db.jdbc
                .sql(
                    "ALTER TABLE work_item DROP CONSTRAINT work_item_description_check; " +
                        "ALTER TABLE work_item_comment DROP CONSTRAINT work_item_comment_body_length_check",
                ).update()
            val fresh = TestData(db.jdbc)
            val project = fresh.projectWithLevels("PT")
            val item = fresh.workItem(project.id, fresh.type("own"), project.securityLevelIds[0], title = "Riesig", description = HUGE)
            val comment = fresh.comment(item, fresh.user("anna"), HUGE)

            for (view in listOf(TICKETS, COMMENTS)) {
                assertThat(found("anfang", view, db.jdbc)).describedAs(view).containsExactly(item)
                assertThat(found("schluss", view, db.jdbc)).describedAs(view).isEmpty()
            }
            assertThat(found("riesig", client = db.jdbc)).containsExactly(item)

            db.jdbc.sql("UPDATE work_item SET description = 'neu ' || description").update()
            db.jdbc
                .sql("UPDATE work_item_comment SET body = 'neu ' || body WHERE id = :id")
                .param("id", comment)
                .update()
            assertThat(found("neu", client = db.jdbc)).containsExactly(item)
            assertThat(found("neu", COMMENTS, db.jdbc)).containsExactly(item)
        }
    }

    /**
     * Für solche Ketten braucht der Zerleger von PostgreSQL quadratisch viel Zeit: `a_a_a…` mit 100 000 Zeichen über eine Minute,
     * `b1@b1@…` noch länger. Die Zeitgrenze ist weit gewählt; mit den Vorkehrungen dauert jeder Text unter einer Sekunde.
     */
    @Test
    fun `no text of allowed length holds up saving`() {
        val ticket = create("Ketten")
        for (unit in listOf(
            "b1@",
            "a_",
            "~/",
            "./",
            "<!--",
            "<!-- ",
            "<",
            "<a ",
            "<script>",
            ")",
            "*",
            "_",
            "'",
            "](",
            "a]",
            "a* ",
            "x".repeat(199) + " ",
        )) {
            val body = "Anfang " + unit.repeat(MAX_DESCRIPTION).take(MAX_DESCRIPTION - 15) + " Schluss"
            TransactionTemplate(transactions).executeWithoutResult {
                jdbc.sql("SET LOCAL statement_timeout = '10s'").update()
                jdbc
                    .sql("UPDATE work_item SET description = :body WHERE id = :id")
                    .param("body", body)
                    .param("id", ticket.id)
                    .update()
            }
            assertThat(found("anfang schluss")).describedAs(unit).containsExactly(ticket.id)
        }
    }

    @Test
    fun `a word too long for the index does not hide the others`() {
        val ticket = create("Titel", "davor ${"x".repeat(5_000)} danach")

        assertThat(found("davor danach")).containsExactly(ticket.id)
    }

    @Test
    fun `text in angle brackets and after an open script or style tag is found`() {
        val script = create("Titel", "Ein <script> im Titel wird ausgeführt, Drucker und Toner betroffen")
        val style = create("Der Block <style> fehlt. Scanner klemmt")
        val login = create("<Login> hakt")
        val config = create("Titel", "<config><server name=\"drucker01\">lpd</server></config>")
        val list = create("Ergebnis ist List<String>")

        assertThat(found("drucker toner")).containsExactly(script.id)
        assertThat(found("script")).containsExactly(script.id)
        assertThat(found("scanner")).containsExactly(style.id)
        assertThat(found("login")).containsExactly(login.id)
        assertThat(found("drucker01")).containsExactly(config.id)
        assertThat(found("string")).containsExactly(list.id)
        assertThat(found("List<String>")).containsExactly(list.id)
        for (ticket in listOf(script, style)) comments.add(lead, project.id, ticket.number, "erst <script> dann <!-- ganz ${ticket.title}")
        assertThat(found("dann ganz titel", COMMENTS)).containsExactly(script.id)
    }

    @Test
    fun `a long chain is cut at a punctuation mark, so that its words stay whole`() {
        val words = (100..399).map { "toner$it" }
        val ticket = create("Titel", words.joinToString(","))

        for (word in words) assertThat(found(word)).describedAs(word).containsExactly(ticket.id)
        // So lang wie der längste Suchtext: bleibt ganz.
        val name = "a".repeat(180) + "." + "b".repeat(18)
        val whole = create(name)
        assertThat(found(name)).containsExactly(whole.id)
    }

    @Test
    fun `title and description are found as soon as they are written`() {
        var ticket = create("Drucker defekt")
        assertThat(found("drucker")).containsExactly(ticket.id)

        ticket = update(ticket, WorkItemChange(description = Change.Set("Papierstau im Schacht")))
        assertThat(found("drucker papierstau")).containsExactly(ticket.id)

        ticket = update(ticket, WorkItemChange(title = Change.Set("Scanner")))
        assertThat(found("drucker")).isEmpty()
        assertThat(found("scanner papierstau")).containsExactly(ticket.id)

        update(ticket, WorkItemChange(description = Change.Set(null)))
        assertThat(found("papierstau")).isEmpty()
        assertThat(found("scanner")).containsExactly(ticket.id)
    }

    @Test
    fun `nothing is written unless title or description change`() {
        val field = boundField(FieldType.TEXT)
        val target = item(phase)
        val root = item(phase)
        val child = itemWith(field, "\"12\"", parent = root)
        val before = versions()
        assertThat(before).hasSize(3)

        update(child, WorkItemChange(ownerId = Change.Set(lead.id), priority = Change.Set(2)))
        setLevel(root, 1)
        setLevel(target, 1)
        move(reload(root), target)
        run(field, FieldType.NUMBER)
        jdbc.sql("UPDATE work_item SET title = title, description = description").update()

        assertThat(reload(child).path).startsWith(reload(target).path)
        assertThat(stored(child.id, field)?.isNumber).isTrue()
        assertThat(versions()).isEqualTo(before)

        jdbc.sql("UPDATE work_item SET title = title || 'x'").update()
        assertThat(versions()).doesNotContainAnyElementsOf(before)
    }

    @Test
    fun `comments follow their text and disappear when deleted`() {
        val ticket = item(epic)
        val first = comments.add(lead, project.id, ticket.number, "Toner bestellt")
        comments.add(lead, project.id, ticket.number, "Toner geliefert")
        assertThat(found("toner", COMMENTS)).containsExactly(ticket.id, ticket.id)
        assertThat(found("toner")).isEmpty()

        val edited = comments.edit(lead, project.id, ticket.number, first.id, first.revision, "Papier bestellt")
        assertThat(found("toner", COMMENTS)).hasSize(1)
        assertThat(found("papier", COMMENTS)).containsExactly(ticket.id)

        fun rows() = jdbc.sql("SELECT comment_id, ctid::text, xmin::text FROM work_item_comment_search ORDER BY 1").query().listOfRows()
        val before = rows()
        jdbc.sql("UPDATE work_item_comment SET body = body").update()
        assertThat(rows()).hasSize(2).isEqualTo(before)

        comments.delete(lead, project.id, ticket.number, first.id, edited.revision)
        assertThat(found("papier or bestellt", COMMENTS)).isEmpty()
        val left = jdbc.sql("SELECT count(*) FROM work_item_comment_search").query(Long::class.java).single()
        assertThat(left).isEqualTo(1)
    }

    /** Eine Suche plant mit der Statistik dieser vier; nach der Vorgabe käme sie bei 100 000 Zeilen erst nach 10 000 Änderungen. */
    @Test
    fun `statistics are renewed after 500 changes, whatever the size of the table`() {
        val tables = listOf("work_item", "work_item_workflow", "work_item_search", "work_item_comment_search")
        for (table in tables) {
            val options =
                jdbc
                    .sql("SELECT unnest(reloptions) FROM pg_class WHERE oid = CAST(:table AS regclass)")
                    .param("table", table)
                    .query(String::class.java)
                    .list()
            assertThat(options)
                .describedAs(table)
                .contains("autovacuum_analyze_scale_factor=0", "autovacuum_analyze_threshold=500")
        }
    }

    /** Darum darf project_id im Volltext stehen, ohne dass etwas es nachführt. */
    @Test
    fun `the full text names the project of its ticket, and a ticket cannot leave its project`() {
        val item = create("drucker")
        comments.add(lead, project.id, item.number, "papierstau")
        for (table in listOf("work_item_search", "work_item_comment_search")) {
            assertThat(
                jdbc.sql("SELECT project_id FROM $table").query(UUID::class.java).list(),
            ).describedAs(table).containsExactly(project.id)
        }

        val other = data.projectWithLevels("PU")
        assertThatThrownBy {
            jdbc
                .sql("UPDATE work_item SET project_id = :project, security_level_id = :level WHERE id = :id")
                .param("project", other.id)
                .param("level", other.securityLevelIds[0])
                .param("id", item.id)
                .update()
        }.hasMessageContaining("work_item_workflow")
    }

    @Test
    fun `the full text goes with its ticket and comment`() {
        val project = data.projectWithLevels("DEL")
        val item = data.workItem(project.id, epic, project.securityLevelIds[0])
        data.comment(item, lead.id, "Text")

        jdbc.sql("DELETE FROM work_item_comment").update()
        jdbc
            .sql("DELETE FROM work_item WHERE id = :id")
            .param("id", item)
            .update()

        val left = "SELECT (SELECT count(*) FROM work_item_search) + (SELECT count(*) FROM work_item_comment_search)"
        assertThat(jdbc.sql(left).query(Long::class.java).single()).isZero()
    }

    @Test
    fun `words are found by their German stem, without a list of stop words`() {
        val hits =
            listOf(
                "Ein Fehler beim Drucken" to "fehlern",
                "mit vielen Fehlern" to "Fehler",
                "rote Häuser" to "haus",
                "das Haus" to "Häuser",
                "die Straße" to "strasse",
                "ÜBERGRÖSSE" to "übergröße",
                "die IT er" to "it",
                "Wer ist das?" to "\"wer ist das\"",
                "nur die" to "die",
                "Login über SSO und LDAP" to "sso",
                "Siehe PT-12 und PT-13" to "PT-12",
                "Das Log-in klemmt" to "log-in",
                "Version 18.7 läuft" to "18.7",
                "mail an anna@example.org" to "anna@example.org",
            )
        for ((text, query) in hits) assertThat(matches(text, query)).describedAs("$query in $text").isTrue()

        val misses =
            listOf(
                "Das ist wer" to "\"wer ist das\"",
                "Siehe PT-13" to "PT-12",
                "Drucker" to "drucker scanner",
                "nur der" to "die",
            )
        for ((text, query) in misses) assertThat(matches(text, query)).describedAs("$query in $text").isFalse()
    }

    @Test
    fun `an exclusion follows the stem like a search word`() {
        assertThat(matches("Wort und Läufe", "wort -läufe")).isFalse()
        assertThat(matches("Wort und Lauf", "wort -läufe")).isFalse()
        assertThat(matches("Wort und Gang", "wort -läufe")).isTrue()
        assertThat(matches("rote Häuser", "rote -\"rote häuser\"")).isFalse()
        assertThat(matches("Häuser, rote", "rote -\"rote häuser\"")).isTrue()
    }

    /** `querytree` nennt den Teil einer Suche, den ein Index beantworten kann: leer ohne Wort, `T` bei einer Suche nur aus Ausschlüssen. */
    @Test
    fun `text without a word or with exclusions only can be told from a search`() {
        fun tree(text: String) =
            jdbc
                .sql("SELECT querytree(websearch_to_tsquery('protrack_german', :text))")
                .param("text", text)
                .query(String::class.java)
                .single()

        for (text in listOf("!!!", "\"\"", "-", " . , ; ", "%_'\\")) assertThat(tree(text)).describedAs(text).isEmpty()
        for (text in listOf("-login", "-\"rote häuser\" -haus")) assertThat(tree(text)).describedAs(text).isEqualTo("T")
        for (text in listOf("die", "fehler -login", "x'; DROP TABLE work_item; --")) {
            assertThat(tree(text)).describedAs(text).isNotIn("", "T")
        }
    }

    @Test
    fun `a word weighs most in the title, then in the description, then in a comment`() {
        create("Drucker")
        create("Ticket", "Drucker")
        val ticket = create("Ticket")
        comments.add(lead, project.id, ticket.number, "Drucker")

        val ranks =
            jdbc
                .sql(
                    """
                    SELECT ts_rank(document, websearch_to_tsquery('protrack_german', 'drucker')) FROM (
                        SELECT document FROM v_workitem_search_v1 UNION ALL SELECT document FROM v_workitem_comment_search_v1
                    ) d WHERE document @@ websearch_to_tsquery('protrack_german', 'drucker')
                    """.trimIndent(),
                ).query(Double::class.java)
                .list()
                .filterNotNull()
        assertThat(ranks).hasSize(3).doesNotHaveDuplicates().isSortedAccordingTo(Comparator.reverseOrder())
    }

    /** Sichert die Form des Plans, nicht die Dauer. */
    @Test
    fun `full text and changes by agents are read from their index`() {
        jdbc
            .sql(
                """
                INSERT INTO work_item (id, project_id, number, type_id, title, path, security_level_id)
                SELECT gen_random_uuid(), :project, g, :type, 'Ticket ' || CASE WHEN g % 1000 = 0 THEN 'selten' ELSE 'normal' END,
                       CAST(g::text AS ltree), :level
                  FROM generate_series(1, 20000) g
                """.trimIndent(),
            ).param("project", project.id)
            .param("type", epic)
            .param("level", project.securityLevelIds[0])
            .update()
        jdbc
            .sql(
                """
                INSERT INTO work_item_comment (id, work_item_id, body, body_html, actor_kind, principal_id)
                SELECT gen_random_uuid(), id, title, '', 'human', :user FROM work_item
                """.trimIndent(),
            ).param("user", lead.id)
            .update()
        jdbc
            .sql(
                """
                INSERT INTO activity (id, work_item_id, actor_kind, principal_id, token_id, field, cause_kind)
                SELECT gen_random_uuid(), id, k.kind, :user, k.token, 'title', 'direct'
                  FROM work_item
                  JOIN (VALUES ('human', NULL), ('agent', CAST(:token AS uuid))) AS k (kind, token) ON k.kind = 'human' OR number % 1000 = 0
                """.trimIndent(),
            ).param("user", lead.id)
            .param("token", lead.agent().tokenId)
            .update()
        // VACUUM leert auch die Warteliste der GIN-Indizes.
        jdbc.sql("VACUUM (ANALYZE) work_item, work_item_search, work_item_comment_search, activity").update()

        fun plan(sql: String) =
            jdbc
                .sql("EXPLAIN $sql")
                .query(String::class.java)
                .list()
                .joinToString("\n")
        val search = "document @@ websearch_to_tsquery('protrack_german', 'selten')"
        val plan =
            plan(
                "SELECT id FROM v_workitem_item_v1 WHERE id IN (SELECT work_item_id FROM $TICKETS WHERE $search " +
                    "UNION ALL SELECT work_item_id FROM $COMMENTS WHERE $search)",
            )
        assertThat(plan)
            .contains(
                "Bitmap Index Scan on work_item_search_document_gin",
                "Bitmap Index Scan on work_item_comment_search_document_gin",
            ).doesNotContain("Seq Scan")
        assertThat(found("selten")).hasSize(20)
        assertThat(found("selten", COMMENTS)).hasSize(20)

        val agents =
            "FROM v_workitem_item_v1 w WHERE EXISTS (SELECT 1 FROM v_workitem_activity_v1 a " +
                "WHERE a.work_item_id = w.id AND a.actor_kind = 'agent')"
        assertThat(plan("SELECT w.id $agents")).contains("activity_agent_idx").doesNotContain("Seq Scan")
        assertThat(jdbc.sql("SELECT count(*) $agents").query(Long::class.java).single()).isEqualTo(20)
    }

    private companion object {
        const val MAX_DESCRIPTION = 100_000

        /** Verschiedene Wörter mit Bindestrichen aus Zeichen zu 4 Byte; ihr Volltext ist über 1 MB groß. */
        val HUGE: String =
            buildString {
                append("Anfang ")
                for (i in 0 until 15_000) {
                    for (step in listOf(1, 7, 13)) {
                        if (step > 1) append('-')
                        for (k in 0 until 4) appendCodePoint(0x20000 + (i * step + k * 997) % 40_000)
                    }
                    append(' ')
                }
                append("Schluss")
            }
    }
}
