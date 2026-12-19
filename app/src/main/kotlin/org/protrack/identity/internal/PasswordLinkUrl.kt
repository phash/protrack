package org.protrack.identity.internal

/** Die eine Form der Link-Adresse: Verwaltungs-API und Erststart-Link teilen sie. */
internal fun passwordLinkUrl(
    baseUrl: String,
    token: String,
): String = "${baseUrl.trimEnd('/')}/passwort-setzen/$token"
