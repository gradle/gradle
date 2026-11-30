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
 * The flow of this module under the configuration cache, from the two passes of the settings to the reactions of a
 * project (`platforms/dsl/docs/xdl/gradle-scripting-language.md` §6). The first run stores an entry, and would fail
 * on a configuration cache problem. The second reuses the entry, and runs no reaction, since it runs no configuration.
 */
class ConfigurationCacheFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()

    test("the xdl flow stores a clean configuration-cache entry and is skipped on reuse") {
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
        File(dir, "app/build.gradle.xdl").writeText(
            """
            fixtureProject {
              name "hello"
            }
            """.trimIndent()
        )

        val first = distribution.runner(dir, "help", extraArgs = listOf("--configuration-cache")).build()
        first.output shouldContain "xdl-project-reaction-name=hello"
        first.output shouldContain "Configuration cache entry stored"

        val second = distribution.runner(dir, "help", extraArgs = listOf("--configuration-cache")).build()
        second.output shouldContain "Configuration cache entry reused"
        second.output shouldNotContain "xdl-project-reaction-name"
    }
})
