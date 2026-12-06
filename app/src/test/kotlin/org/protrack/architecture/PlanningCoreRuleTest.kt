package org.protrack.architecture

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.lang.ArchRule
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

class PlanningCoreRuleTest {
    @Test
    fun `the rule rejects a class that uses JDBC`() {
        val classes = ClassFileImporter().importPackages("org.protrack.architecture.fixture.impurecore")
        val result = PlanningCoreRule.pure("org.protrack.architecture.fixture.impurecore").evaluate(classes)
        assertThat(result.hasViolation()).isTrue()
        assertThat(result.failureReport.toString()).contains("UsesJdbc").contains("javax.sql.DataSource")
    }

    @Test
    fun `planning core depends only on the Kotlin and Java standard library`() {
        val classes =
            ClassFileImporter()
                .withImportOption(ImportOption.DoNotIncludeTests())
                .importPackages("org.protrack.planning.core")
        assertThat(classes).isNotEmpty()
        PlanningCoreRule.pure("org.protrack.planning.core").check(classes)
    }
}

object PlanningCoreRule {
    fun pure(pkg: String): ArchRule =
        classes()
            .that()
            .resideInAPackage("$pkg..")
            .should()
            .onlyDependOnClassesThat()
            .resideInAnyPackage("$pkg..", "java..", "kotlin..", "org.jetbrains.annotations..")
}
