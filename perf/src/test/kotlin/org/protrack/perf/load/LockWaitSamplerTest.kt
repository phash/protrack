package org.protrack.perf.load

import com.zaxxer.hikari.HikariDataSource
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.protrack.perf.data.CopyDataGenerator
import org.protrack.perf.data.DatasetProfile
import org.protrack.perf.testsupport.PerfPostgres
import org.springframework.jdbc.core.simple.JdbcClient
import java.util.UUID
import javax.sql.DataSource

@Tag("integration")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LockWaitSamplerTest {
    private lateinit var ds: DataSource
    private lateinit var id: UUID

    @BeforeAll
    fun setUp() {
        ds = PerfPostgres.freshDatabase("locks")
        CopyDataGenerator().generate(DatasetProfile.CI_SMALL, ds)
        id =
            JdbcClient
                .create(ds)
                .sql("SELECT id FROM work_item ORDER BY id LIMIT 1")
                .query(UUID::class.java)
                .single()
    }

    @Test
    fun `no contention yields one sample of zero`() {
        LockWaitSampler(ds).use { s ->
            s.start()
            Thread.sleep(200)
            assertThat(s.stats()).extracting("name", "samples", "max").containsExactly("db.lock_wait", 1, 0.0)
        }
    }

    @Test
    fun `a blocked update is seen as one wait of about the blocking time`() {
        LockWaitSampler(ds).use { s ->
            s.start()
            ds.connection.use { holder ->
                holder.autoCommit = false
                holder.createStatement().execute("SELECT 1 FROM work_item WHERE id = '$id' FOR UPDATE")
                val blocked =
                    Thread { ds.connection.use { it.createStatement().execute("UPDATE work_item SET title = title WHERE id = '$id'") } }
                blocked.start()
                Thread.sleep(300)
                holder.commit()
                blocked.join()
            }
            Thread.sleep(50)
            val st = s.stats()
            assertThat(st.samples).isEqualTo(1)
            assertThat(st.max).isBetween(200.0, 600.0)
        }
    }

    @Test
    fun `the sampler holds no connection of the pool`() {
        val pool = ds as HikariDataSource
        LockWaitSampler(ds).use { s ->
            s.start()
            Thread.sleep(100)
            assertThat(pool.hikariPoolMXBean.activeConnections).isEqualTo(0)
            val sampling =
                JdbcClient
                    .create(ds)
                    .sql("SELECT count(*) FROM pg_stat_activity WHERE application_name = 'protrack-perf-lock-wait'")
                    .query(Long::class.java)
                    .single()
            assertThat(sampling).isEqualTo(1)
        }
    }
}
