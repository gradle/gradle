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

package xdl.gradle.provider

import io.kotest.core.spec.style.FunSpec
import io.kotest.engine.spec.tempdir
import io.kotest.matchers.string.shouldContain
import java.io.File

/**
 * The evaluation of a settings file that applies no plugin (`platforms/dsl/docs/xdl/gradle-scripting-language.md`
 * §4.5), and its binding onto Gradle's `Settings`, in a build that [DistributionUnderTest] runs.
 */
class SettingsApplyFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest() // shared by the tests, which then reuse one daemon

    test("include entries in settings.gradle.xdl become Gradle projects") {
        val dir = tempdir()
        File(dir, "app").mkdir()
        File(dir, "lib").mkdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              include ["app", "lib"]
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "projects").build()

        result.output shouldContain "Project ':app'"
        result.output shouldContain "Project ':lib'"
    }

    test("rootProject.name in settings.gradle.xdl renames the root project") {
        val dir = tempdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              rootProject {
                name "renamed-root"
              }
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "projects").build()

        result.output shouldContain "Root project 'renamed-root'"
    }

    test("a settings-level `RootProject` default supplies an explicitly-given empty rootProject's name") {
        // `rootProject {}` omits the required `name`, which a rule headed by the record `RootProject` gives
        // (`docs/specs/defaults-as-typed-data.md` §3.1). The test asserts that the first pass does not fail on it
        // (`Evaluator.evaluateSelectingNested` in `:xdl-eval`).
        val dir = tempdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              defaults [
                RootProject { name "root" }
              ]
              rootProject {}
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "projects").build()

        result.output shouldContain "Root project 'root'"
    }

    test("a qualified settings head resolves in both passes and keeps its own defaults") {
        // The head is the qualified block name of the settings root (`docs/specs/root-block-names.md` §1.3).
        val dir = tempdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            xdl.gradle.bootstrap.settings {
              defaults [
                RootProject { name "qualified-root" }
              ]
              rootProject {}
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "projects").build()

        result.output shouldContain "Root project 'qualified-root'"
    }

    test("dependencyResolutionManagement.repositories serve project dependency resolution") {
        val dir = tempdir()
        // A Maven repository in the build's directory, with one empty artifact.
        val module = File(dir, "test-repo/org/test/thing/1.0").apply { mkdirs() }
        File(module, "thing-1.0.pom").writeText(
            """
            <project xmlns="http://maven.apache.org/POM/4.0.0">
              <modelVersion>4.0.0</modelVersion>
              <groupId>org.test</groupId>
              <artifactId>thing</artifactId>
              <version>1.0</version>
            </project>
            """.trimIndent()
        )
        File(module, "thing-1.0.jar").writeBytes(ByteArray(0))
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              dependencyResolutionManagement {
                repositories ["${File(dir, "test-repo").toURI()}"]
              }
            }
            """.trimIndent()
        )
        // A Groovy build script that declares no repository, so that the repositories of the settings serve it
        // (Gradle's default `RepositoriesMode.PREFER_PROJECT`).
        File(dir, "build.gradle").writeText(
            """
            configurations { probe }
            dependencies { probe "org.test:thing:1.0" }
            tasks.register("resolveProbe") {
                def probe = configurations.probe
                doLast { println("resolved-probe: " + probe.files*.name) }
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "resolveProbe").build()

        result.output shouldContain "resolved-probe: [thing-1.0.jar]"
    }

    test("an eval error fails the build at the .xdl file's line:column, not 'config'") {
        val dir = tempdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              foo 1
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "help").buildAndFail()

        result.output shouldContain "settings.gradle.xdl:2:3"
        result.output shouldContain "foo"
    }

    test("a parse error fails the build at the .xdl file's line:column") {
        val dir = tempdir()
        // A `:` after a property name in a record body, a parse error.
        File(dir, "settings.gradle.xdl").writeText("settings {\n  include: [\"x\"]\n}\n")

        val result = distribution.runner(dir, "help").buildAndFail()

        result.output shouldContain "settings.gradle.xdl:2:"
    }

    test("a build without settings.gradle.xdl is untouched by the harness") {
        val dir = tempdir()
        distribution.runner(dir, "help").build()
    }
})
