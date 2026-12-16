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
import io.kotest.matchers.string.shouldNotContain
import java.io.File

/**
 * The fixtures of the other functional specs in a Gradle distribution that carries this module, where gradle/gradle's
 * `ScriptingLanguages` routes a `.gradle.xdl` script to `XdlScriptPluginFactory`. Each test runs with no init script,
 * and repeats a fixture of a test of another spec.
 *
 * The distribution is the one under test of the integration test task that runs the spec ([DistributionUnderTest]).
 */
class RoutedDistroFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    fun runner(projectDir: File, vararg args: String): DistributionUnderTest.Runner =
        distribution.runner(projectDir, *args)

    fun writeFullFixture(dir: File) {
        val repoUri = PluginFixture.installReactionPluginRepo(dir)
        File(dir, "app").mkdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri", :mavenCentral]
              }
              plugins [
                { id "${PluginFixture.PLUGIN_ID}", version "1.0" }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
        File(dir, "app/build.gradle.xdl").writeText(
            """
            fixtureProject {
              name "hello"
            }
            """.trimIndent()
        )
    }

    test("the routed flow matches the harness: plugins, both reaction contexts, include") {
        val dir = tempdir()
        writeFullFixture(dir)

        val result = runner(dir, "help").build()

        result.output shouldContain PluginFixture.APPLIED_MARKER
        result.output shouldContain "xdl-reaction-include=[app]"
        result.output shouldContain "xdl-project-reaction-name=hello"
    }

    test("composable user-defaults compose a list across an authority-ordered plugin chain through the real distro") {
        // The twin of the first test of the context "composable user defaults, end to end" of
        // `PluginDefaultsFunctionalSpec`.
        val dir = tempdir()
        val repoUri = PluginDefaultsFixture.installRepo(dir)
        File(dir, "app").mkdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${PluginDefaultsFixture.BASE_ID}", version "1.0" },
                { id "${PluginDefaultsFixture.TAGA_ID}", version "1.0" },
                { id "${PluginDefaultsFixture.TAGB_ID}", version "1.0" }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
        File(dir, "app/build.gradle.xdl").writeText(
            """
            fixtureProject {
              name "hello"
            }
            """.trimIndent()
        )

        val result = runner(dir, "help").build()

        result.output shouldContain "xdl-project-reaction-tags=[from-a, from-b]"
    }

    test("the routed flow is configuration-cache clean") {
        val dir = tempdir()
        writeFullFixture(dir)

        val first = runner(dir, "help", "--configuration-cache").build()
        first.output shouldContain "Configuration cache entry stored"

        val second = runner(dir, "help", "--configuration-cache").build()
        second.output shouldContain "Configuration cache entry reused"
        second.output shouldNotContain "xdl-project-reaction-name"
    }

    test("schemas shared across dependency jars dispatch trait-bound reactions through the routed flow") {
        // The twin of `SchemaSharingFunctionalSpec`, under the classloaders of a routed build (`RoutedHost`). The
        // trait's facade and the reactions are in two jars. See `ReactionDispatcher` in `:xdl-runtime` for the match of
        // a facade by its class.
        val dir = tempdir()
        val repoUri = SchemaSharingFixture.installRepo(dir)
        File(dir, "app").mkdir()
        File(dir, "lib").mkdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${SchemaSharingFixture.PLUGIN_ID}", version "1.0" }
              ]
              include ["app", "lib"]
            }
            """.trimIndent()
        )
        File(dir, "app/build.gradle.xdl").writeText(
            """
            application {
              description "My application."
            }
            """.trimIndent()
        )
        File(dir, "lib/build.gradle.xdl").writeText("library {\n}\n")

        val result = runner(dir, "help").build()

        result.output shouldContain "xdl-component='My application.' in app"
        result.output shouldContain "xdl-application: app"
        result.output shouldContain "xdl-component='My component.' in lib"
        result.output shouldContain "xdl-library: lib"
    }

    test("a project eval error fails the routed build at the file's line:column") {
        val dir = tempdir()
        writeFullFixture(dir)
        File(dir, "app/build.gradle.xdl").writeText(
            """
            fixtureProject {
              nam "hello"
            }
            """.trimIndent()
        )

        val result = runner(dir, "help").buildAndFail()

        // The location names the file by its path, the document name of `XdlProjectConfiguration`.
        result.output shouldContain "app${File.separator}build.gradle.xdl:2:3"
    }

    test("applying a declarative settings plugin from a reaction fails through the routed flow") {
        // The twin of `DeclarativePluginGuardFunctionalSpec`, under the classloaders of a routed build (see
        // `DeclarativePlugins.isDeclarative`).
        val dir = tempdir()
        val repoUri = PluginFixture.installReactionAppliesSecondPluginRepo(dir)
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${PluginFixture.PLUGIN_ID}", version "1.0" }
              ]
            }
            """.trimIndent()
        )

        val result = runner(dir, "help").buildAndFail()

        result.output shouldContain PluginFixture.SECOND_PLUGIN_CLASS
        result.output shouldContain "settings plugins block"
        result.output shouldContain "settings.gradle.xdl:5:"
    }

    test("a project-local plugins block fast-fails through the routed flow") {
        val dir = tempdir()
        File(dir, "app").mkdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              include ["app"]
            }
            """.trimIndent()
        )
        File(dir, "app/build.gradle.xdl").writeText(
            """
            plugins {
              id "com.example.other"
            }
            """.trimIndent()
        )

        val result = runner(dir, "help").buildAndFail()

        result.output shouldContain "build.gradle.xdl:1:1"
        result.output shouldContain "project-local plugins are not supported in v1"
    }
})
