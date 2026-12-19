package org.protrack.identity

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.protrack.identity.internal.FirstAdminBootstrap
import org.protrack.testsupport.PostgresTestBase
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.system.CapturedOutput
import org.springframework.boot.test.system.OutputCaptureExtension

@ExtendWith(OutputCaptureExtension::class)
class FirstAdminBootstrapIT : PostgresTestBase() {
    @Autowired lateinit var bootstrap: FirstAdminBootstrap

    @Autowired lateinit var accounts: Accounts

    @Autowired lateinit var links: PasswordLinks

    private fun openLinks(login: String): Int =
        jdbc
            .sql("SELECT count(*) FROM password_link l JOIN app_user u ON u.id = l.user_id WHERE u.login = :l AND l.used_at IS NULL")
            .param("l", login)
            .query(Int::class.java)
            .single()

    @Test
    fun `empty database creates invited admin and link`(output: CapturedOutput) {
        val link = bootstrap.ensureAdmin()!!

        val admin = accounts.findByLogin("admin")!!
        assertThat(admin.displayName).isEqualTo("Administrator")
        assertThat(admin.isAdmin).isTrue()
        assertThat(admin.status).isEqualTo(AccountStatus.INVITED)
        assertThat(links.inspect(link.token).login).isEqualTo("admin")
        assertThat(output.all).contains("Kein aktiver Administrator. Einladungslink: ").contains("/passwort-setzen/${link.token}")
    }

    @Test
    fun `database with users but no admin creates admin`() {
        data.user("user00001")

        assertThat(bootstrap.ensureAdmin()).isNotNull()
        assertThat(accounts.findByLogin("admin")!!.isAdmin).isTrue()
        assertThat(accounts.list()).hasSize(2)
    }

    @Test
    fun `second call without redeem issues a new link and invalidates the first`() {
        val first = bootstrap.ensureAdmin()!!
        val second = bootstrap.ensureAdmin()!!

        assertThat(second.token).isNotEqualTo(first.token)
        assertThat(openLinks("admin")).isEqualTo(1)
        assertThatThrownBy { links.inspect(first.token) }.isInstanceOf(IdentityException::class.java)
        assertThat(links.inspect(second.token).login).isEqualTo("admin")
        assertThat(accounts.list()).hasSize(1)
    }

    @Test
    fun `active admin present issues nothing`(output: CapturedOutput) {
        val link = bootstrap.ensureAdmin()!!
        links.redeem(link.token, "a long enough password")

        assertThat(bootstrap.ensureAdmin()).isNull()
        assertThat(openLinks("admin")).isZero()
        assertThat(output.all).doesNotContain("Kein aktiver Administrator. Einladungslink: ${link.token}")
    }

    @Test
    fun `admin login taken by non-admin aborts`() {
        data.user("admin")

        assertThatThrownBy { bootstrap.ensureAdmin() }
            .isInstanceOf(IllegalStateException::class.java)
            .hasMessage("Anmeldename admin ist belegt, aber kein Administrator; Start abgebrochen")
    }

    @Test
    fun `locked admin without other active admin issues no link`() {
        val link = bootstrap.ensureAdmin()!!
        val admin = links.redeem(link.token, "a long enough password")
        jdbc.sql("UPDATE app_user SET status = 'locked' WHERE id = :id").param("id", admin.id).update()

        assertThat(bootstrap.ensureAdmin()).isNull()
        assertThat(openLinks("admin")).isZero()
    }
}
