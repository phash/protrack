import org.jetbrains.kotlin.gradle.dsl.KotlinJvmProjectExtension

plugins {
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.spring) apply false
    alias(libs.plugins.spring.boot) apply false
    alias(libs.plugins.ktlint) apply false
}

subprojects {
    group = "org.protrack"
    version = "0.0.1-SNAPSHOT"

    pluginManager.withPlugin("org.jetbrains.kotlin.jvm") {
        apply(plugin = "org.jlleitschuh.gradle.ktlint")
        extensions.configure<org.jlleitschuh.gradle.ktlint.KtlintExtension> {
            version.set(rootProject.libs.versions.ktlint.asProvider())
        }

        extensions.configure<KotlinJvmProjectExtension> {
            jvmToolchain(
                rootProject.libs.versions.jdk
                    .get()
                    .toInt(),
            )
            compilerOptions {
                freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property")
            }
        }

        tasks.named<Test>("test") { useJUnitPlatform() }

        tasks.withType<Test>().configureEach {
            systemProperty("protrack.rootDir", rootDir.absolutePath)
            systemProperty(
                "protrack.kotlin.version",
                providers.gradleProperty("protrack.expectKotlin").orElse(rootProject.libs.versions.kotlin).get(),
            )
        }
    }
}
