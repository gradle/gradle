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
 */
internal object DistributionUnderTest {
    private val context = IntegrationTestBuildContext.INSTANCE

    val installation: File = checkNotNull(context.gradleHomeDir) { "integTest.gradleHomeDir names no distribution" }.absoluteFile

    private val lazyUserHome = lazy {
        Files.createTempDirectory(context.tmpDir.createDir().toPath(), "xdl-gallery-user-home").toFile()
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
}

/**
 * A new directory for a socket, with a short name under `/tmp`, for a server that `xdl-lsp-client` starts. The path of
 * a Unix domain socket has at most 104 bytes on macOS, which a path under the build directory exceeds.
 *
 * The caller deletes the directory, so that no directory of a run, some with a live socket file, stays behind.
 */
internal fun shortSocketDir(): File = Files.createTempDirectory(Paths.get("/tmp"), "xl-").toFile()
