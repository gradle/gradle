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
 * The settings reactions of an applied settings plugin, which fire over the definition of the second pass
 * (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §4.5 and §9.5). The plugin of
 * [PluginFixture.installReactionPluginRepo] binds a reaction that prints the `include` it reads through its facade.
 */
class ReactionDispatchFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    test("a reaction carried by an applied settings plugin fires over the evaluated definition") {
        val dir = tempdir()
        val repoUri = PluginFixture.installReactionPluginRepo(dir)
        File(dir, "app").mkdir()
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

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain PluginFixture.APPLIED_MARKER
        result.output shouldContain "xdl-reaction-include=[app]"
    }
})
