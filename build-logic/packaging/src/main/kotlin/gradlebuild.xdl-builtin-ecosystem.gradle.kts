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

import gradlebuild.xdl.GenerateXdlCarrierManifests
import gradlebuild.xdl.XdlBuiltinEcosystemExtension
import gradlebuild.xdl.excludeGeneratedXdlSourcesFromChecks
import gradlebuild.xdl.publishGeneratedXdlSources

/**
 * Packs the per-carrier manifests into a distribution ecosystem plugin jar. For every plugin carrier
 * under `src/main/xdl/` (an `.xdl` with a top-level `plugin { }` block) it emits the standard
 * `META-INF/gradle-plugins/<plugin-id>.properties` descriptor: the implementation class binding
 * (synthesized here because these bundled modules don't apply `java-gradle-plugin`). The plugin id
 * is the carrier's file name, so a module declares no ids here. The jar also carries the
 * Kotlin-DSL-extensions opt-out marker (see `NO_KOTLIN_DSL_EXTENSIONS_MARKER`).
 *
 * The module also offers the distribution build its companion modules (variant
 * `distributionCompanionModulesElements`): each plugin id mapped to the ecosystem's PUBLISHED schema
 * library — the `org.gradle:<schemaModule>` artifact core plugin resolution injects into the settings
 * classpath when the plugin is requested, served at the distribution version by the embedded Maven
 * repository (`repo/` in the image). Transitive schema libraries (e.g. the common ecosystem) arrive
 * through the published metadata, so it names only the ecosystem's own library. The distribution
 * merges them into `gradle-runtime-api-info` (see `gradlebuild.distributions`).
 */

plugins {
    java
    id("gradlebuild.xdl-codegen")
}

excludeGeneratedXdlSourcesFromChecks()
publishGeneratedXdlSources()

// Every built-in ecosystem carrier's generated carrier + its reactions reference org.gradle.api.xdl.*
// (Reaction/ReactionScope/BindReaction/PluginDefaults). It is Gradle API in the distribution at runtime,
// so add it compile-only here — once, instead of in every carrier build script — and the plugin jar
// does not bundle a second copy (classloader identity).
dependencies {
    "compileOnly"(project(":xdl-api"))
}

val xdlBuiltinEcosystem = extensions.create<XdlBuiltinEcosystemExtension>("xdlBuiltinEcosystem")
// Every carrier is named `<lib>-plugin` after its published schema library — the artifactId the
// manifest must name (the carrier itself is distribution-only, not published).
xdlBuiltinEcosystem.schemaModules.convention(listOf("gradle-${project.name.removeSuffix("-plugin")}"))

val generatedDir = layout.buildDirectory.dir("generated/xdl-carrier-manifests")

// The carrier's package and class are derived from the plugin id, the same rule the generator's
// `xdlCodegen` applies, so the manifest's implementation-class matches the carrier codegen emits. A
// built-in plugin's id is fully qualified (e.g. `org.gradle.declarative-plugins`), so its carrier
// lands under `org.gradle`.
val writeXdlCarrierManifests = tasks.register<GenerateXdlCarrierManifests>("writeXdlCarrierManifests") {
    description = "Generates the plugin descriptor, built-in-ecosystem marker and companion modules for each plugin carrier in the module"
    group = "build"
    carrierFiles.from(project.fileTree("src/main/xdl") { include("*.xdl") })
    schemaModules = xdlBuiltinEcosystem.schemaModules
    outputDir = generatedDir
    companionModulesFile = layout.buildDirectory.file("generated/xdl-distribution-companion-modules/distribution-companion-modules.properties")
}

sourceSets.main {
    // Only the task's @OutputDirectory goes into the jar, not its companion modules file; the mapped
    // provider still carries the task dependency — no `mapOf("builtBy" to …)`.
    output.dir(writeXdlCarrierManifests.flatMap { it.outputDir })
}

// Consumed by the distribution projects to generate the companion modules manifest of `gradle-runtime-api-info`.
configurations.consumable("distributionCompanionModulesElements") {
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named("gradle-distribution-companion-modules"))
    }
    outgoing.artifact(writeXdlCarrierManifests.flatMap { it.companionModulesFile })
}
