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
 * The defaults that applied plugins ship on their carriers, in `@PluginDefaults`, composed in the order of authority
 * that their declared dependencies give (`docs/specs/composable-defaults-spec.md` §2). [PluginDefaultsFixture] writes
 * the carriers by hand, in place of generated ones. Every test applies the fixture's `base` plugin, which holds the
 * schema and the reaction, with the plugins under test.
 */
class PluginDefaultsFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()
    val repoDir = tempdir()
    val repoUri by lazy { PluginDefaultsFixture.installRepo(repoDir) }

    fun project(dir: File, path: String, body: String) {
        File(dir, path).mkdirs()
        File(dir, "$path/build.gradle.xdl").writeText(body)
    }

    fun writeSettings(
        dir: File,
        vararg pluginIds: String,
        notApplied: List<String> = emptyList(),
        defaultsBlock: String = "",
        include: String = "[\"app\"]",
    ) {
        val plugins = (
            pluginIds.map { "{ id \"$it\", version \"1.0\" }" } +
                notApplied.map { "{ id \"$it\", version \"1.0\", apply false }" }
            ).joinToString(",\n            ")
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
            $plugins
              ]
              $defaultsBlock
              include $include
            }
            """.trimIndent()
        )
    }

    test("an applied plugin's default fills a required project property the build script omits") {
        val dir = tempdir()
        writeSettings(dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.A_ID)
        project(dir, "app", "fixtureProject {\n}\n")

        distribution.runner(dir, "help").build().output shouldContain "xdl-project-reaction-name=from-a"
    }

    test("a project value overrides an applied plugin's default") {
        val dir = tempdir()
        writeSettings(dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.A_ID)
        project(dir, "app", "fixtureProject {\n  name \"explicit\"\n}\n")

        distribution.runner(dir, "help").build().output shouldContain "xdl-project-reaction-name=explicit"
    }

    test("only APPLIED plugins contribute: a plugin on the classpath but NOT applied does not") {
        // `b`, which would conflict with `a`, is on the plugin classpath and not applied. See
        // `XdlApply.SettingsHost.loadCarriers` for the carriers whose defaults the build reads.
        val dir = tempdir()
        writeSettings(
            dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.A_ID,
            notApplied = listOf(PluginDefaultsFixture.B_ID),
        )
        project(dir, "app", "fixtureProject {\n}\n")

        val result = distribution.runner(dir, "help").build()
        result.output shouldContain "xdl-project-reaction-name=from-a"
        result.output shouldNotContain "conflicting defaults"
    }

    test("two incomparable applied plugins poison the cell: W-class warning + per-project hard error") {
        val dir = tempdir()
        writeSettings(dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.A_ID, PluginDefaultsFixture.B_ID)
        project(dir, "app", "fixtureProject {\n}\n")

        val result = distribution.runner(dir, "help").buildAndFail()

        result.output shouldContain "conflicting defaults for property 'name' on root 'FixtureProject'"
        result.output shouldContain "${PluginDefaultsFixture.A_ID} = \"from-a\""
        result.output shouldContain "${PluginDefaultsFixture.B_ID} = \"from-b\""
        result.output shouldContain "incomparable — neither depends on the other"
        result.output shouldContain "build.gradle.xdl"
        result.output shouldContain "set it explicitly to resolve the conflict"
    }

    test("incomparable plugins that AGREE resolve cleanly (agreement is free)") {
        val dir = tempdir()
        writeSettings(dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.A_ID, PluginDefaultsFixture.ASAME_ID)
        project(dir, "app", "fixtureProject {\n}\n")

        val result = distribution.runner(dir, "help").build()
        result.output shouldContain "xdl-project-reaction-name=from-a"
        result.output shouldNotContain "conflicting defaults"
    }

    test("a convention plugin depending on both peers is the unique top: its default wins, warning clears") {
        val dir = tempdir()
        writeSettings(
            dir, PluginDefaultsFixture.BASE_ID,
            PluginDefaultsFixture.A_ID, PluginDefaultsFixture.B_ID, PluginDefaultsFixture.CONV_ID,
        )
        project(dir, "app", "fixtureProject {\n}\n")

        val result = distribution.runner(dir, "help").build()
        result.output shouldContain "xdl-project-reaction-name=from-conv"
        result.output shouldNotContain "conflicting defaults"
    }

    test("a partial diamond still poisons (reference is not authority)") {
        val dir = tempdir()
        // `convp` declares `a` and not `b` in its `dependsOn`.
        writeSettings(
            dir, PluginDefaultsFixture.BASE_ID,
            PluginDefaultsFixture.A_ID, PluginDefaultsFixture.B_ID, PluginDefaultsFixture.CONVP_ID,
        )
        project(dir, "app", "fixtureProject {\n}\n")

        val result = distribution.runner(dir, "help").buildAndFail()
        result.output shouldContain "conflicting defaults for property 'name' on root 'FixtureProject'"
        result.output shouldContain "${PluginDefaultsFixture.CONVP_ID} = \"from-convp\""
        result.output shouldContain "${PluginDefaultsFixture.B_ID} = \"from-b\""
    }

    test("detect-once / report-per-instance: a poison errors only on the project that reaches it (D9)") {
        val dir = tempdir()
        writeSettings(
            dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.A_ID, PluginDefaultsFixture.B_ID,
            include = "[\"ok\", \"bad\"]",
        )
        project(dir, "ok", "fixtureProject {\n  name \"explicit\"\n}\n")   // writes `name`
        project(dir, "bad", "fixtureProject {\n}\n")                       // omits `name`

        val result = distribution.runner(dir, "help").buildAndFail()
        // The assertions read the warning that the build logs at settings time, the error of `:bad` in full, and no
        // error of `:ok` (`docs/specs/composable-defaults-spec.md` §2).
        result.output shouldContain "conflicting defaults for property 'name' on root 'FixtureProject'"
        result.output shouldContain "project ':bad'"
        result.output shouldContain
            "build.gradle.xdl:1:1:conflicting defaults for property 'name' on 'fixtureProject': " +
            "${PluginDefaultsFixture.A_ID} = \"from-a\" and ${PluginDefaultsFixture.B_ID} = \"from-b\" " +
            "(incomparable — neither depends on the other); set it explicitly to resolve the conflict"
        result.output shouldNotContain "project ':ok'"
    }

    test("a settings-layer default shadows a plugin-layer default (settings › plugin)") {
        val dir = tempdir()
        writeSettings(
            dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.A_ID,
            defaultsBlock = "defaults [ fixtureProject { name \"from-settings\" } ]",
        )
        project(dir, "app", "fixtureProject {\n}\n")

        val result = distribution.runner(dir, "help").build()
        result.output shouldContain "xdl-project-reaction-name=from-settings"
        result.output shouldNotContain "conflicting defaults"
    }

    test("a plugin dependency cycle is handled gracefully (peers) and surfaced as an actionable warning") {
        val dir = tempdir()
        // The two plugins of the cycle give `name` the same value. See `GradleLayers.pluginCycle` for the authority
        // between the plugins of a cycle.
        writeSettings(dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.CYCLE_A_ID, PluginDefaultsFixture.CYCLE_B_ID)
        project(dir, "app", "fixtureProject {\n}\n")

        val result = distribution.runner(dir, "help").build()
        result.output shouldContain "plugin dependency cycle"
        result.output shouldContain "xdl-project-reaction-name=from-cycle"
        result.output shouldNotContain "StackOverflow"
    }

    context("composable user defaults, end to end") {
        test("an authority-ordered plugin chain composes list appends in dependency order") {
            val dir = tempdir()
            writeSettings(dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.TAGA_ID, PluginDefaultsFixture.TAGB_ID)
            project(dir, "app", "fixtureProject {\n  name \"irrelevant\"\n}\n")

            val result = distribution.runner(dir, "help").build()
            result.output shouldContain "xdl-project-reaction-tags=[from-a, from-b]"
        }

        test("layering a settings-layer append and a config append extends the composed order") {
            val dir = tempdir()
            writeSettings(
                dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.TAGA_ID, PluginDefaultsFixture.TAGB_ID,
                defaultsBlock = "defaults [ fixtureProject { tags { append [\"from-settings\"] } } ]",
            )
            project(dir, "app", "fixtureProject {\n  name \"irrelevant\"\n  tags { append [\"from-config\"] }\n}\n")

            val result = distribution.runner(dir, "help").build()
            result.output shouldContain "xdl-project-reaction-tags=[from-a, from-b, from-settings, from-config]"
        }

        test("two incomparable plugins appending to the same list poison the cell: W-class warning + per-project error") {
            val dir = tempdir()
            writeSettings(dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.TAGX_ID, PluginDefaultsFixture.TAGY_ID)
            project(dir, "app", "fixtureProject {\n  name \"irrelevant\"\n}\n")

            val result = distribution.runner(dir, "help").buildAndFail()

            result.output shouldContain "conflicting defaults for property 'tags' on root 'FixtureProject'"
            result.output shouldContain PluginDefaultsFixture.TAGX_ID
            result.output shouldContain PluginDefaultsFixture.TAGY_ID
            result.output shouldContain "incomparable — neither depends on the other"
            result.output shouldContain "build.gradle.xdl"
            result.output shouldContain "set it explicitly to resolve the conflict"
        }

        test("a config-side reset dissolves a poisoned list cell, while a sibling that omits it still errors (D9)") {
            val dir = tempdir()
            writeSettings(
                dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.TAGX_ID, PluginDefaultsFixture.TAGY_ID,
                include = "[\"ok\", \"bad\"]",
            )
            project(dir, "ok", "fixtureProject {\n  name \"irrelevant\"\n  tags { reset [\"ok-tag\"] }\n}\n")
            project(dir, "bad", "fixtureProject {\n  name \"irrelevant\"\n}\n")

            val result = distribution.runner(dir, "help").buildAndFail()

            result.output shouldContain "conflicting defaults for property 'tags' on root 'FixtureProject'"
            result.output shouldContain "project ':bad'"
            result.output shouldNotContain "project ':ok'"
        }

        test("two unrelated plugins putting different map keys accumulate without poisoning (the map/list asymmetry)") {
            val dir = tempdir()
            writeSettings(dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.ENVX_ID, PluginDefaultsFixture.ENVY_ID)
            project(dir, "app", "fixtureProject {\n  name \"irrelevant\"\n}\n")

            val result = distribution.runner(dir, "help").build()
            result.output shouldContain "k1=v1"
            result.output shouldContain "k2=v2"
            result.output shouldNotContain "conflicting defaults"
        }
    }

    test("plugin-layer defaults leave a clean configuration-cache entry and are skipped on reuse") {
        val dir = tempdir()
        writeSettings(dir, PluginDefaultsFixture.BASE_ID, PluginDefaultsFixture.A_ID)
        project(dir, "app", "fixtureProject {\n}\n")

        val first = distribution.runner(dir, "help", extraArgs = listOf("--configuration-cache")).build()
        first.output shouldContain "xdl-project-reaction-name=from-a"
        first.output shouldContain "Configuration cache entry stored"

        val second = distribution.runner(dir, "help", extraArgs = listOf("--configuration-cache")).build()
        second.output shouldContain "Configuration cache entry reused"
        second.output shouldNotContain "xdl-project-reaction-name"
    }
})
