package org.protrack.perf.result

import tools.jackson.databind.JsonNode
import tools.jackson.databind.node.ArrayNode
import tools.jackson.databind.node.ObjectNode
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption
import java.time.ZoneOffset

object ResultWriter {
    /** Writes to root/<yyyy-mm-dd of startedAt in UTC>/<suite>-<profile>-<state>-<run>.json; never overwrites. */
    fun write(
        result: MeasurementResult,
        root: Path,
    ): Path {
        val violations = result.violations()
        require(violations.isEmpty()) { "refusing to write invalid measurement result: ${violations.joinToString("; ")}" }
        val day = result.startedAt.atZone(ZoneOffset.UTC).toLocalDate()
        val file = root.resolve("$day/${result.suite}-${result.hardwareProfile}-${result.state}-${result.run}.json")
        val tree = withoutNulls(ResultJson.mapper.valueToTree<ObjectNode>(result))
        Files.createDirectories(file.parent)
        Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use {
            ResultJson.mapper.writeValue(it, tree)
        }
        return file
    }

    /** Drops null-valued fields (only tools.jackson packages, no JsonInclude from the annotations package). */
    private fun <T : JsonNode> withoutNulls(node: T): T {
        when (node) {
            is ObjectNode -> {
                node.remove(node.properties().filter { it.value.isNull }.map { it.key })
                node.values().forEach { withoutNulls(it) }
            }

            is ArrayNode -> {
                node.values().forEach { withoutNulls(it) }
            }
        }
        return node
    }

    /** The commit checked out in [repoRoot], via `git rev-parse HEAD`. */
    fun currentGitCommit(repoRoot: Path): String {
        val process =
            ProcessBuilder("git", "rev-parse", "HEAD")
                .directory(repoRoot.toFile())
                .redirectErrorStream(true)
                .start()
        val output = process.inputStream.bufferedReader().use { it.readText().trim() }
        check(process.waitFor() == 0) { "git rev-parse HEAD failed in $repoRoot: $output" }
        return output
    }
}
