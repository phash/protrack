package org.protrack.perf

/** Hardware profiles of measuring rule 2: limits of the PostgreSQL container (perf/compose) and of the measuring JVM. */
enum class HardwareProfile(
    val pgCpus: String,
    val pgMemory: String,
    val pgSharedBuffers: String,
    val jvmProcessors: Int,
    val jvmXmx: String,
) {
    S("1", "2g", "512MB", 1, "1536m"),
    M("2", "5g", "1280MB", 2, "3g"),
    ;

    /** "-XX:ActiveProcessorCount=<n>", "-Xmx<wert>". */
    val jvmArgs: List<String> get() = listOf("-XX:ActiveProcessorCount=$jvmProcessors", "-Xmx$jvmXmx")

    fun environment(
        host: String,
        postgresImage: String,
        virtualUsers: Int,
    ): Map<String, String> =
        mapOf(
            "host" to host,
            "cpuLimit" to "pg=$pgCpus;jvm=$jvmProcessors",
            "memoryLimit" to "pg=$pgMemory;jvm=$jvmXmx",
            "postgresImage" to postgresImage,
            "sharedBuffers" to pgSharedBuffers,
            "virtualUsers" to virtualUsers.toString(),
        )

    /** Wirft IllegalStateException, wenn die laufende JVM nicht mit jvmArgs gestartet wurde. maxHeapBytes darf bis zu 10 Prozent unter -Xmx liegen. */
    fun verifyJvm(
        availableProcessors: Int,
        maxHeapBytes: Long,
    ) {
        check(availableProcessors == jvmProcessors) {
            "profile $name expects -XX:ActiveProcessorCount=$jvmProcessors but the JVM sees $availableProcessors processors"
        }
        val xmx = bytes(jvmXmx)
        check(maxHeapBytes <= xmx && maxHeapBytes >= xmx - xmx / 10) {
            "profile $name expects -Xmx$jvmXmx ($xmx bytes) but the JVM reports a maximum heap of $maxHeapBytes bytes"
        }
    }

    private fun bytes(size: String): Long {
        val number = size.dropLast(1).toLong()
        return when (size.last()) {
            'm' -> number * 1024 * 1024
            'g' -> number * 1024 * 1024 * 1024
            else -> error("unsupported size $size")
        }
    }
}
