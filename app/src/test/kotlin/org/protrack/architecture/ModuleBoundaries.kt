package org.protrack.architecture

import com.tngtech.archunit.base.DescribedPredicate.not
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.core.importer.ImportOption
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices
import org.springframework.modulith.core.ApplicationModules

object ModuleBoundaries {
    /** Wirft org.springframework.modulith.core.Violations oder AssertionError bei einer Verletzung. */
    fun verify(applicationClass: Class<*>) {
        ApplicationModules.of(applicationClass).verify()

        val basePackage = applicationClass.packageName
        val classes =
            ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(basePackage)
                .that(not(resideInAPackage("$basePackage.common..")))

        slices()
            .matching("$basePackage.(*)..")
            .should()
            .beFreeOfCycles()
            .check(classes)
    }
}
