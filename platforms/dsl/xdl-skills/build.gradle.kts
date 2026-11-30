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

import org.gradle.kotlin.dsl.support.serviceOf

plugins {
    id("gradlebuild.internal.kotlin")
    id("gradlebuild.xdl-stable-contract-consumer")
}

description = "The Claude Code plugin of the Gradle XDL skills, xdl-gradle-lang, which the distribution ships in tools/skills with the plugin xdl-lang, the tests that hold the skills to the code, and their evals (prototype)"

// The plugin xdl-lang of the XDL languages, which xdl-gradle-lang layers on, as the archive that XDL publishes: a zip
// with the plugin under the root entry `xdl-lang/`, without the `evals/` of its skill.
val xdlLangPlugin = configurations.dependencyScope("xdlLangPlugin")
val xdlLangPluginArchive = configurations.resolvable("xdlLangPluginArchive") {
    extendsFrom(xdlLangPlugin.get())
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
        attribute(Usage.USAGE_ATTRIBUTE, objects.named("xdl-skill-plugin"))
    }
}

dependencies {
    // `Galleries`, the locations of the files that the specs read, which the unit and the integration tests share.
    testFixturesImplementation(libs.kotlinStdlib)

    // The parsers, the registry build and `XdlsDocResolver`, which the specs run on the gallery files. The fence guard
    // parses the schema fences of the skills' markdown too.
    testImplementation(libs.xdlData)
    testImplementation(libs.xdlEval)
    testImplementation(libs.xdlSchema)
    testImplementation(libs.xdlText)
    // `BootstrapSchemas`, the bootstrap schema that the plugin gallery's schema imports and that the fence guard
    // compares the skills' mirrors with.
    testImplementation(projects.xdlRuntime)
    // `Codegen.generate`, whose output the plugin gallery's generated facades equal.
    testImplementation(projects.xdlPlugins)

    // The JSON parser of `AgentPluginManifestSpec`, which reads the plugin manifests and `marketplace.json`.
    testImplementation(libs.gson)

    testImplementation(testLibs.kotestRunnerJunit5)
    testImplementation(testLibs.kotestAssertionsCore)
    testImplementation(enforcedPlatform(testLibs.junitBom)) {
        because("kotest asks for JUnit 5.13, above the version this build pins for its test fixtures")
    }

    // `ManifestLayout`, which names the directory where a sync writes its manifest.
    integTestImplementation(libs.xdlLspManifest)

    // `GalleryEndToEndSpec` runs the Gradle of the distribution under test and the programs of its tools/bin.
    integTestDistributionRuntimeOnly(projects.distributionsFull)

    xdlLangPlugin(libs.xdlLang)
}

// The specs read the plugin and the fixture builds of the behavior evals as files of this project, outside every source
// set. The directories are inputs of the test tasks, so that an edit of a gallery file runs the specs again. The specs
// read the layout and the content of the trees, not where the checkout is.
abstract class SkillTreeDirectories : CommandLineArgumentProvider {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val skills: DirectoryProperty

    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val evals: DirectoryProperty

    override fun asArguments() = listOf(
        "-DskillsRoot=${skills.get().asFile.absolutePath}",
        "-DevalsRoot=${evals.get().asFile.absolutePath}",
    )
}

val skillsDir = layout.projectDirectory.dir("src/main/skills")
val evalsDir = layout.projectDirectory.dir("src/evals")

tasks.withType<Test>().configureEach {
    jvmArgumentProviders.add(
        objects.newInstance<SkillTreeDirectories>().apply {
            skills = skillsDir
            evals = evalsDir
        }
    )
}

// region The skills of the distribution
// The marketplace of tools/skills: the marketplace file and xdl-gradle-lang of `src/main/skills`, and xdl-lang unpacked
// from its archive. The marketplace file lists both plugins, so xdl-gradle-lang resolves its dependency on xdl-lang in
// its own marketplace.
val assembleDistributionSkills = tasks.register<Sync>("assembleDistributionSkills") {
    description = "Assembles the agent skills of the distribution's tools directory (tools/skills)"
    into(layout.buildDirectory.dir("distribution-skills"))
    from(skillsDir) {
        // The `evals/` of each skill hold the expected answers of the behavior evals, which the archive of xdl-lang
        // leaves out too.
        exclude("*/skills/*/evals")
    }
    val archives = project.serviceOf<ArchiveOperations>()
    from(xdlLangPluginArchive.flatMap { it.elements }.map { archive -> archive.map { archives.zipTree(it.asFile) } })
}

// Consumed by the distribution projects to assemble tools/skills.
configurations.consumable("distributionSkillsElements") {
    attributes {
        attribute(Category.CATEGORY_ATTRIBUTE, objects.named("gradle-distribution-skills"))
    }
    outgoing.artifact(layout.buildDirectory.dir("distribution-skills")) {
        builtBy(assembleDistributionSkills)
    }
}

// `AgentPluginManifestSpec` reads the manifests of the assembled directory, since the marketplace file names
// `./xdl-lang`, which only that directory holds.
abstract class DistributionSkillsDirectory : CommandLineArgumentProvider {
    @get:InputDirectory
    @get:PathSensitive(PathSensitivity.RELATIVE)
    abstract val skills: DirectoryProperty

    override fun asArguments() = listOf("-DdistributionSkillsRoot=${skills.get().asFile.absolutePath}")
}

tasks.test {
    dependsOn(assembleDistributionSkills)
    jvmArgumentProviders.add(
        objects.newInstance<DistributionSkillsDirectory>().apply {
            skills = layout.buildDirectory.dir("distribution-skills")
        }
    )
}
// endregion

// region Skill evals
// Deliberate: `check` does not depend on these tasks. Each runs a Python harness that drives the `claude` CLI. A run
// costs model usage and time, and its results vary from run to run.
//
// A task fails on an error of its harness, such as an absent `claude` or no eval graded, and never on an eval
// score. The tasks run `claude` and `python3` from the `PATH` of the Gradle daemon. They pass the harnesses the plugin
// xdl-lang that tools/skills ships, with `--xdl-lang`.

val xdlLangDir = layout.buildDirectory.dir("distribution-skills/xdl-lang")
val runEvalsScript = evalsDir.file("evals-harness/run_evals.py")
val routeEvalScript = evalsDir.file("trigger-evals/route_eval.py")

val behaviorEvals = tasks.register<Exec>("behaviorEvals") {
    group = "verification"
    description = "Run the behavior evals of the two Gradle skills, with the three skills installed (evals-harness/run_evals.py)."
    workingDir = layout.projectDirectory.asFile
    commandLine("python3", runEvalsScript.asFile.absolutePath, "--skill", "all", "--xdl-lang", xdlLangDir.get().asFile.absolutePath)
    dependsOn(assembleDistributionSkills)
    // The distribution under test, whose tools/bin holds the programs that the tooling and fixture evals run.
    //
    // Deliberate: `XDL_DISTRO` is set in `doFirst`, after the installation is built, from a file collection of this
    // task's configuration, so that no task action captures an object of this script.
    val distribution = files(configurations.named("integTestDistributionRuntimeClasspath"))
    dependsOn(distribution)
    doFirst {
        environment("XDL_DISTRO", distribution.singleFile.absolutePath)
    }
    outputs.upToDateWhen { false }
}

val routeEvals = tasks.register<Exec>("routeEvals") {
    group = "verification"
    description = "Run the routing (triggering) evals of the three skills (trigger-evals/route_eval.py)."
    workingDir = layout.projectDirectory.asFile
    commandLine("python3", routeEvalScript.asFile.absolutePath, "--xdl-lang", xdlLangDir.get().asFile.absolutePath)
    dependsOn(assembleDistributionSkills)
    outputs.upToDateWhen { false }
}

tasks.register("skillEvals") {
    group = "verification"
    description = "Run the evals of the three skills (behavior + routing). Manual — NOT part of `check`."
    dependsOn(behaviorEvals, routeEvals)
}
// endregion

// region Trigger-eval drift guard
// `generate.py --check` fails when a skill's `trigger-eval.json` differs from what the script writes from
// `routing-matrix.json`. `check` depends on it, since it reads only these files and runs no model. It runs
// `python3` from the `PATH` of the Gradle daemon.

val checkTriggerEvals = tasks.register<Exec>("checkTriggerEvals") {
    group = "verification"
    description = "Verify each skill's trigger-eval.json matches routing-matrix.json (generate.py --check)."
    workingDir = layout.projectDirectory.asFile
    val triggerEvals = evalsDir.dir("trigger-evals")
    commandLine("python3", triggerEvals.file("generate.py").asFile.absolutePath, "--check")
    inputs.file(triggerEvals.file("routing-matrix.json")).withPropertyName("routingMatrix")
    inputs.file(triggerEvals.file("generate.py")).withPropertyName("generator")
    val gradleSkills = skillsDir.dir("xdl-gradle-lang/skills")
    inputs.files(
        triggerEvals.file("xdl-authoring.trigger-eval.json"),
        gradleSkills.file("xdl-gradle-authoring/evals/trigger-eval.json"),
        gradleSkills.file("xdl-gradle-plugin-authoring/evals/trigger-eval.json"),
    ).withPropertyName("triggerEvals")
}
tasks.named("check") { dependsOn(checkTriggerEvals) }
// endregion
