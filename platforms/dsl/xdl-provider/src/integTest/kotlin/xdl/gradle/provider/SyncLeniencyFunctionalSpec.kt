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
 * The leniency of a model-only build ([org.gradle.xdl.provider.XdlApply.LENIENT_SYNC_PROPERTY]). A project that omits
 * `name`, which the plugins `A_ID` and `B_ID` of [PluginDefaultsFixture] poison, stands for a project whose evaluation
 * fails.
 *
 * Deliberate: the tests write the name `xdl.sync.lenient`, and do not read the constant. The name is part of the
 * contract, since a `-D` argument of the build turns the leniency on by that name. If the tests read the constant, a
 * change of its value would still pass them.
 */
class SyncLeniencyFunctionalSpec : FunSpec({

    val distribution = distributionUnderTest()
    val repoDir = tempdir()
    val repoUri by lazy { PluginDefaultsFixture.installRepo(repoDir) }

    fun project(dir: File, path: String, body: String) {
        File(dir, path).mkdirs()
        File(dir, "$path/build.gradle.xdl").writeText(body)
    }

    fun writeSettings(dir: File) {
        File(dir, "settings.gradle.xdl").writeText(
            """
            settings {
              pluginManagement {
                repositories ["$repoUri"]
              }
              plugins [
                { id "${PluginDefaultsFixture.BASE_ID}", version "1.0" },
                { id "${PluginDefaultsFixture.A_ID}", version "1.0" },
                { id "${PluginDefaultsFixture.B_ID}", version "1.0" }
              ]
              include ["app"]
            }
            """.trimIndent()
        )
    }

    test("baseline (marker unset): a poisoned project cell fails the build, as today") {
        val dir = tempdir()
        writeSettings(dir)
        project(dir, "app", "fixtureProject {\n}\n")

        val result = distribution.runner(dir, "help").buildAndFail()

        result.output shouldContain "conflicting defaults for property 'name' on root 'FixtureProject'"
    }

    test("under xdl.sync.lenient=true, the same poisoned project cell still reports the problem but the build SUCCEEDS") {
        val dir = tempdir()
        writeSettings(dir)
        project(dir, "app", "fixtureProject {\n}\n")

        val result = distribution.runner(
            dir, "help",
            extraArgs = listOf("-Dxdl.sync.lenient=true"),
        ).build()

        // TODO: Assert the project's own report of the poisoned cell. Today the assertion reads the warning that
        // `surfaceDefaultsWarnings` in `XdlApply.kt` logs at settings time, whether or not a project reaches the cell.
        // With the property set, the project's report reaches only the Problems service.
        result.output shouldContain "conflicting defaults for property 'name' on root 'FixtureProject'"
    }

    test("a clean build stays clean under the marker (no accidental global suppression)") {
        val dir = tempdir()
        writeSettings(dir)
        // `app` writes `name`, the poisoned property (`docs/specs/composable-defaults-spec.md` §2).
        project(dir, "app", "fixtureProject {\n  name \"explicit\"\n}\n")

        val result = distribution.runner(
            dir, "help",
            extraArgs = listOf("-Dxdl.sync.lenient=true"),
        ).build()

        result.output shouldContain "xdl-project-reaction-name=explicit"
    }

    test("a plain JVM system property (no start-parameter arg) is NOT honored — the read is build-scoped, not process-scoped") {
        val dir = tempdir()
        writeSettings(dir)
        project(dir, "app", "fixtureProject {\n}\n")

        // A system property of the JVM that runs the build stands for one that lingers in a daemon, outside any `-D`
        // argument of the build (see `isLenientSync` in `XdlApply.kt`). The test sets it on this JVM, which runs a
        // build in process, and as a JVM option of the daemon that runs the build otherwise. The test fails if the
        // provider reads it.
        System.setProperty("xdl.sync.lenient", "true")
        try {
            val result = distribution.runner(
                dir, "help",
                daemonJvmArgs = listOf("-Dxdl.sync.lenient=true"),
            ).buildAndFail()
            result.output shouldContain "conflicting defaults for property 'name' on root 'FixtureProject'"
        } finally {
            System.clearProperty("xdl.sync.lenient")
        }
    }
})
