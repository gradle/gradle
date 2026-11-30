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
 * The presets of a build's settings and of its applied plugins, invoked by its projects (`docs/specs/presets-spec.md`
 * §6). [PresetsFixture] supplies a schema after the example of §0, and a reaction that prints `javaVersion` and
 * `debug`.
 *
 * The tests assert values and no provenance, since the reaction of [PresetsFixture] prints only values. A test of
 * precedence asserts a value that only one order of precedence gives.
 */
class PresetsFunctionalSpec : FunSpec({

    // TODO: Test that an invoked preset takes precedence over the rules of the project that invokes it
    // (`docs/specs/presets-spec.md` §6.3). Today no test of this module does. Such a test invokes the preset inside a
    // body headed by a root (see `DefaultsComposer.extract` in `:xdl-defaults`). No root of these fixtures has both a
    // `[default]`-typed property and a record-typed property or an extension to invoke a preset at.

    val distribution = distributionUnderTest()
    val demoRepoDir = tempdir()
    val demoRepoUri by lazy { PresetsFixture.installRepo(demoRepoDir) }
    val pluginPresetRepoDir = tempdir()
    val pluginPresetRepoUri by lazy { PresetsFixture.installPluginShippedPresetRepo(pluginPresetRepoDir) }

    fun project(dir: File, path: String, body: String) {
        File(dir, path).mkdirs()
        File(dir, "$path/build.gradle.xdl").writeText(body)
    }

    context("the spec §0 demo") {
        test("the spec §0 demo: two projects invoke different settings-declared presets of the same root") {
            val dir = tempdir()
            File(dir, "settings.gradle.xdl").writeText(
                """
                settings {
                  pluginManagement {
                    repositories ["$demoRepoUri"]
                  }
                  plugins [
                    { id "${PresetsFixture.BASE_ID}", version "1.0" }
                  ]
                  presets [
                    java17Lib: javaLib { javaVersion 17 }
                    java21Lib: javaLib { javaVersion 21 }
                  ]
                  defaults [
                    javaLib { debug false }
                  ]
                  include ["core17", "core21"]
                }
                """.trimIndent()
            )
            project(dir, "core17", "java17Lib {}\n")
            project(dir, "core21", "java21Lib {}\n")

            val result = distribution.runner(dir, "help").build()

            // `javaVersion` comes from the invoked preset, and `debug` from the rule of the settings, as in the
            // effective definition of `docs/specs/presets-spec.md` §0.
            result.output shouldContain "xdl-javalib-javaVersion=17"
            result.output shouldContain "xdl-javalib-javaVersion=21"
            result.output shouldContain "xdl-javalib-debug=false"
        }

        test("a config literal in the invocation body overrides the preset's own contribution") {
            val dir = tempdir()
            File(dir, "settings.gradle.xdl").writeText(
                """
                settings {
                  pluginManagement {
                    repositories ["$demoRepoUri"]
                  }
                  plugins [
                    { id "${PresetsFixture.BASE_ID}", version "1.0" }
                  ]
                  presets [
                    java17Lib: javaLib { javaVersion 17 }
                  ]
                  include ["core"]
                }
                """.trimIndent()
            )
            project(dir, "core", "java17Lib {\n  javaVersion 8\n}\n")

            val result = distribution.runner(dir, "help").build()

            result.output shouldContain "xdl-javalib-javaVersion=8"
        }
    }

    context("a plugin-shipped preset") {
        test("a plugin-shipped preset is invocable once applied") {
            val dir = tempdir()
            File(dir, "settings.gradle.xdl").writeText(
                """
                settings {
                  pluginManagement {
                    repositories ["$pluginPresetRepoUri"]
                  }
                  plugins [
                    { id "${PresetsFixture.BASE_ID}", version "1.0" },
                    { id "${PresetsFixture.PLUGIN_PRESET_ID}", version "1.0" }
                  ]
                  include ["app"]
                }
                """.trimIndent()
            )
            project(dir, "app", "${PresetsFixture.PLUGIN_PRESET_NAME} {}\n")

            val result = distribution.runner(dir, "help").build()

            // `javaVersion` comes from the plugin's preset, and `debug` from the schema's default.
            result.output shouldContain "xdl-javalib-javaVersion=9"
            result.output shouldContain "xdl-javalib-debug=true"
        }

        test("a settings-layer redefinition of a plugin-shipped preset name wins (settings › plugin)") {
            val dir = tempdir()
            File(dir, "settings.gradle.xdl").writeText(
                """
                settings {
                  pluginManagement {
                    repositories ["$pluginPresetRepoUri"]
                  }
                  plugins [
                    { id "${PresetsFixture.BASE_ID}", version "1.0" },
                    { id "${PresetsFixture.PLUGIN_PRESET_ID}", version "1.0" }
                  ]
                  presets [
                    ${PresetsFixture.PLUGIN_PRESET_NAME}: javaLib { javaVersion 42 }
                  ]
                  include ["app"]
                }
                """.trimIndent()
            )
            project(dir, "app", "${PresetsFixture.PLUGIN_PRESET_NAME} {}\n")

            val result = distribution.runner(dir, "help").build()

            // The settings and the plugin define the preset with the same head, the root `JavaLibrary`
            // (`docs/specs/presets-spec.md` §5.1).
            result.output shouldContain "xdl-javalib-javaVersion=42"
            result.output shouldNotContain "xdl-javalib-javaVersion=9"
            result.output shouldNotContain "conflicting"
        }
    }

    test("the settings document's own top-level head resolves against roots only (bootstrap ordering, spec §6.2)") {
        val dir = tempdir()
        // `notSettings` names no root of the bootstrap. See `docs/specs/presets-spec.md` §6.2 for the head of a
        // settings file in the first pass.
        File(dir, "settings.gradle.xdl").writeText(
            """
            notSettings {
              pluginManagement {
                repositories ["$demoRepoUri"]
              }
              plugins [
                { id "${PresetsFixture.BASE_ID}", version "1.0" }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
        File(dir, "app").mkdirs()
        File(dir, "app/build.gradle.xdl").writeText("")

        val result = distribution.runner(dir, "help").buildAndFail()

        // TODO: Make this test fail when the first pass resolves the head through a preset table, or when the base
        // plugin applies. Today no preset is named `notSettings`, so the head fails either way. The base plugin prints
        // nothing when it applies, and no reaction fires for the empty `app`, so the last assertion holds either way.
        result.output shouldContain "'notSettings' is not a valid root"
        result.output shouldNotContain "xdl-javalib"
    }

    test("a settings redefinition of a plugin-referenced preset warns at compose (spec §15.3 interposition)") {
        val dir = tempdir()
        val refRepoDir = tempdir()
        val refRepoUri = PresetsFixture.installReferencingPresetRepo(refRepoDir)
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$refRepoUri"]
              }
              plugins [
                { id "${PresetsFixture.BASE_ID}", version "1.0" },
                { id "${PresetsFixture.REFERENCING_PRESET_ID}", version "1.0" }
              ]
              presets [
                ${PresetsFixture.REFERENCED_PRESET_NAME}: Dep { tag "settings-value" }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
        project(dir, "app", "${PresetsFixture.REFERENCING_PRESET_NAME} {}\n")

        val result = distribution.runner(dir, "help").build()

        // The plugin's preset `bundleLib` references `depPreset`, which the settings define again with the same head,
        // `Dep`, at a higher layer (`docs/specs/presets-spec.md` §15.3). The test reads the warning in the build's log
        // (`surfaceDefaultsWarnings` in `XdlApply.kt`).
        result.output shouldContain "xdl-javalib-javaVersion=9"
        result.output shouldContain "preset 'bundleLib' references 'depPreset', which a higher 'settings' layer contribution"
    }
})
