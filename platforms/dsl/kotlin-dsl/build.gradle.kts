import com.github.jengelman.gradle.plugins.shadow.ShadowJavaPlugin.Companion.shadowRuntimeElements
import org.gradle.kotlin.dsl.implementation

plugins {
    id("gradlebuild.distribution.api-kotlin")
    id("gradlebuild.kotlin-dsl-dependencies-embedded")
    id("gradlebuild.kotlin-dsl-sam-with-receiver")
    id("gradlebuild.kotlin-dsl-plugin-bundle-integ-tests")
    alias(buildLibs.plugins.shadow)
}

description = "Kotlin DSL Provider"

dependencies {
    api(projects.antApi)
    api(projects.baseServices)
    api(projects.buildProcessServices)
    api(projects.classloaders)
    api(projects.core)
    api(projects.coreApi)
    api(projects.concurrent)
    implementation(projects.processServices)
    api(projects.declarativeDslApi)
    api(projects.fileOperations)
    api(projects.hashing)
    api(projects.kotlinDslToolingModels)
    api(projects.loggingApi)
    api(projects.modelCore)
    api(projects.normalizationApi)
    api(projects.persistentCache)
    api(projects.startParameter)
    api(projects.stdlibJavaExtensions)
    api(projects.toolingApi)

    api("org.gradle:kotlin-dsl-shared-runtime") {
        because("Internal KotlinDslPluginEntriesCache exposes PluginEntriesCache")
    }

    api(libs.groovy)
    api(libs.guava)
    api(libs.kotlinCompilerEmbeddable)
    api(libs.kotlinStdlib)
    api(libs.inject)

    implementation(projects.baseAsm)
    implementation(projects.credentialsApi)
    implementation(projects.files)
    implementation(projects.instrumentationReporting)
    implementation(projects.buildOperations)
    implementation(projects.buildDiscoveryImpl)
    implementation(projects.buildOption)
    implementation(projects.classpath)
    implementation(projects.coreKotlinExtensions)
    implementation(projects.declarativeDslEvaluator)
    implementation(projects.declarativeDslProvider)
    implementation(projects.enterpriseLogging)
    implementation(projects.enterpriseOperations)
    implementation(projects.execution)
    implementation(projects.fileCollections)
    implementation(projects.fileTemp)
    implementation(projects.functional)
    implementation(projects.hashingServices)
    implementation(projects.logging)
    implementation(projects.projectFeaturesApi)
    implementation(projects.resources)
    implementation(projects.scopedPersistentCache)
    implementation(projects.serialization)
    implementation(projects.serviceLookup)
    implementation(projects.serviceProvider)
    implementation(projects.snapshots)
    implementation(projects.projectFeatures)
    implementation(projects.wrapperShared)

    implementation(projects.javaApiExtractor)

    implementation(libs.asm)
    implementation(libs.jetbrainsAnnotations)
    implementation(libs.kotlinBuildToolsApi)
    implementation(libs.kotlinReflect)
    implementation(libs.slf4jApi)

    compileOnly(libs.jspecify)

    api(libs.kotlinScriptRuntime)

    api(libs.kotlinScriptingCommon) {
        isTransitive = false
    }
    implementation(libs.kotlinScriptingCompilerEmbeddable) {
        isTransitive = false
    }
    implementation(libs.kotlinScriptingCompilerImplEmbeddable) {
        isTransitive = false
    }
    implementation(libs.kotlinSamWithReceiverCompilerPlugin) {
        isTransitive = false
    }
    implementation(libs.kotlinAssignmentCompilerEmbeddable) {
        isTransitive = false
    }
    shadow(libs.kotlinMetadataJvm) {
        isTransitive = false
    }

    runtimeOnly(libs.kotlinBuildToolsImpl) {
        isTransitive = false
    }
    runtimeOnly(libs.kotlinToolingCore) {
        isTransitive = false
    }
    runtimeOnly(libs.kotlinScriptingJvm) {
        isTransitive = false
    }
    runtimeOnly(libs.kotlinCompilerRunner) {
        isTransitive = false
    }

    testImplementation(projects.buildCacheCore)
    testImplementation(projects.buildCacheHttp)
    testImplementation(projects.jacoco)
    testImplementation(projects.platformJvm)
    testImplementation(projects.versionControl)
    testImplementation(testFixtures(projects.core))
    testImplementation(testFixtures(projects.hashing))
    testImplementation(libs.ant)
    testImplementation(libs.jspecify)
    testImplementation(testLibs.mockitoCore)
    testImplementation(testLibs.mockitoKotlin)
    testImplementation(testLibs.archunit)
    testImplementation(libs.kotlinxCoroutinesJvm)
    testImplementation(testLibs.awaitility)
    testImplementation(testLibs.hamcrest)
    testImplementation(testLibs.junit5JupiterApi)
    testImplementation(testLibs.awaitilityCore)
    testImplementation(testLibs.kotlinTest)

    integTestRuntimeOnly(projects.buildInit)
    integTestImplementation(projects.internalTesting)
    integTestImplementation(projects.languageGroovy) {
        because("ClassBytesRepositoryTest makes use of Groovydoc task.")
    }
    integTestImplementation(projects.wrapperPlugin) {
        because("ClassBytesRepositoryTest makes use of Wrapper task.")
    }
    integTestImplementation(testLibs.mockitoKotlin)
    integTestImplementation(testLibs.spock)

    testRuntimeOnly(projects.buildInit)
    testRuntimeOnly(projects.distributionsNative) {
        because("SimplifiedKotlinScriptEvaluator reads default imports from the distribution (default-imports.txt).")
    }
    testRuntimeOnly(testLibs.jacksonKotlin)

    testFixturesImplementation(projects.baseServices)
    testFixturesImplementation(projects.core)
    testFixturesImplementation(projects.resources)
    testFixturesImplementation(projects.internalTesting)
    testFixturesImplementation(projects.serviceRegistryBuilder)

    testFixturesImplementation(testFixtures(projects.core))
    testFixturesImplementation(testFixtures(projects.hashing))
    testFixturesImplementation(testFixtures(projects.buildOperations))

    testFixturesImplementation(testLibs.junit)
    testFixturesImplementation(testLibs.mockitoKotlin)
    testFixturesImplementation(testLibs.mockitoCore)

    integTestDistributionRuntimeOnly(projects.distributionsBasics)

    testFixturesApi(projects.buildProcessServices)
    testFixturesApi(projects.classloaders)
    testFixturesApi(projects.coreApi)
    testFixturesApi(projects.internalDistributionTesting)
    testFixturesApi(projects.internalIntegTesting)
    testFixturesApi(projects.stdlibJavaExtensions)
    testFixturesApi(projects.unitTestFixtures)
    testFixturesApi(libs.kotlinCompilerEmbeddable)
    testFixturesApi(testLibs.hamcrest)

    testFixturesRuntimeOnly(projects.kotlinDslToolingBuilders)
    testFixturesRuntimeOnly(testLibs.jacksonKotlin)

}

gradleModule {
    // Do not publish into the Gradle API ABI JAR
    publicApiStubs = false

    computedRuntimes {
        // Auto-generated by `:checkTargetRuntimes --fix`
        client = true
        daemon = true
    }
}

// Relocate kotlin-metadata-jvm
configurations.compileOnly {
    extendsFrom(configurations.shadow)
}
configurations.testImplementation {
    extendsFrom(configurations.shadow)
}
tasks.shadowJar {
    archiveClassifier = ""
    configurations = project.configurations.shadow.map { setOf(it) }
    relocate("kotlin.metadata", "org.gradle.kotlin.dsl.internal.relocated.kotlin.metadata")
    relocate("kotlinx.metadata", "org.gradle.kotlin.dsl.internal.relocated.kotlinx.metadata")

    duplicatesStrategy = DuplicatesStrategy.EXCLUDE

    mergeServiceFiles()
    filesMatching("META-INF/services/**") {
        duplicatesStrategy = DuplicatesStrategy.INCLUDE
    }

    exclude("META-INF/kotlin-metadata-jvm.kotlin_module")
    exclude("META-INF/kotlin-metadata.kotlin_module")
    exclude("META-INF/metadata.jvm.kotlin_module")
    exclude("META-INF/metadata.kotlin_module")
}
val beforeShadowClassifier = "before-shadow"
tasks.jar {
    archiveClassifier = beforeShadowClassifier
}
tasks.assemble {
    dependsOn(tasks.shadowJar)
}
// Replace the standard jar with the one built by 'shadowJar' in both api and runtime variants
configurations.apiElements {
    outgoing.artifacts.removeIf { it.classifier == beforeShadowClassifier && it.extension == "jar" }
    outgoing.artifact(tasks.shadowJar) {
        builtBy(tasks.shadowJar)
    }
}
configurations.runtimeElements {
    outgoing.artifacts.removeIf { it.classifier == beforeShadowClassifier && it.extension == "jar" }
    outgoing.artifact(tasks.shadowJar) {
        builtBy(tasks.shadowJar)
    }
}
// Restore Kotlin's friendPath so tests and fixtures can access internals
tasks.compileTestKotlin {
    friendPaths.from(tasks.shadowJar)
}
tasks.compileTestFixturesKotlin {
    friendPaths.from(tasks.shadowJar)
}
// Remove spurious configuration from shadow plugin to resolve ambiguity building the distribution
// It seems to win over runtimeElements where it should not
configurations.remove(configurations.shadowRuntimeElements.get())

testFilesCleanup.reportOnly = true

strictCompile {
    ignoreDeprecations()
}
