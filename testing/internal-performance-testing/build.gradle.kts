import gradlebuild.configureAsRuntimeLibrary
import org.gradle.kotlin.dsl.support.serviceOf

plugins {
    id("gradlebuild.internal.java")
}

description = "Collection of test fixtures for performance tests, internal use only"

sourceSets {
    main {
        // Incremental Groovy joint-compilation doesn't work with the Error Prone annotation processor
        errorprone.enabled = false
    }
}

val reportWebJars = configurations.dependencyScope("reportWebJars")
val reportWebJarsPath = configurations.resolvable("reportWebJarsPath") {
    extendsFrom(reportWebJars)
    configureAsRuntimeLibrary()
}

dependencies {
    reportWebJars(libs.jquery) { isTransitive = false }
    reportWebJars(testLibs.flot) { isTransitive = false }
    reportWebJars(testLibs.bootstrap) { isTransitive = false }

    api(projects.baseServices)
    api(projects.internalDistributionTesting)

    runtimeOnly(projects.coreApi)
    api(projects.internalTesting)
    api(projects.stdlibJavaExtensions)
    api(projects.reportRendering)
    api(projects.time)
    api(projects.toolingApi)

    api(testLibs.gradleProfiler) { because("Consumers need to instantiate BuildMutators") }
    api(testLibs.gradleProfilerBuildAction)
    api(testLibs.gradleProfilerBuildOperationsMeasuring)
    api(libs.guava)
    api(libs.groovy)
    api(libs.jacksonAnnotations)
    api(libs.jatl)
    api(libs.jspecify)
    api(testLibs.junit)
    api(testLibs.spock)

    implementation(projects.classloaders)
    implementation(projects.concurrent)
    implementation(projects.core)
    implementation(projects.internalIntegTesting)
    implementation(projects.languageNative)
    implementation(testFixtures(projects.platformNative))

    implementation(libs.commonsIo)
    implementation(libs.commonsLang)
    implementation(libs.groovyJson)
    implementation(libs.jacksonCore)
    implementation(libs.jacksonDatabind)
    implementation(libs.slf4jApi)
    implementation(testLibs.commonsMath)
    implementation(testLibs.hikariCP)
    implementation(testLibs.joptSimple)
    implementation(testLibs.junit5JupiterApi)

    runtimeOnly(libs.jclToSlf4j)
    runtimeOnly(testLibs.mySqlConnector)

    integTestDistributionRuntimeOnly(projects.distributionsFull) {
        because("Generated Java test projects apply java/eclipse/idea, which require the full distribution to run.")
    }
}

val reportResourcesDir = layout.buildDirectory.dir("generated-resources/report-resources")
val reportResources = tasks.register<Copy>("reportResources") {
    group = "build"
    description = "Copies the JavaScript resources used by performance test reports into the generated resources directory."
    into(reportResourcesDir.map { it.dir("org/gradle/performance/results/report") })
    val archiveOperations = project.serviceOf<ArchiveOperations>()
    from(reportWebJarsPath.flatMap { it.elements }.map { jars -> jars.map { archiveOperations.zipTree(it.asFile) } }) {
        include("**/jquery.min.js", "**/jquery.flot.min.js", "**/jquery.flot.selection.min.js", "**/bootstrap.min.css", "**/bootstrap.bundle.min.js")
        eachFile { path = name }
        includeEmptyDirs = false
    }
}

sourceSets.main {
    output.dir(mapOf("builtBy" to reportResources), reportResourcesDir)
}

