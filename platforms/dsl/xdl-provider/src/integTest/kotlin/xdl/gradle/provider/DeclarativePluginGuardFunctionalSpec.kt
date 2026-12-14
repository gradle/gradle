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
 * The guard against a declarative settings plugin that a build applies after the `plugins` block of its settings
 * (`installDeclarativePluginGuard` in `XdlApply.kt`, [org.gradle.xdl.provider.DeclarativePlugins.isDeclarative]).
 * Each test asserts that the build fails at the block, naming the plugin.
 */
class DeclarativePluginGuardFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    fun lateApplyFailsAtThePluginsBlock(head: String) {
        val dir = tempdir()

        // The plugin's settings reaction applies a second settings plugin, a declarative one.
        val repoUri = PluginFixture.installReactionAppliesSecondPluginRepo(dir)
        File(dir, "settings.gradle.xdl").writeText(
            """
            $head {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${PluginFixture.PLUGIN_ID}", version "1.0" }
              ]
            }
            """.trimIndent()
        )

        val result = distribution.runner(dir, "help").buildAndFail()

        result.output shouldContain PluginFixture.APPLIED_MARKER
        result.output shouldContain PluginFixture.SECOND_PLUGIN_CLASS
        result.output shouldContain "settings plugins block"
        result.output shouldContain "settings.gradle.xdl:5:" // the line of the `plugins` block
    }

    test("applying a declarative settings plugin from a settings reaction fails at the apply site") {
        lateApplyFailsAtThePluginsBlock("settings")
    }

    test("the late-apply anchor finds the plugins block under a qualified settings head") {
        // See `settingsPluginsLocation` in `XdlApply.kt` for the anchor.
        lateApplyFailsAtThePluginsBlock("xdl.gradle.bootstrap.settings")
    }
})
