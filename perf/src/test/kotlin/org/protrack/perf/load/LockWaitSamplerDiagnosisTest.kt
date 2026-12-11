package org.protrack.perf.load

import com.zaxxer.hikari.HikariDataSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.io.TempDir
import org.protrack.perf.data.CopyDataGenerator
import org.protrack.perf.data.DatasetProfile
import org.protrack.perf.testsupport.PerfPostgres
import org.springframework.jdbc.core.simple.JdbcClient
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.UUID
import javax.sql.DataSource

/** Diagnosis mode of the lock wait sampler (G3 plan, task 43): lock details in a file of its own, measured value unchanged. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LockWaitSamplerDiagnosisTest {
    private lateinit var ds: DataSource
    private lateinit var id: UUID

    /** Only the integration test needs a database; the unit test runs without one. */
    private fun database() {
        if (::ds.isInitialized) return
        ds = PerfPostgres.freshDatabase("lockdiag")
        CopyDataGenerator().generate(DatasetProfile.CI_SMALL, ds)
        id =
            JdbcClient
                .create(ds)
                .sql("SELECT id FROM work_item ORDER BY id LIMIT 1")
                .query(UUID::class.java)
                .single()
    }

    @Test
    @Tag("integration")
    fun `diagnosis mode records lock type, relation and blocking query`(
        @TempDir dir: Path,
    ) {
        database()
        val file = dir.resolve("locks.tsv")
        LockWaitSampler(ds, diagnosis = file).use { s ->
            s.start()
            ds.connection.use { holder ->
                holder.autoCommit = false
                holder.createStatement().execute("UPDATE work_item SET title = title WHERE id = '$id'")
                val blocked =
                    Thread {
                        ds.connection.use { it.createStatement().execute("UPDATE work_item SET priority = priority WHERE id = '$id'") }
                    }
                blocked.start()
                Thread.sleep(300)
                holder.commit()
                blocked.join()
            }
            Thread.sleep(50)
            assertThat(s.stats().samples).isEqualTo(1)
        }
        val lines = Files.readAllLines(file)
        assertThat(lines).hasSize(2)
        val header = lines[0].split('\t')
        val row = header.zip(lines[1].split('\t')).toMap()
        assertThat(row["locktype"]).isIn("transactionid", "tuple")
        assertThat(listOf(row["relation"], row["waiter_relations"])).anySatisfy { assertThat(it).contains("work_item") }
        assertThat(row["waiting_query"]).contains("SET priority = priority")
        assertThat(row["blocking"]).contains("SET title = title")
        assertThat(row["wait_ms"]!!.toDouble()).isBetween(200.0, 600.0)
    }

    @Test
    fun `diagnosis mode leaves the measured value unchanged`(
        @TempDir dir: Path,
    ) {
        val t0 = Instant.parse("2026-12-11T10:00:00Z")
        val detail = LockDetail("transactionid", null, "ShareLock", "work_item", "UPDATE work_item SET title = title", "42: UPDATE …")
        val a = t0.plusMillis(5)
        val b = t0.plusMillis(40)
        // Sequence of observations: pid 7 waits from a, pid 8 from b; 7 is gone at +120 ms, 8 at +300 ms.
        val sequence =
            listOf(
                t0.plusMillis(10) to listOf(LockObservation(7, a, detail)),
                t0.plusMillis(50) to listOf(LockObservation(7, a, detail), LockObservation(8, b, detail)),
                t0.plusMillis(110) to listOf(LockObservation(7, a, detail), LockObservation(8, b, detail)),
                t0.plusMillis(120) to listOf(LockObservation(8, b, detail)),
                t0.plusMillis(290) to listOf(LockObservation(8, b, detail)),
                t0.plusMillis(300) to emptyList(),
            )
        val unused = HikariDataSource()
        val plain = LockWaitSampler(unused)
        val diagnosed = LockWaitSampler(unused, diagnosis = dir.resolve("locks.tsv"))
        sequence.forEach { (now, seen) ->
            plain.observe(seen.map { it.copy(detail = null) }, now)
            diagnosed.observe(seen, now)
        }
        diagnosed.close()
        plain.close()
        assertThat(diagnosed.samples()).isEqualTo(plain.samples()).hasSize(2)
        assertThat(diagnosed.stats()).isEqualTo(plain.stats())
        assertThat(Files.readAllLines(dir.resolve("locks.tsv"))).hasSize(1 + plain.samples().size)
    }
}
