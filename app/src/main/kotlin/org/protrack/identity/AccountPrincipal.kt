package org.protrack.identity

import org.springframework.security.core.userdetails.User
import java.util.UUID

/**
 * Prinzipal einer Sitzung: Name ist die Konto-ID, [credentialVersion] der Stand der Anmeldedaten, mit denen sie entstand
 * ([Credentials.version]). Er liegt serialisiert in der Sitzung. Sitzungen von vor V0031 tragen einen einfachen [User] ohne Stand.
 */
class AccountPrincipal(
    accountId: UUID,
    passwordHash: String,
    isActive: Boolean,
    val credentialVersion: Long,
) : User(accountId.toString(), passwordHash, isActive, true, true, true, emptyList()) {
    private companion object {
        private const val serialVersionUID = 1L
    }
}
