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

package xdl.gradle.skills

import org.gradle.integtests.fixtures.RepoScriptBlockUtil
import org.gradle.integtests.fixtures.daemon.DaemonLogsAnalyzer
import org.gradle.integtests.fixtures.executer.IntegrationTestBuildContext
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

/**
 * The Gradle distribution under test, whose `bin/gradle` and the programs of whose `tools/bin` the spec of this source
 * set runs, and the Gradle user home of the builds that they run.
 *
 * Deliberate: the user home is a directory of its own, and not the Gradle user home of the integration tests, so that
 * [stop] stops the daemons that the spec started and no daemon of another test. The builds of the spec then generate
 * the Gradle API jar and resolve the Kotlin toolchain of the Kotlin variant at each run.
 *
 * The user home also points the builds at the repository mirrors of CI ([useRepositoryMirrors]).
 */
internal object DistributionUnderTest {
    private val context = IntegrationTestBuildContext.INSTANCE

    val installation: File = checkNotNull(context.gradleHomeDir) { "integTest.gradleHomeDir names no distribution" }.absoluteFile

    private val lazyUserHome = lazy {
        Files.createTempDirectory(context.tmpDir.createDir().toPath(), "xdl-gallery-user-home").toFile()
            .also(::useRepositoryMirrors)
    }

    /** The Gradle user home of the builds that the programs and `bin/gradle` run, in the build directory of the tests. */
    val userHome: File by lazyUserHome

    /** Stops the daemons that the builds started in [userHome], and deletes it. */
    fun stop() {
        if (lazyUserHome.isInitialized()) {
            DaemonLogsAnalyzer.newAnalyzer(File(userHome, "daemon"), context.version.version).killAll()
            userHome.deleteRecursively()
        }
    }

    /**
     * Points the builds that run in [userHome] at the repository mirrors of CI, as `AbstractGradleExecuter` does for
     * the builds of an integration test, and the repositories block of `AbstractKotlinIntegrationTest` for the builds
     * that apply `embedded-kotlin` or `kotlin-dsl`. CI refuses connections to Maven Central, and the Gradle Plugin
     * Portal redirects the Kotlin artifacts that `embedded-kotlin` needs there.
     *
     * Deliberate: the user home holds the setup, not the build scripts. The tests run the galleries' XDL scripts as
     * they are. The user home gives:
     * - the system property that replaces the URL of the Plugin Portal, which serves the plugins of the settings;
     * - the mirror init script of `RepoScriptBlockUtil`, which rewrites the URL of a repository that a build
     *   declares, such as the `mavenCentral` of the Kotlin variant's `dependencyResolutionManagement`;
     * - the init script of the extra repositories, while a version under test needs one.
     *
     * With no mirror configured, as on a developer machine, each URL is the original one.
     */
    private fun useRepositoryMirrors(userHome: File) {
        File(userHome, "gradle.properties").writeText(
            "systemProp.$PLUGIN_PORTAL_OVERRIDE_URL_PROPERTY=${RepoScriptBlockUtil.gradlePluginRepositoryMirrorUrl()}\n"
        )
        val initDir = File(userHome, "init.d").apply { mkdirs() }
        File(initDir, "mirrors.gradle").writeText(RepoScriptBlockUtil.mirrorInitScript())
        RepoScriptBlockUtil.extraRepositoriesInitScriptFile()?.copyTo(File(initDir, "extra-repositories.gradle"))
    }

    /** `BaseRepositoryFactory.PLUGIN_PORTAL_OVERRIDE_URL_PROPERTY`, of a project that this source set does not compile against. */
    private const val PLUGIN_PORTAL_OVERRIDE_URL_PROPERTY = "org.gradle.internal.plugins.portal.url.override"
}

/**
 * A new directory for a socket, with a short name under `/tmp`, for a server that `xdl-lsp-client` starts. The path of
 * a Unix domain socket has at most 104 bytes on macOS, which a path under the build directory exceeds.
 *
 * The caller deletes the directory, so that no directory of a run, some with a live socket file, stays behind.
 */
internal fun shortSocketDir(): File = Files.createTempDirectory(Paths.get("/tmp"), "xl-").toFile()
