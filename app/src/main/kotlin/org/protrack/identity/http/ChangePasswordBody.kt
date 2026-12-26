package org.protrack.identity.http

import org.protrack.common.http.BodySchema
import org.protrack.common.http.BodyType

object ChangePasswordBody : BodySchema("ChangePasswordRequest") {
    val oldPassword = required("oldPassword", BodyType.TEXT)
    val newPassword = required("newPassword", BodyType.TEXT)
    val revokeTokens = withDefault("revokeTokens", BodyType.FLAG, false, description = "Widerruft alle Tokens im Auftrag mit.")
}
