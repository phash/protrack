package org.protrack.web

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.protrack.testsupport.OpenApiFile
import java.util.zip.ZipFile
import kotlin.io.path.readBytes

/** Was das ausgelieferte JAR enthält (Spec S1-7 4.7): die Beschreibung der Schnittstelle, aber nichts von dem, was sie erzeugt oder prüft. */
class ShippedArtefactTest {
    private fun <T> jar(use: (ZipFile) -> T): T = ZipFile(System.getProperty("protrack.bootJar")).use(use)

    @Test
    fun `no library that generates or checks the description is shipped`() {
        val names = jar { zip -> zip.entries().toList().map { it.name } }
        val libraries = names.filter { it.startsWith("BOOT-INF/lib/") }
        assertThat(libraries).anyMatch { "spring-webmvc" in it }
        assertThat(names).noneMatch { name -> listOf("springdoc", "swagger", "json-schema", "networknt").any { it in name } }
    }

    @Test
    fun `the shipped description is the checked-in one`() {
        val shipped = jar { zip -> zip.getInputStream(zip.getEntry("BOOT-INF/classes/api/openapi.json")).readAllBytes() }
        assertThat(shipped).isEqualTo(OpenApiFile.path.readBytes())
    }
}
