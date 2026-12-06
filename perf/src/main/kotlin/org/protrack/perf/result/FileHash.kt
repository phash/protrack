package org.protrack.perf.result

import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest

object FileHash {
    /** SHA-256 over the bytes of all files in the given order, as 64 lowercase hex characters. */
    fun sha256(vararg files: Path): String {
        require(files.isNotEmpty()) { "at least one file is required" }
        val digest = MessageDigest.getInstance("SHA-256")
        files.forEach { file ->
            Files.newInputStream(file).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
