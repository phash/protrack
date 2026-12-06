plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
}

val archFixture by sourceSets.creating

dependencies {
    "archFixtureImplementation"(platform(libs.spring.modulith.bom))
    "archFixtureImplementation"(libs.spring.modulith.api)

    implementation(platform(libs.spring.boot.bom))
    implementation(libs.spring.boot.starter.jdbc)
    implementation(libs.kotlin.reflect)
    implementation(platform(libs.spring.modulith.bom))
    implementation(libs.spring.modulith.starter.core)

    testImplementation(platform(libs.spring.boot.bom))
    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.kotest.property)
    testImplementation(libs.kotlinx.coroutines.core)
    testImplementation(archFixture.output)
    testImplementation(platform(libs.spring.modulith.bom))
    testImplementation(libs.spring.modulith.starter.test)
    testImplementation(libs.archunit)
    testRuntimeOnly(libs.junit.platform.launcher)
}
