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
import io.kotest.matchers.ints.shouldBeLessThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain

/**
 * The version preflight in the source `SKILL.md` of each Gradle skill: it carries the `@SKILL_VERSION@` placeholder
 * the build stamps (`assembleDistributionSkills`), and a "check the skill version" step that runs before the
 * base-skill requirement. The committed source keeps the placeholder — only the assembled copy is stamped
 * (`DistributionSkillsLayoutSpec` checks the stamp).
 */
class SkillVersionCheckSpec : FunSpec({

    val gradleSkills = listOf("xdl-gradle-authoring", "xdl-gradle-plugin-authoring")

    gradleSkills.forEach { skill ->
        context(skill) {
            val text = Galleries.skillsRoot.resolve("$skill/SKILL.md").readText()

            test("carries the @SKILL_VERSION@ placeholder for the build to stamp") {
                text shouldContain "@SKILL_VERSION@"
            }

            test("documents the version check and its skip switch") {
                text shouldContain "Preflight — check the skill version"
                text shouldContain "XDL_SKILLS_SKIP_VERSION_CHECK"
            }

            test("runs the version check before the base-skill requirement") {
                val versionStep = text.indexOf("Preflight — check the skill version")
                val baseStep = text.indexOf("Preflight — require the base skill")
                withClue("both preflight steps must be present") {
                    (versionStep >= 0 && baseStep >= 0) shouldBe true
                }
                withClue("the version check must come first") {
                    versionStep shouldBeLessThan baseStep
                }
            }

            test("states it is a hard gate that nothing else substitutes for") {
                withClue("the version check must be framed as a hard gate") {
                    text shouldContain "HARD GATE"
                }
                withClue("it must name --print-tools-path and sync as non-substitutes to run before") {
                    text shouldContain "--print-tools-path"
                    text shouldContain "sync"
                }
            }

            test("directs a re-gate when the wrapper version changes") {
                withClue("the skill must tell the agent to re-check after a wrapper change") {
                    text shouldContain "Re-gate after any wrapper change"
                }
                withClue("it must name the wrapper-version command as a trigger") {
                    text shouldContain "gradle wrapper --gradle-version"
                }
            }

            test("clarifies that a pre-stated follow-up is not consent to proceed") {
                withClue("the skill must say a named version / requested follow-up is not 'Proceed anyway'") {
                    text shouldContain "A pre-stated follow-up is not"
                }
            }
        }
    }
})
