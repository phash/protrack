package org.protrack.architecture

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.protrack.ProTrackApplication
import org.protrackfixture.cycle.CycleFixture
import org.protrackfixture.internalaccess.InternalAccessFixture
import org.springframework.modulith.core.ApplicationModules
import org.springframework.modulith.core.Violations

class ModuleBoundaryTest {
    @Test
    fun `application consists of the open module common, platform, the seven stage 0 modules and web`() {
        val identifiers = ApplicationModules.of(ProTrackApplication::class.java).map { it.identifier.toString() }
        val modules = listOf("identity", "project", "workitem", "workflow", "planning", "agile", "query")

        assertThat(identifiers).containsExactlyInAnyOrderElementsOf(modules + listOf("common", "platform", "web"))
    }

    @Test
    fun `production code respects module boundaries`() {
        assertThatCode { ModuleBoundaries.verify(ProTrackApplication::class.java) }.doesNotThrowAnyException()
    }

    @Test
    fun `access to an internal package of another module breaks the check`() {
        assertThatThrownBy { ModuleBoundaries.verify(InternalAccessFixture::class.java) }
            .isInstanceOf(Violations::class.java)
            .hasMessageContaining("AlphaSecret")
            .hasMessageContaining("BetaService")
    }

    @Test
    fun `cycle between two modules breaks the check`() {
        assertThatThrownBy { ModuleBoundaries.verify(CycleFixture::class.java) }
            .isInstanceOf(Violations::class.java)
            .hasMessageContaining("Cycle")
    }

    @Test
    fun `production code does not use jackson 2 databind`() {
        val classes =
            ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages("org.protrack")

        noClasses()
            .should()
            .dependOnClassesThat()
            .resideInAPackage("com.fasterxml.jackson.databind..")
            .check(classes)
    }
}
