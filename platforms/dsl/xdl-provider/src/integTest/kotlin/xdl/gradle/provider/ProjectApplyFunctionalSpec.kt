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
 * The evaluation of a project's `build.gradle.xdl`, in a build whose settings apply the plugin of [PluginFixture]
 * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §7).
 */
class ProjectApplyFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    fun writeSettings(dir: File, repoUri: String) {
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${PluginFixture.PLUGIN_ID}", version "1.0" }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
    }

    test("a build.gradle.xdl evaluates against the plugin-contributed root and its reaction fires") {
        val dir = tempdir()
        writeSettings(dir, PluginFixture.installReactionPluginRepo(dir))
        File(dir, "app").mkdir()
        File(dir, "app/build.gradle.xdl").writeText(
            """
            fixtureProject {
              name "hello"
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "xdl-project-reaction-name=hello"
    }

    test("an eval error in build.gradle.xdl fails at the file's line:column") {
        val dir = tempdir()
        writeSettings(dir, PluginFixture.installReactionPluginRepo(dir))
        File(dir, "app").mkdir()
        File(dir, "app/build.gradle.xdl").writeText(
            """
            fixtureProject {
              nam "hello"
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "help").buildAndFail()

        // The location names the file by its path, the document name of `XdlProjectConfiguration`.
        result.output shouldContain "app${File.separator}build.gradle.xdl:2:3"
    }

    test("a project-local plugins block fast-fails with the v1 constraint message") {
        val dir = tempdir()
        writeSettings(dir, PluginFixture.installReactionPluginRepo(dir))
        File(dir, "app").mkdir()
        File(dir, "app/build.gradle.xdl").writeText(
            """
            plugins {
              id "com.example.other"
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "help").buildAndFail()

        result.output shouldContain "project-local plugins are not supported in v1"
        result.output shouldContain "settings.plugins"
    }
})
