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
    implementation(projects.time)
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
    runtimeOnly(libs.kotlinScriptingJvm) {
        isTransitive = false
    }
    runtimeOnly(libs.kotlinCompilerRunner) {
        isTransitive = false
    }

    testImplementation(projects.buildCacheHttp)
    testImplementation(projects.buildCacheLocal)
    testImplementation(projects.buildInit)
    testImplementation(projects.jacoco)
    testImplementation(projects.platformJvm)
    testImplementation(projects.versionControl)
    testImplementation(testFixtures(projects.core))
    testImplementation(libs.ant)
    testImplementation(testLibs.mockitoCore)
    testImplementation(testLibs.mockitoKotlin)
    testImplementation(testLibs.jacksonKotlin)
    testImplementation(testLibs.archunit)
    testImplementation(libs.kotlinxCoroutinesJvm)
    testImplementation(testLibs.awaitility)
    testImplementation(testLibs.kotlinTestJunit)

    integTestImplementation(projects.buildOption) {
        because("KotlinSettingsScriptIntegrationTest makes uses of FeatureFlag")
    }
    integTestImplementation(projects.languageGroovy) {
        because("ClassBytesRepositoryTest makes use of Groovydoc task.")
    }
    integTestImplementation(projects.internalTesting)
    integTestImplementation(projects.wrapperPlugin) {
        because("ClassBytesRepositoryTest makes use of Wrapper task.")
    }
    integTestImplementation(testLibs.mockitoKotlin)

    testRuntimeOnly(projects.distributionsNative) {
        because("SimplifiedKotlinScriptEvaluator reads default imports from the distribution (default-imports.txt).")
    }

    testFixturesImplementation(projects.baseServices)
    testFixturesImplementation(projects.coreApi)
    testFixturesImplementation(projects.core)
    testFixturesImplementation(projects.fileTemp)
    testFixturesImplementation(projects.resources)
    testFixturesImplementation(projects.kotlinDslToolingBuilders)
    testFixturesImplementation(projects.testKit)
    testFixturesImplementation(projects.internalTesting)
    testFixturesImplementation(projects.internalIntegTesting)
    testFixturesImplementation(projects.unitTestFixtures)
    testFixturesImplementation(projects.serviceRegistryImpl)
    testFixturesImplementation(projects.time)

    testFixturesImplementation(testFixtures(projects.core))
    testFixturesImplementation(testFixtures(projects.hashing))
    testFixturesImplementation(testFixtures(projects.buildOperations))
    testFixturesImplementation(testFixtures(projects.persistentCache))

    testFixturesImplementation(libs.kotlinCompilerEmbeddable)

    testFixturesImplementation(testLibs.junit)
    testFixturesImplementation(testLibs.mockitoKotlin)
    testFixturesImplementation(testLibs.jacksonKotlin)
    testFixturesImplementation(libs.asm)

    integTestDistributionRuntimeOnly(projects.distributionsBasics)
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

// Required to use @MustUseReturnValues and @IgnorableReturnValue with Kotlin language versions before 2.5.
// TODO: remove once Gradle is built with language version 2.5, which enables the checker by default, see https://github.com/gradle/gradle/issues/40190
tasks.compileKotlin {
    compilerOptions.freeCompilerArgs.add("-Xreturn-value-checker=check")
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
