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
import io.kotest.matchers.shouldBe
import io.kotest.matchers.string.shouldContain
import io.kotest.matchers.string.shouldNotContain
import java.io.File

/**
 * The implication of the plugins that an applied plugin declares (`docs/specs/presets-spec.md` §15.1), by
 * `applyImpliedPlugins` in `XdlApply.kt`. The consuming build applies P of [ImpliedPluginsFixture], and has Q on its
 * classpath as a dependency of P's jar.
 */
class ImpliedPluginsFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    fun project(dir: File, path: String, body: String) {
        File(dir, path).mkdirs()
        File(dir, "$path/build.gradle.xdl").writeText(body)
    }

    test("applying P implies applying its declared plugin Q — Q's preset resolves and Q is FULLY applied") {
        val dir = tempdir()
        val repoUri = ImpliedPluginsFixture.installRepo(tempdir())
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${ImpliedPluginsFixture.P_ID}", version "1.0" }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
        // The project invokes a preset of Q, which the settings do not request.
        project(dir, "app", "${ImpliedPluginsFixture.Q_PRESET_NAME} {}\n")

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "xdl-impliedq-widget-version=${ImpliedPluginsFixture.Q_WIDGET_VERSION}"
        // Q's marker shows that the build applied Q whole, and not only its presets.
        result.output shouldContain ImpliedPluginsFixture.Q_APPLIED_MARKER
        result.output shouldContain ImpliedPluginsFixture.P_APPLIED_MARKER
        // The text is from the message of the guard against a declarative settings plugin applied late
        // (`installDeclarativePluginGuard` in `XdlApply.kt`).
        result.output shouldNotContain "outside the settings plugins block"
    }

    test("explicitly applying both P and Q is idempotent — Q is not applied twice") {
        val dir = tempdir()
        val repoUri = ImpliedPluginsFixture.installRepo(tempdir())
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${ImpliedPluginsFixture.P_ID}", version "1.0" },
                { id "${ImpliedPluginsFixture.Q_ID}", version "1.0" }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
        project(dir, "app", "${ImpliedPluginsFixture.Q_PRESET_NAME} {}\n")

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "xdl-impliedq-widget-version=${ImpliedPluginsFixture.Q_WIDGET_VERSION}"
        val appliedCount = Regex(Regex.escape(ImpliedPluginsFixture.Q_APPLIED_MARKER)).findAll(result.output).count()
        appliedCount shouldBe 1
    }

    test("a P<->Q implication cycle terminates and surfaces the existing plugin-cycle warning") {
        val dir = tempdir()
        val repoUri = ImpliedPluginsFixture.installCycleRepo(tempdir())
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${ImpliedPluginsFixture.P_ID}", version "1.0" }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
        project(dir, "app", "${ImpliedPluginsFixture.Q_PRESET_NAME} {}\n")

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "plugin dependency cycle"
        result.output shouldContain "xdl-impliedq-widget-version=${ImpliedPluginsFixture.Q_WIDGET_VERSION}"
        result.output shouldNotContain "StackOverflow"
    }

    test("a missing implied plugin descriptor fails the build, naming the implier and the missing id") {
        val dir = tempdir()
        val repoUri = ImpliedPluginsFixture.installMissingRepo(tempdir())
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${ImpliedPluginsFixture.P_ID}", version "1.0" }
              ]
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "help").buildAndFail()

        result.output shouldContain ImpliedPluginsFixture.P_ID
        result.output shouldContain ImpliedPluginsFixture.GHOST_ID
    }

    test("an implied plugin whose implementation class does not load fails the build, naming both") {
        // Q's descriptor names a class that does not load (`ImpliedPluginsFixture.UNLOADABLE_IMPL`). See
        // `loadImpliedPluginClass` in `XdlApply.kt` for why the failure's message is Gradle's.
        val dir = tempdir()
        val repoUri = ImpliedPluginsFixture.installUnloadableRepo(tempdir())
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${ImpliedPluginsFixture.P_ID}", version "1.0" }
              ]
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "help").buildAndFail()

        result.output shouldContain ImpliedPluginsFixture.Q_ID
        result.output shouldContain ImpliedPluginsFixture.UNLOADABLE_IMPL
    }
})
