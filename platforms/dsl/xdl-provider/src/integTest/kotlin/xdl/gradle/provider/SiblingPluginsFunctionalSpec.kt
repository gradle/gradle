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
 * The implication of a sibling (`docs/specs/presets-spec.md` §15.1), by `applyImpliedPlugins` in `XdlApply.kt`. The
 * consuming build applies only P of [SiblingPluginsFixture], whose jar holds Q, the sibling that P declares.
 * [ImpliedPluginsFunctionalSpec] tests the implication of a plugin in a jar of its own.
 */
class SiblingPluginsFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    fun project(dir: File, path: String, body: String) {
        File(dir, path).mkdirs()
        File(dir, "$path/build.gradle.xdl").writeText(body)
    }

    test("applying P (whose same-jar sibling Q it declares) implies applying Q — Q's preset resolves and Q is FULLY applied") {
        val dir = tempdir()
        val repoUri = SiblingPluginsFixture.installRepo(tempdir())
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${SiblingPluginsFixture.P_ID}", version "1.0" }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
        // The project invokes a preset of Q, which the settings do not request.
        project(dir, "app", "${SiblingPluginsFixture.Q_PRESET_NAME} {}\n")

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "xdl-siblingq-widget-version=${SiblingPluginsFixture.Q_WIDGET_VERSION}"
        // Q's marker shows that the build applied Q whole, and not only its presets.
        result.output shouldContain SiblingPluginsFixture.Q_APPLIED_MARKER
        result.output shouldContain SiblingPluginsFixture.P_APPLIED_MARKER
    }
})
