/*
 * Copyright 2026 the original author or authors.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

plugins {
    id("gradlebuild.internal.kotlin")
    id("application")
    id("gradlebuild.xdl-stable-contract-consumer")
}

description = "The xdl-gradle-sync program, which syncs a Gradle build over the Tooling API for the XDL language server and writes the manifest of its schema universes (prototype)"

application {
    mainClass = "xdl.gradle.sync.MainKt"
    applicationName = "xdl-gradle-sync"
}

dependencies {
    // The models that the build action `CollectMultiverse` reads. The model builders that build them are in the
    // distribution that runs the build, and not on the classpath of this program.
    implementation(projects.xdlToolingModels)
    // `GradleConnector`, through which `sync` runs the build, and `BuildAction`, which `CollectMultiverse` implements.
    implementation(projects.toolingApi)

    implementation(libs.kotlinStdlib)
    // `ManifestWriter` for `sync`, `MultiverseRead` and the universe model for `show` and `gc`, and `ManifestLayout`
    // for the three commands. `UniverseFiles` and the universe model for `CollectMultiverse`, which writes the universe
    // files in the daemon from the classpath of this program.
    implementation(libs.xdlLspManifest)

    // The Tooling API depends on `slf4j-api` with no binding. With no binding, slf4j prints
    // "No SLF4J providers were found" on standard error at each run of the program.
    runtimeOnly(libs.slf4jNop)

    testImplementation(testLibs.kotestRunnerJunit5)
    testImplementation(testLibs.kotestAssertionsCore)
    testImplementation(enforcedPlatform(testLibs.junitBom)) {
        because("kotest asks for JUnit 5.13, above the version this build pins for its test fixtures")
    }

    // The reader of the scenarios of the golden specs, and of the universe files that the specs compare.
    integTestImplementation(libs.snakeyaml)

    // The golden specs sync their builds with the distribution under test, which registers the model builders.
    integTestDistributionRuntimeOnly(projects.distributionsFull)
}

// `ReadmeUsageSpec` compares the usage block of this project's `README.md` with `USAGE`. The README is an input of the
// test task, since an edit of it changes no class file.
abstract class SyncReadme : CommandLineArgumentProvider {
    @get:InputFile
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val readme: RegularFileProperty

    override fun asArguments() = listOf("-DsyncReadme=${readme.get().asFile.absolutePath}")
}

tasks.test {
    jvmArgumentProviders.add(
        objects.newInstance<SyncReadme>().apply {
            readme = layout.projectDirectory.file("README.md")
        }
    )
}

configurations.integTestRuntimeClasspath {
    // `slf4j-nop` would bind the slf4j of the test JVM, and the fixtures of the integration tests need Gradle's own
    // binding, which the distribution under test provides.
    exclude(group = "org.slf4j", module = "slf4j-nop")
}
