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

package xdl.gradle.skills

import io.kotest.assertions.withClue
import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.collections.shouldContainExactly
import io.kotest.matchers.shouldBe
import java.io.File

// The flat raw skills the distribution ships in tools/skills: the two Gradle skills of this project and the base
// xdl-authoring skill assembled from the xdl-lang archive. No grouping directory, no marketplace or plugin manifests.
private val EXPECTED_SKILLS = listOf("xdl-authoring", "xdl-gradle-authoring", "xdl-gradle-plugin-authoring")

// The marketplace/plugin manifest files that the raw-skills layout must not ship.
private val FORBIDDEN_NAMES = setOf("marketplace.json", "plugin.json")

/**
 * The layout of the assembled `tools/skills` the distribution ships, which `assembleDistributionSkills` writes under
 * the `distributionSkillsRoot` system property. The directory holds exactly the flat raw skills of [EXPECTED_SKILLS],
 * each a directory with a `SKILL.md`, and carries none of the retired marketplace/plugin manifests.
 */
class DistributionSkillsLayoutSpec : FunSpec({

    val skillsRoot = File(
        System.getProperty("distributionSkillsRoot") ?: error("distributionSkillsRoot system property not set by the build"),
    )

    test("tools/skills holds exactly the flat raw skills") {
        val dirs = (skillsRoot.listFiles() ?: emptyArray()).filter { it.isDirectory }.map { it.name }.sorted()
        dirs shouldContainExactly EXPECTED_SKILLS.sorted()
    }

    EXPECTED_SKILLS.forEach { skill ->
        test("$skill is a flat skill directory with a SKILL.md") {
            withClue("expected $skill/SKILL.md under the assembled tools/skills") {
                skillsRoot.resolve("$skill/SKILL.md").isFile shouldBe true
            }
        }
    }

    test("no marketplace or plugin manifests remain anywhere") {
        val offenders = skillsRoot.walkTopDown()
            .filter { it.isFile && it.name in FORBIDDEN_NAMES || it.isDirectory && it.name == ".claude-plugin" }
            .map { it.relativeTo(skillsRoot).path }
            .toList()
        withClue("the raw-skills layout must ship no marketplace.json/plugin.json/.claude-plugin: $offenders") {
            offenders shouldContainExactly emptyList()
        }
    }
})
