package org.protrack.query.internal

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.PostgresTestBase

/** Suchtext des Nutzers gegen den Volltext, wie ihn V0027 bildet (Spec S1-5 5.4). */
class SearchTextIT : PostgresTestBase() {
    private val addresses =
        listOf(
            "https://example.org/login",
            "http://example.org",
            "http://localhost:8080/api",
            "http://192.168.1.1/x",
            "https://example.org/a?b=1&c=2",
        )

    private fun matches(
        text: String,
        query: String,
    ): Boolean =
        jdbc
            .sql("SELECT work_item_search_document(NULL, :text, 'B') @@ websearch_to_tsquery('protrack_german', :query)")
            .param("text", text)
            .param("query", searchText(query))
            .query(Boolean::class.java)
            .single()

    @Test
    fun `a pasted address finds the text it stands in`() {
        for (address in addresses) {
            val texts = listOf("$address bitte", "$address.", "$address, dann", "[Link]($address)", "<$address>").map { "Siehe $it" }
            for (text in texts) {
                for (query in listOf(address, "\"$address\"", "siehe or $address", "$address.", "<$address>")) {
                    assertThat(matches(text, query)).describedAs("$query in $text").isTrue()
                }
                assertThat(matches("Fehler. $text", "fehler -$address")).describedAs(text).isFalse()
            }
            assertThat(matches("Siehe https://example.com/other", address)).describedAs(address).isFalse()
            assertThat(matches("Fehler bei https://example.com/other", "fehler -$address")).describedAs(address).isTrue()
        }
    }

    @Test
    fun `text in angle brackets is searched like any other`() {
        assertThat(matches("Der <Login> klemmt", "\"<Login> klemmt\"")).isTrue()
        assertThat(matches("Der Toner klemmt", "\"<Login> klemmt\"")).isFalse()
        assertThat(matches("Map<String,List<Foo>>", "Map<String,List<Foo>>")).isTrue()
    }

    @Test
    fun `only addresses outside quotes change`() {
        mapOf(
            "fehler -login \"rote häuser\" or KEY-12" to "fehler -login \"rote häuser\" or KEY-12",
            "a https://x.de/y b" to "a \"https://x.de/y\" b",
            "-https://x.de/y" to "-\"https://x.de/y\"",
            "\"siehe https://x.de/y\" http://z" to "\"siehe https://x.de/y\" \"http://z\"",
            "\"offen https://x.de" to "\"offen https://x.de",
            "://" to "\"://\"",
        ).forEach { (text, expected) -> assertThat(searchText(text)).isEqualTo(expected) }
    }
}
