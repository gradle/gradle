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

import gradlebuild.configureAsRuntimeJarClasspath
import gradlebuild.xdl.CheckXdlStableContractCoverage
import gradlebuild.xdl.XDL_GROUP
import gradlebuild.xdl.xdlStableContractConsumerVariant
import org.gradle.api.artifacts.component.ModuleComponentIdentifier
import org.gradle.api.artifacts.component.ProjectComponentIdentifier

/**
 * Registers `checkXdlStableContractCoverage`, the coverage check of `@StableContract` (see
 * [CheckXdlStableContractCoverage]), which `codeQuality` runs.
 *
 * The consumers are the projects that the build script of the project lists in `xdlStableContractConsumers`, each of
 * which applies `gradlebuild.xdl-stable-contract-consumer`. The providers are the jars of the `org.gradle.xdl` modules
 * of the `libs` catalog but those of `notProviders`, and of the `org.gradle.xdl` modules they depend on, resolved with
 * the platform of the distribution as a classpath of this build resolves them, with the test fixtures of each module
 * that publishes them.
 */

plugins {
    base
}

val consumerScope = configurations.dependencyScope("xdlStableContractConsumers") {
    description = "The projects whose references to the XDL toolkit the coverage check of @StableContract reads"
}
val consumerVariants = configurations.resolvable("xdlStableContractConsumerVariants") {
    description = "Resolves the classes and the sources of the consumers of the coverage check of @StableContract"
    extendsFrom(consumerScope.get())
    isTransitive = false
    attributes { xdlStableContractConsumerVariant(objects) }
}

val libs = versionCatalogs.named("libs")
// The tool of the check, and the archive of the Claude Code plugin xdl-lang, which holds no class.
val notProviders = setOf("xdl-stable-contract", "xdl-lang")
val toolkitModules = libs.libraryAliases.map { libs.findLibrary(it).get().get() }.filter {
    it.module.group == XDL_GROUP && it.module.name !in notProviders
}

val providerScope = configurations.dependencyScope("xdlStableContractProviders") {
    description = "The modules of the XDL toolkit that the coverage check of @StableContract reads"
}
val providerClasspath = configurations.resolvable("xdlStableContractProviderJars") {
    description = "Resolves the jars of the modules of the XDL toolkit for the coverage check of @StableContract"
    extendsFrom(providerScope.get())
    configureAsRuntimeJarClasspath(objects)
}
val providerTestFixturesScope = configurations.dependencyScope("xdlStableContractProviderTestFixtures") {
    description = "The test fixtures of the modules of the XDL toolkit that the coverage check of @StableContract reads"
}
val providerTestFixturesClasspath = configurations.resolvable("xdlStableContractProviderTestFixtureJars") {
    description = "Resolves the test fixtures of the modules of the XDL toolkit for the coverage check of @StableContract"
    extendsFrom(providerTestFixturesScope.get())
    isTransitive = false
    configureAsRuntimeJarClasspath(objects)
}

val toolScope = configurations.dependencyScope("xdlStableContractTool") {
    description = "The tool of the coverage check of @StableContract"
}
// Deliberate: no platform of the distribution, which would raise kotlin-metadata-jvm and kotlin-stdlib to the Kotlin of
// this build. The tool reads the Kotlin metadata of the toolkit with the version that the toolkit was compiled with.
val toolRuntimeClasspath = configurations.resolvable("xdlStableContractToolClasspath") {
    description = "Resolves the classpath of the tool of the coverage check of @StableContract"
    extendsFrom(toolScope.get())
    configureAsRuntimeJarClasspath(objects)
}

dependencies {
    toolkitModules.forEach { module ->
        add(providerScope.name, module)
        add(providerTestFixturesScope.name, testFixtures(module))
    }
    add(providerScope.name, platform(project(":distributions-dependencies")))
    add(toolScope.name, libs.findLibrary("xdlStableContract").get())
}

val checkXdlStableContractCoverage = tasks.register<CheckXdlStableContractCoverage>("checkXdlStableContractCoverage") {
    group = "verification"
    description = "Checks that every declaration of the XDL toolkit that the XDL projects reference carries @StableContract, " +
        "and that every @StableContract declaration is referenced"
    consumers(consumerVariants.get().incoming.artifacts)
    // A build of this repository that includes a checkout of the XDL repository with `--include-build` takes a project
    // of that build in place of each `org.gradle.xdl` module. On this classpath, only a module of the toolkit is a
    // project of another build.
    providers(providerClasspath.get().incoming.artifactView {
        componentFilter {
            it is ModuleComponentIdentifier && it.group == XDL_GROUP ||
                it is ProjectComponentIdentifier && it.build.buildPath != ":"
        }
    }.artifacts)
    // A module that publishes no test fixtures has no variant with their capability.
    providers(providerTestFixturesClasspath.get().incoming.artifactView { lenient(true) }.artifacts)
    toolClasspath.from(toolRuntimeClasspath)
    report = layout.buildDirectory.file("xdl-stable-contract/references.tsv")
}

pluginManager.withPlugin("gradlebuild.code-quality") {
    tasks.named("codeQuality") {
        dependsOn(checkXdlStableContractCoverage)
    }
}
