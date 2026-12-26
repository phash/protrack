package org.protrack.common.http

/**
 * Öffnet einen Endpunkt für Tokens im Auftrag (Spec S1-7 4.3); [action] ist der Schlüssel der Aktion, die er braucht
 * (`project.PermissionAction.key`). Ohne diese Kennzeichnung ist jeder Endpunkt für Tokens geschlossen, ebenso mit einer unbekannten oder für
 * Agenten gesperrten Aktion und immer unter `/api/v1/admin`. Sie öffnet nur das Tor; ob der Token die Aktion im Projekt hat, prüft der Dienst.
 *
 * Nur an Methoden: An einer Klasse öffnete sie auch die, die später dazukommen.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class TokenAccess(
    val action: String,
)
