plugins {
    alias(libs.plugins.kotlin.jvm)
}

dependencies {
    implementation(platform(libs.spring.boot.bom))
    implementation(platform(libs.spring.modulith.bom))
    implementation(platform(libs.flowable.bom))
    implementation(project(":app"))
    implementation(libs.spring.boot.starter.jdbc)
    implementation(libs.postgresql)
    implementation(libs.jackson.kotlin)

    testImplementation(platform(libs.spring.boot.bom))
    testImplementation(libs.spring.boot.starter.test)
    testImplementation(libs.spring.boot.starter.flyway)
    testImplementation(libs.flyway.postgresql)
    testImplementation(libs.testcontainers.postgresql)
    testImplementation(libs.testcontainers.junit.jupiter)
    testRuntimeOnly(libs.junit.platform.launcher)
}

tasks.withType<Test>().configureEach {
    systemProperty("protrack.perf.root", projectDir.absolutePath)
    systemProperty("protrack.repo.root", rootDir.absolutePath)
}

// Measuring program (plan, task 14): both tasks run org.protrack.perf.PerfMainKt in the repository root.
fun JavaExec.perfMain() {
    group = "perf"
    mainClass.set("org.protrack.perf.PerfMainKt")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = rootDir
    systemProperty("protrack.repo.root", rootDir.absolutePath)
    systemProperty(
        "protrack.postgres.image",
        "postgres:" +
            rootProject.libs.versions.postgres.image
                .get(),
    )
}

fun perfProperty(name: String): Provider<String> =
    providers.gradleProperty(name).orElse(providers.provider { throw GradleException("-P$name is required") })

tasks.register<JavaExec>("generateData") {
    description = "Generates a dataset: -Psuite=baseline -Pdataset=arch-1m"
    perfMain()
    jvmArgs("-Xmx1536m")
    val suite = perfProperty("suite")
    val dataset = perfProperty("dataset")
    argumentProviders.add(CommandLineArgumentProvider { listOf("generate", "--suite=${suite.get()}", "--dataset=${dataset.get()}") })
}

tasks.register<JavaExec>("measure") {
    description = "Runs one measurement: -Psuite=baseline -Pdataset=arch-1m -Pprofile=S -Pstate=cold -Prun=1 [-PresultsRoot=… -Plockdiag=…]"
    perfMain()
    val suite = perfProperty("suite")
    val dataset = perfProperty("dataset")
    val profile = perfProperty("profile")
    val state = perfProperty("state")
    val run = perfProperty("run")
    // Same flags as HardwareProfile.jvmArgs; PerfMain checks them with HardwareProfile.verifyJvm.
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            when (profile.get()) {
                "S" -> listOf("-XX:ActiveProcessorCount=1", "-Xmx1536m")
                "M" -> listOf("-XX:ActiveProcessorCount=2", "-Xmx3g")
                else -> throw GradleException("-Pprofile must be S or M")
            }
        },
    )
    // Diagnosis and trial runs only (G3 plan, task 43): -PresultsRoot=<absolute path outside the working tree> becomes the system
    // property protrack.perf.resultsRoot, -Plockdiag=<file> the argument --lockdiag. Formal runs set neither.
    val resultsRoot = providers.gradleProperty("resultsRoot")
    val lockdiag = providers.gradleProperty("lockdiag")
    jvmArgumentProviders.add(
        CommandLineArgumentProvider { resultsRoot.orNull?.let { listOf("-Dprotrack.perf.resultsRoot=$it") } ?: emptyList() },
    )
    argumentProviders.add(
        CommandLineArgumentProvider {
            listOf(
                "measure",
                "--suite=${suite.get()}",
                "--dataset=${dataset.get()}",
                "--profile=${profile.get()}",
                "--state=${state.get()}",
                "--run=${run.get()}",
            ) + (lockdiag.orNull?.let { listOf("--lockdiag=$it") } ?: emptyList())
        },
    )
    outputs.upToDateWhen { false }
}

// Net limit of the planning kernel (plan, task 31): one run per call, without PostgreSQL.
tasks.register<JavaExec>("measureNetLimit") {
    description = "Measures computePlan on one net size: -Pprofile=S -Pstate=cold -Prun=1 -Ptasks=5000"
    group = "perf"
    mainClass.set("org.protrack.perf.load.NetLimitMeasurement")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = rootDir
    systemProperty("protrack.repo.root", rootDir.absolutePath)
    val profile = perfProperty("profile")
    val state = perfProperty("state")
    val run = perfProperty("run")
    val netTasks = perfProperty("tasks")
    // Same flags as HardwareProfile.jvmArgs; NetLimitMeasurement.main checks them with HardwareProfile.verifyJvm.
    jvmArgumentProviders.add(
        CommandLineArgumentProvider {
            when (profile.get()) {
                "S" -> listOf("-XX:ActiveProcessorCount=1", "-Xmx1536m")
                "M" -> listOf("-XX:ActiveProcessorCount=2", "-Xmx3g")
                else -> throw GradleException("-Pprofile must be S or M")
            }
        },
    )
    argumentProviders.add(
        CommandLineArgumentProvider {
            listOf("--profile=${profile.get()}", "--state=${state.get()}", "--run=${run.get()}", "--tasks=${netTasks.get()}")
        },
    )
    outputs.upToDateWhen { false }
}

tasks.register<JavaExec>("evaluateNetLimit") {
    description = "Prints the net limit report over all rechenkern results against perf/budgets.json"
    group = "perf"
    mainClass.set("org.protrack.perf.eval.NetLimitEvaluatorKt")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = rootDir
    systemProperty("protrack.repo.root", rootDir.absolutePath)
    outputs.upToDateWhen { false }
}

// Evaluation by the rule of 5.5 (plan, task 17): writes docs/nachweise/stufe-0-nachweisbericht.md, without Spring context.
tasks.register<JavaExec>("evaluate") {
    description = "Writes the evidence report on G1 to G3 from perf/results, perf/budgets.json and perf/migration-error-cases.json"
    group = "perf"
    mainClass.set("org.protrack.perf.PerfMainKt")
    classpath = sourceSets["main"].runtimeClasspath
    workingDir = rootDir
    systemProperty("protrack.repo.root", rootDir.absolutePath)
    args("evaluate")
    outputs.upToDateWhen { false }
}
