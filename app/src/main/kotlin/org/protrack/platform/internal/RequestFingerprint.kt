package org.protrack.platform.internal

import org.protrack.platform.PostRequest
import org.springframework.http.HttpHeaders
import tools.jackson.databind.JsonNode
import java.security.MessageDigest

/**
 * SHA-256 über alles, was eine Anfrage ausmacht. Vor jedem Text steht seine Länge und vor jeder Liste ihre Größe; so ergeben zwei
 * verschiedene Anfragen nie dieselbe Folge. Felder eines Objekts gehen nach Namen geordnet ein, Leerraum gar nicht.
 */
internal class RequestFingerprint {
    private val digest = MessageDigest.getInstance("SHA-256")

    fun of(request: PostRequest): ByteArray {
        text("POST")
        text("${request.projectId}")
        text(request.path)
        val revisions = request.headers[HttpHeaders.IF_MATCH].orEmpty()
        mark('h', revisions.size)
        revisions.forEach(::text)
        json(request.body)
        return digest.digest()
    }

    /** Die Tiefe begrenzt schon Jackson beim Lesen. */
    private fun json(node: JsonNode) {
        when {
            node.isObject -> {
                mark('o', node.size())
                for ((name, value) in node.properties().sortedBy { it.key }) {
                    text(name)
                    json(value)
                }
            }

            node.isArray -> {
                mark('a', node.size())
                node.values().forEach(::json)
            }

            node.isString -> {
                text(node.stringValue())
            }

            // `1` und `1.0` bleiben verschieden, denn nur `1` gilt als ganze Zahl. `toString` schreibt große Exponenten nicht aus.
            node.isNumber -> {
                raw(if (node.isIntegralNumber) "i" else "d")
                text("${node.numberValue()}")
            }

            // Wahrheitswerte und `null`.
            else -> {
                raw("v")
                text("$node")
            }
        }
    }

    private fun text(value: String) {
        mark('t', value.length)
        raw(value)
    }

    private fun mark(
        kind: Char,
        size: Int,
    ) = raw("$kind$size:")

    /** Je Zeichen zwei Byte: In UTF-8 würde jedes halbe Ersatzpaar zum selben Fragezeichen. */
    private fun raw(value: String) {
        val bytes = ByteArray(value.length * 2)
        for ((i, char) in value.withIndex()) {
            bytes[2 * i] = (char.code shr 8).toByte()
            bytes[2 * i + 1] = char.code.toByte()
        }
        digest.update(bytes)
    }
}
