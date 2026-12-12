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
 * A carrier that [xdl.gradleplugin.Codegen.generate] writes, read by the runtime of this module. The fixtures of this
 * module write the text of every other `@PluginDefaults` by hand. In this module, only this spec checks that the
 * generator and the runtime agree on that text. [PresetsFixture.installCodegenPresetRepo] generates the carrier.
 */
class CodegenCarrierFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()
    val repoDir = tempdir()
    val repoUri by lazy { PresetsFixture.installCodegenPresetRepo(repoDir) }

    fun project(dir: File, path: String, body: String) {
        File(dir, path).mkdirs()
        File(dir, "$path/build.gradle.xdl").writeText(body)
    }

    test("a codegen-generated carrier's named preset and ambient default both land at invocation") {
        val dir = tempdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${PresetsFixture.BASE_ID}", version "1.0" },
                { id "${PresetsFixture.CODEGEN_PRESET_ID}", version "1.0" }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
        project(dir, "app", "${PresetsFixture.CODEGEN_PRESET_NAME} {}\n")

        val result = distribution.runner(dir, "help").build()

        // `javaVersion` comes from the carrier's preset, and `debug` from its `defaults`.
        result.output shouldContain "xdl-javalib-javaVersion=9"
        result.output shouldContain "xdl-javalib-debug=false"
    }

    test("a classpath root whose block name is 'plugin' leaves the carrier's preset and default in place") {
        // The plugin `PLUGIN_BLOCK_NAME_ID` stands for a jar on the classpath, not applied, whose root has the
        // block name of the bootstrap's `PluginDescriptor`. See `rehostedCarrierSource` in `XdlApply.kt` for the head
        // under which the build reads the carrier's slots.
        val dir = tempdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${PresetsFixture.BASE_ID}", version "1.0" },
                { id "${PresetsFixture.CODEGEN_PRESET_ID}", version "1.0" },
                { id "${PresetsFixture.PLUGIN_BLOCK_NAME_ID}", version "1.0", apply false }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
        project(dir, "app", "${PresetsFixture.CODEGEN_PRESET_NAME} {}\n")

        val result = distribution.runner(dir, "help").build()

        result.output shouldContain "xdl-javalib-javaVersion=9"
        result.output shouldContain "xdl-javalib-debug=false"
    }

    test("a settings-layer redefinition of the codegen-shipped preset name wins (settings › plugin)") {
        val dir = tempdir()
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${PresetsFixture.BASE_ID}", version "1.0" },
                { id "${PresetsFixture.CODEGEN_PRESET_ID}", version "1.0" }
              ]
              presets [
                ${PresetsFixture.CODEGEN_PRESET_NAME}: javaLib { javaVersion 42 }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
        project(dir, "app", "${PresetsFixture.CODEGEN_PRESET_NAME} {}\n")

        val result = distribution.runner(dir, "help").build()

        // The settings and the plugin define the preset with the same head, the root `JavaLibrary`
        // (`docs/specs/presets-spec.md` §5.1). `debug` still comes from the carrier's `defaults`.
        result.output shouldContain "xdl-javalib-javaVersion=42"
        result.output shouldContain "xdl-javalib-debug=false"
        result.output shouldNotContain "xdl-javalib-javaVersion=9"
        result.output shouldNotContain "conflicting"
    }
})
