package org.protrack.common.http

import kotlin.reflect.KClass

/**
 * Was die Beschreibung der Schnittstelle (`docs/api/openapi.json`, Spec S1-7 4.7) über einen Endpunkt sagt und seine Signatur nicht verrät.
 * [status] gilt, wo die Methode ihn erst mit der Antwort setzt und kein `@ResponseStatus` trägt. [etag]: Die Antwort nennt die Revision, die
 * spätere Aufrufe in `If-Match` verlangen. [repeatable]: Der Aufruf nimmt einen `Idempotency-Key`.
 *
 * Jeder Endpunkt trägt [ApiDoc] und [ApiErrors]; `OpenApiTest` lehnt ihn sonst ab.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class ApiDoc(
    val summary: String,
    val description: String = "",
    val status: Int = 200,
    val etag: Boolean = false,
    val repeatable: Boolean = false,
)

/**
 * Fehlerschlüssel, die dieser Endpunkt eigens hat; leer heißt ausdrücklich: keine. Was sich aus Pfad, Kopfzeilen und Körper ergibt (etwa
 * `project.notFound` unter `/projects/{key}`), ergänzt die Beschreibung selbst.
 */
@Target(AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.RUNTIME)
annotation class ApiErrors(
    vararg val keys: String,
)

/** Text aus den Schlüsseln (`key`) der Werte von [values], auch als Liste; die Beschreibung nennt sie. */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
annotation class KeysOf(
    val values: KClass<out Enum<*>>,
)

/** Erklärung zu einem Parameter eines Endpunkts oder zu einem Feld einer Antwort in der Beschreibung der Schnittstelle. */
@Target(AnnotationTarget.VALUE_PARAMETER)
@Retention(AnnotationRetention.RUNTIME)
annotation class Described(
    val text: String,
)
