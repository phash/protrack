plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.spring)
    alias(libs.plugins.spring.boot)
}

val archFixture by sourceSets.creating

// Erzeugt docs/api/openapi.json und vergleicht es mit dem Code (Spec S1-7 4.7). Eigener Quellbereich, damit springdoc in keinem anderen Test
// auf dem Klassenpfad steht: Es bringt Konverter mit, die der ausgelieferte Server nicht hat.
val openApi by sourceSets.creating {
    compileClasspath += sourceSets.main.get().output + sourceSets.test.get().output
    runtimeClasspath += output + compileClasspath
}
configurations["openApiImplementation"].extendsFrom(configurations.testImplementation.get())
configurations["openApiRuntimeOnly"].extendsFrom(configurations.testRuntimeOnly.get())

dependencies {
    "archFixtureImplementation"(platform(libs.spring.modulith.bom))
    "archFixtureImplementation"(libs.spring.modulith.api)

    implementation(platform(libs.spring.boot.bom))
    implementation(libs.spring.boot.starter.jdbc)
    implementation(libs.spring.boot.starter.flyway)
    implementation(libs.spring.boot.starter.webmvc)
    implementation(libs.spring.boot.starter.security)
    implementation(libs.spring.boot.starter.session.jdbc)
    implementation(libs.jackson.kotlin)
    implementation(libs.flyway.postgresql)
    implementation(libs.postgresql)
    implementation(libs.kotlin.reflect)
    implementation(libs.spring.security.crypto)
    implementation(platform(libs.spring.modulith.bom))
    implementation(libs.spring.modulith.starter.core)
    implementation(platform(libs.flowable.bom))
    implementation(libs.flowable.starter.process)
    implementation(libs.commonmark)
    implementation(libs.commonmark.gfm.tables)
    implementation(libs.commonmark.gfm.strikethrough)
    implementation(libs.owasp.html.sanitizer)

    testImplementation(platform(libs.spring.boot.bom))
    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.jdbc.test)
    testImplementation(libs.spring.boot.starter.flyway.test)
    testImplementation(libs.spring.boot.starter.webmvc.test)
    testImplementation(libs.spring.boot.starter.security.test)
    testImplementation(libs.spring.boot.testcontainers)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.junit.jupiter)
    testImplementation(libs.kotest.property)
    testImplementation(libs.jsoup)
    testImplementation(libs.kotlinx.coroutines.core)
    testImplementation(archFixture.output)
    testImplementation(platform(libs.spring.modulith.bom))
    testImplementation(libs.spring.modulith.starter.test)
    testImplementation(libs.archunit)
    testImplementation(libs.json.schema.validator) {
        // Nur für Schemata in YAML; auf dem Klassenpfad meldete Spring MVC sonst auch einen Konverter dafür an.
        exclude(group = "tools.jackson.dataformat", module = "jackson-dataformat-yaml")
    }
    testRuntimeOnly(libs.junit.platform.launcher)

    "openApiImplementation"(libs.springdoc.webmvc.api) {
        exclude(group = "org.springframework.boot", module = "spring-boot-validation")
    }
}

tasks.processResources {
    from(rootProject.file("docs/api/openapi.json")) { into("api") }
}

val openApiTest =
    tasks.register<Test>("openApiTest") {
        group = "verification"
        description = "Compares docs/api/openapi.json with the code and writes the current description to app/build/openapi.json."
        testClassesDirs = openApi.output.classesDirs
        classpath = openApi.runtimeClasspath
        useJUnitPlatform()
    }
tasks.check { dependsOn(openApiTest) }

// ShippedArtefactTest öffnet die Datei, die ausgeliefert wird.
tasks.test {
    val jar = tasks.bootJar.flatMap { it.archiveFile }
    inputs.file(jar)
    doFirst { systemProperty("protrack.bootJar", jar.get().asFile.absolutePath) }
}
