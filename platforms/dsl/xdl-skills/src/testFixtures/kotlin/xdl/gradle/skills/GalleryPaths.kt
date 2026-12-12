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

@file:Suppress("MatchingDeclarationName") // The file keeps the name of its XDL source, `GalleryPaths.kt`.

package xdl.gradle.skills

import java.io.File

/**
 * The locations of the Gradle skills' galleries and of the fixture builds of the behavior-eval harness, under the
 * `skillsRoot` and `evalsRoot` system properties. They are files of this project outside every source set, which no
 * project dependency reaches.
 *
 * Deliberate: the roots of [all] are derived from the tree, not listed, so that a new skill is covered with no change
 * here. Each skill gives the directories of [galleryDirs]. The enumeration guard of `GalleryValiditySpec` fails on an
 * XDL file under [skillsRoot] or [evalsRoot] that no root of [all] holds.
 */
object Galleries {
    private fun directoryProperty(name: String): File =
        File(System.getProperty(name) ?: error("$name system property not set by the build"))

    /** The root of the Gradle skills' flat raw-skill directories, one per skill. */
    val skillsRoot: File = directoryProperty("skillsRoot")

    /** The root of the evals of the skills, which holds the behavior-eval harness and the routing eval. */
    private val evalsRoot: File = directoryProperty("evalsRoot")

    /** The directories of a skill that hold XDL files, its gallery and its eval fixtures. */
    private val galleryDirs = listOf("reference/examples", "evals/files")

    private val extensions = setOf("xdls", "xdl")

    val gradleScripts: File =
        skillsRoot.resolve("xdl-gradle-authoring/reference/examples")

    val pluginAuthoring: File =
        skillsRoot.resolve("xdl-gradle-plugin-authoring/reference/examples")

    /**
     * The root whose markdown files [SkillSchemaFenceSpec] reads. In the flat layout [skillsRoot] holds only the two
     * Gradle skills (the base `xdl-authoring` comes from the archive, not the source tree), so a sweep under it spans
     * exactly those two skills.
     */
    val gradleSkills: File = skillsRoot

    /** The fixture builds of the behavior-eval harness, which [all] adds to its derived roots. No skill holds them. */
    private val harnessFixtures: File = evalsRoot.resolve("evals-harness/fixtures")

    /** The gallery and fixture roots that exist, in an order that does not change from run to run. */
    val all: List<File> =
        ((skillsRoot.listFiles() ?: emptyArray()).sortedBy { it.name }
            .flatMap { skill -> galleryDirs.map(skill::resolve) } + harnessFixtures)
            .filter { it.isDirectory }

    fun files(dir: File, ext: String): List<File> =
        dir.walkTopDown().filter { it.isFile && it.extension == ext }.sortedBy { it.path }.toList()

    /** The sweep of the enumeration guard, which compares it with the XDL files of [all]. */
    fun allSkillFiles(): List<File> =
        listOf(skillsRoot, evalsRoot)
            .flatMap { root -> root.walkTopDown().filter { it.isFile && it.extension in extensions } }
            .sortedBy { it.path }

    /**
     * The label of [file] in a test.
     *
     * Deliberate: it is the path under [skillsRoot] or [evalsRoot], not the file name. Two roots of [all] can hold
     * files of one name.
     */
    fun label(file: File): String =
        file.relativeTo(if (file.startsWith(evalsRoot)) evalsRoot else skillsRoot).path
            .ifEmpty { file.name }
}
