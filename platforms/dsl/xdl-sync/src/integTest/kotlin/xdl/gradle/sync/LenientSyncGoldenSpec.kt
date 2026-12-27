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

package xdl.gradle.sync

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.io.File
import java.nio.file.Files

/**
 * The universes that `sync` writes for a build whose root project's `build.gradle.xdl` fails its evaluation; see
 * [LENIENT_SYNC_PROPERTY]. The root build's build-scripts universe holds the `pluginDefaults` of the two plugins that
 * its settings apply.
 *
 * The two plugins are two descriptors of the project of the included build `build-logic`, siblings in the sense of
 * `docs/specs/presets-spec.md` §15.1. They put conflicting values for one key of a map, with no `dependsOn` between
 * them, and the composition poisons that value (`docs/specs/composable-defaults-spec.md` §6.4). The root project's
 * `build.gradle.xdl`, `t {}`, reaches the poisoned value.
 *
 * The test runs the program in-process, with the distribution under test ([DistributionUnderTest]), whose provider
 * reads the property.
 */
class LenientSyncGoldenSpec : FunSpec({
    val distro = DistributionUnderTest.installation

    beforeSpec {
        DistributionUnderTest.useIntegrationTestUserHome()
        DistributionUnderTest.useOwnDaemonRegistry()
    }
    afterSpec { DistributionUnderTest.stopDaemons() }

    test("a poisoned root project cell does not corrupt the manifest: both plugins land in pluginDefaults") {
        val buildDir = Files.createTempDirectory("xdl-sync-lenient").toFile()
        try {
            writeScenarioTree(buildDir)
            val out = StringBuilder()
            val err = StringBuilder()
            val code = runSync(
                arrayOf("sync", buildDir.absolutePath, "--gradle-installation", distro.absolutePath),
                out, err,
            )
            require(code == 0) { "exit=$code\n--- gradle output ---\n$err" }
            dumpUniverses(buildDir) shouldBe EXPECTED
        } finally {
            buildDir.deleteRecursively()
        }
    }
}) {
    companion object {
        private val EXPECTED = """
            universe build-scripts build=: project=- rootDir=<buildDir>
              selector config-scripts <buildDir> **/*.gradle.xdl role=config
              selector config-scripts <buildDir> build.gradle.xdl role=defaults
              selector config-scripts <buildDir> settings.gradle.xdl role=defaults
              selector plugin-sources <buildDir>/build-logic/src/main/xdl *.xdls,*.xdl role=library owningBuild=:build-logic owningProject=:
              member settings-bootstrap.xdls role=library readOnly=true owner=gradle-bootstrap path=<buildDir>/.gradle/xdl/bootstrap/settings-bootstrap.xdls
              pluginDefault build.logic.plugina dependsOn=-
              pluginDefault build.logic.pluginb dependsOn=-
            universe build-scripts build=:build-logic project=- rootDir=<buildDir>/build-logic
              selector config-scripts <buildDir>/build-logic **/*.gradle.xdl role=config
              selector config-scripts <buildDir>/build-logic build.gradle.xdl role=defaults
              selector config-scripts <buildDir>/build-logic settings.gradle.xdl role=defaults
              member settings-bootstrap.xdls role=library readOnly=true owner=gradle-bootstrap path=<buildDir>/.gradle/xdl/bootstrap/settings-bootstrap.xdls
            universe plugin-sources build=:build-logic project=: rootDir=<buildDir>/build-logic
              selector plugin-sources <buildDir>/build-logic/build/generated/xdl/resources/META-INF/xdl **/*.xdls,**/*.xdl role=generated
              selector plugin-sources <buildDir>/build-logic/build/resources/main/META-INF/xdl **/*.xdls,**/*.xdl role=generated
              selector plugin-sources <buildDir>/build-logic/src/main/xdl *.xdls,*.xdl role=source
              member settings-bootstrap.xdls role=library readOnly=true owner=gradle-bootstrap path=<buildDir>/.gradle/xdl/bootstrap/settings-bootstrap.xdls
        """.trimIndent()
    }
}

private fun writeScenarioTree(buildDir: File) {
    fun write(path: String, content: String) = File(buildDir, path).apply { parentFile.mkdirs(); writeText(content) }

    write(
        "settings.gradle.xdl",
        """
        settings {
          rootProject { name "poison-root" }
          pluginManagement {
            includedBuilds ["build-logic"]
          }
          plugins [
            { id "build.logic.plugina" },
            { id "build.logic.pluginb" }
          ]
        }

        """.trimIndent(),
    )
    write("build.gradle.xdl", "t {}\n")
    write("build-logic/settings.gradle.kts", "rootProject.name = \"build-logic\"\n")
    write(
        "build-logic/build.gradle.kts",
        """
        plugins {
          id("java-gradle-plugin")
          id("xdl-gradle-plugin")
        }
        group = "build.logic"

        """.trimIndent(),
    )
    write(
        "build-logic/src/main/xdl/build-logic.xdls",
        """
        package build.logic

        root T {
          t {
            map: [String: [String]]
          }
        }

        """.trimIndent(),
    )
    write(
        "build-logic/src/main/xdl/build.logic.plugina.xdl",
        """
        plugin {
          defaults [
            t { map { put ["foo": ["bar"]] } }
          ]
        }

        """.trimIndent(),
    )
    write(
        "build-logic/src/main/xdl/build.logic.pluginb.xdl",
        """
        plugin {
          defaults [
            t { map { put ["foo": ["baz"]] } }
          ]
        }

        """.trimIndent(),
    )
    enableIsolatedProjects(buildDir)
    enableIsolatedProjects(File(buildDir, "build-logic"))
}
