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
 * The defaults rules of a build's settings and of its projects (`docs/specs/composable-defaults-spec.md` §2), over the
 * project root `fixtureProject` of [PluginFixture]. The fixture's project reaction prints the `name` it reads.
 */
class DefaultsFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    fun writeSettings(dir: File, repoUri: String, defaultsBlock: String) {
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${PluginFixture.PLUGIN_ID}", version "1.0" }
              ]
              $defaultsBlock
              include ["app"]
            }
            """.trimIndent()
        )
    }

    test("a settings-level default fills a required project property the build script omits") {
        val dir = tempdir()
        writeSettings(dir, PluginFixture.installReactionPluginRepo(dir), "defaults [ fixtureProject { name \"defaulted\" } ]")
        File(dir, "app").mkdir()
        File(dir, "app/build.gradle.xdl").writeText("fixtureProject {\n}\n")

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "xdl-project-reaction-name=defaulted"
    }

    test("a project value overrides a settings-level default") {
        val dir = tempdir()
        writeSettings(dir, PluginFixture.installReactionPluginRepo(dir), "defaults [ fixtureProject { name \"defaulted\" } ]")
        File(dir, "app").mkdir()
        File(dir, "app/build.gradle.xdl").writeText("fixtureProject {\n  name \"explicit\"\n}\n")

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "xdl-project-reaction-name=explicit"
    }

    test("a project-layer default (build.gradle.xdl defaults block) fills a property the body omits") {
        val dir = tempdir()
        writeSettings(dir, PluginFixture.installReactionPluginRepoWithProjectDefaults(dir), "")
        File(dir, "app").mkdir()
        // The project root of the fixture's plugin carries `Defaults` (`PluginFixture.PROJECT_DEFAULTS_SCHEMA`).
        File(dir, "app/build.gradle.xdl").writeText(
            "fixtureProject {\n  defaults [ fixtureProject { name \"from-project\" } ]\n}\n"
        )

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "xdl-project-reaction-name=from-project"
    }

    test("a project-layer default overrides a settings-layer default (project > settings)") {
        val dir = tempdir()
        writeSettings(dir, PluginFixture.installReactionPluginRepoWithProjectDefaults(dir), "defaults [ fixtureProject { name \"from-settings\" } ]")
        File(dir, "app").mkdir()
        File(dir, "app/build.gradle.xdl").writeText(
            "fixtureProject {\n  defaults [ fixtureProject { name \"from-project\" } ]\n}\n"
        )

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "xdl-project-reaction-name=from-project"
    }

    test("a project that declares its OWN default still inherits a settings default for a property it doesn't touch") {
        val dir = tempdir()
        writeSettings(dir, PluginFixture.installReactionPluginRepoWithProjectDefaults(dir), "defaults [ fixtureProject { name \"from-settings\" } ]")
        File(dir, "app").mkdir()
        // The test asserts that the fold of the project's rules keeps the settings rule for `name` (see
        // `XdlBuildState.buildContributions`).
        File(dir, "app/build.gradle.xdl").writeText(
            "fixtureProject {\n  defaults [ fixtureProject { greeting \"hi\" } ]\n}\n"
        )

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "xdl-project-reaction-name=from-settings"
    }

    test("a malformed project-layer default fails the build located in the project file") {
        val dir = tempdir()
        writeSettings(dir, PluginFixture.installReactionPluginRepoWithProjectDefaults(dir), "")
        File(dir, "app").mkdir()
        File(dir, "app/build.gradle.xdl").writeText(
            "fixtureProject {\n  defaults [ fixtureProjectX { name \"x\" } ]\n}\n"
        )

        val result = distribution.runner(dir, "help").buildAndFail()

        result.output shouldContain "build.gradle.xdl"
        result.output shouldContain "unknown target 'fixtureProjectX'"
    }

    test("a default targeting an unknown root fails the build at settings time") {
        val dir = tempdir()
        writeSettings(dir, PluginFixture.installReactionPluginRepo(dir), "defaults [ fixtureProjectX { name \"x\" } ]")
        File(dir, "app").mkdir()
        File(dir, "app/build.gradle.xdl").writeText("fixtureProject {\n  name \"hello\"\n}\n")

        val result = distribution.runner(dir, "help").buildAndFail()

        result.output shouldContain "unknown target 'fixtureProjectX'"
    }
})
