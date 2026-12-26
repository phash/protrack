package org.protrack.perf

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.protrack.common.Actor
import org.protrack.perf.data.CopyDataGenerator
import org.protrack.perf.data.DatasetProfile
import org.protrack.perf.testsupport.PerfPostgres
import org.protrack.query.AccessPredicate
import org.springframework.jdbc.core.simple.JdbcClient
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID

/** perf/scripts/diagnose.sh and perf/scripts/explain-all.sql (G3 plan, task 43). */
class DiagnoseScriptTest {
    private val repo = Path.of(System.getProperty("protrack.repo.root"))

    private fun diagnose(
        home: Path,
        vararg args: String,
    ): Pair<Int, String> {
        val pb =
            ProcessBuilder(listOf("bash", "perf/scripts/diagnose.sh", "--dry-run") + args)
                .directory(repo.toFile())
                .redirectErrorStream(true)
        pb.environment()["HOME"] = home.toString()
        val p = pb.start()
        val out = p.inputStream.bufferedReader().readText()
        return p.waitFor() to out
    }

    @Test
    fun `diagnose script never writes below the repository`(
        @TempDir home: Path,
    ) {
        val today = LocalDate.now(ZoneOffset.UTC)
        val (code, out) = diagnose(home, "S", "baseline", "probe", "--", "true")
        assertThat(code).describedAs(out).isEqualTo(0)
        assertThat(out).contains("out=${home.toRealPath()}/work/protrack-diagnose/$today")

        val elsewhere = home.resolve("elsewhere")
        assertThat(diagnose(home, "--out=$elsewhere", "S", "baseline", "probe", "--", "true").first).isEqualTo(0)

        val link = Files.createSymbolicLink(home.resolve("link-into-repo"), repo.resolve("perf"))
        listOf(
            "perf/diagnose",
            repo.resolve("perf/diagnose/2026-12-11").toString(),
            repo.toString(),
            repo.resolve("build/../perf/diagnose").toString(),
            link.resolve("diagnose").toString(),
        ).forEach { target ->
            val (rejected, message) = diagnose(home, "--out=$target", "S", "baseline", "probe", "--", "true")
            assertThat(rejected).describedAs("$target: $message").isNotEqualTo(0)
            assertThat(message).describedAs(target).doesNotContain("docker compose")
        }
    }

    @Test
    fun `instrumented runs start the database with the overlay, others with the profile only`(
        @TempDir home: Path,
    ) {
        val (code, plain) = diagnose(home, "M", "runtime-b", "probe", "--", "true")
        assertThat(code).describedAs(plain).isEqualTo(0)
        assertThat(plain)
            .contains("docker compose -f perf/compose/docker-compose.m.yml up -d --wait")
            .contains("docker compose -f perf/compose/docker-compose.m.yml down")
            .doesNotContain("docker-compose.diagnose.yml", "pg_stat_statements")
        val (code2, instrumented) = diagnose(home, "--instrumented", "S", "baseline", "probe", "--", "true")
        assertThat(code2).describedAs(instrumented).isEqualTo(0)
        assertThat(instrumented)
            .contains("docker compose -f perf/compose/docker-compose.s.yml -f perf/compose/docker-compose.diagnose.yml up -d --wait")
            .contains("docker compose -f perf/compose/docker-compose.s.yml -f perf/compose/docker-compose.diagnose.yml down")
            .contains("pg_stat_statements")
        listOf(plain, instrumented).forEach { out ->
            assertThat(out).contains("cpu.stat", "/proc/pressure/cpu", "tb-status", "pg_stat_user_tables", "pg_stat_wal")
            assertThat(out).doesNotContain("volume rm", "down -v")
        }
    }

    @Test
    fun `explain-all uses the access predicate of the code`() {
        val script = Files.readString(repo.resolve("perf/scripts/explain-all.sql"))
        val template =
            script
                .substringAfter("-- BEGIN access predicate")
                .substringBefore("-- END access predicate")
                .substringAfter("\$acc\$")
                .substringBefore("\$acc\$")
        assertThat(template.replace("\$itemAlias", "w")).isEqualTo(AccessPredicate.workItem("w", Actor.human(UUID.randomUUID())).sql)
    }

    @Test
    @Tag("integration")
    fun `explain-all shows every operation as custom and generic plan and changes no data`() {
        val db = PerfPostgres.access("explain_all")
        CopyDataGenerator().generate(DatasetProfile.CI_SMALL, db.dataSource)
        val jdbc = JdbcClient.create(db.dataSource)
        val fingerprint =
            """
            SELECT (SELECT count(*) FROM work_item) || '/' || (SELECT sum(revision) FROM work_item) || '/' ||
                   (SELECT count(*) FROM work_item_workflow) || '/' || (SELECT sum(revision) FROM work_item_workflow) || '/' ||
                   (SELECT count(*) FROM work_item_agile) || '/' || (SELECT sum(revision) FROM work_item_agile) || '/' ||
                   (SELECT count(*) FROM work_item_schedule) || '/' || (SELECT sum(next_number) FROM work_item_number_seq)
            """.trimIndent()
        val before = jdbc.sql(fingerprint).query(String::class.java).single()

        val (code, out) = PerfPostgres.psql("explain_all", repo.resolve("perf/scripts/explain-all.sql"))
        assertThat(code).describedAs(out).isEqualTo(0)

        val header = Regex("^==== op=(\\S+) user=(\\S+) plan=(\\S+) ====$", RegexOption.MULTILINE)
        val sections =
            header.findAll(out).map { m -> m.groupValues.drop(1).joinToString(" ") to m.range.last }.toList()
        val bodies =
            sections.mapIndexed { i, (key, end) ->
                key to out.substring(end, if (i + 1 < sections.size) out.indexOf("==== op=", end) else out.length)
            }
        val perUser =
            listOf(
                "workitem.get",
                "workitem.list",
                "workitem.list.keyset",
                "workitem.count",
                "board.load",
                "gantt.load.plan",
                "gantt.load.dependencies",
                "workitem.create",
                "workitem.update_title",
                "agile.rerank",
                "workflow.transition",
                "workflow.start",
            )
        val once = listOf("workflow.status_belongs_to_version", "workflow.open_tickets.first", "workflow.open_tickets.later")
        val expected =
            listOf("custom", "generic").flatMap { mode ->
                perUser.flatMap { op -> listOf("hot", "cold").map { "$op $it $mode" } } + once.map { "$it - $mode" }
            }
        assertThat(bodies.map { it.first }).containsExactlyInAnyOrderElementsOf(expected)
        bodies.forEach { (key, body) ->
            assertThat(body).describedAs(key).contains("Execution Time")
            val mode = key.substringAfterLast(' ')
            assertThat(body).describedAs(key).contains("plan_cache_mode = 'force_${mode}_plan'")
        }
        assertThat(jdbc.sql(fingerprint).query(String::class.java).single()).isEqualTo(before)
    }
}
