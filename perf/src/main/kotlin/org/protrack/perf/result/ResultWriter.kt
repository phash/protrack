package org.protrack.perf.result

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
        Files.createDirectories(file.parent)
        Files.newOutputStream(file, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE).use {
            ResultJson.mapper.writeValue(it, result)
        }
        return file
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
