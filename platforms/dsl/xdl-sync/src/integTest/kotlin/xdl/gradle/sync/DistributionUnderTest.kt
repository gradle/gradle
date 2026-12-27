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

import org.gradle.integtests.fixtures.daemon.DaemonLogsAnalyzer
import org.gradle.integtests.fixtures.executer.IntegrationTestBuildContext
import java.io.File
import java.nio.file.Files

/**
 * The Gradle distribution under test, with which the specs of this source set run a sync in-process, the Gradle user
 * home in which the Tooling API starts the daemons of those syncs, and the daemon registry of this JVM, in which it
 * registers them.
 *
 * Deliberate: the specs pass the distribution to `sync` with `--gradle-installation`. The program runs from the classes
 * directory of its project here, which no Gradle installation holds ([shippingInstallation]).
 */
internal object DistributionUnderTest {
    private val context = IntegrationTestBuildContext.INSTANCE

    val installation: File = checkNotNull(context.gradleHomeDir) { "integTest.gradleHomeDir names no distribution" }.absoluteFile

    private val userHome: File = context.gradleUserHomeDir.absoluteFile

    private val lazyDaemonRegistry = lazy {
        Files.createTempDirectory(context.tmpDir.createDir().toPath(), "xdl-sync-daemons").toFile()
    }

    /**
     * The daemon registry of the syncs of this JVM, in the build directory of the tests.
     *
     * Deliberate: the registry is not the one in the Gradle user home of the integration tests, which every test JVM
     * shares. The specs of another JVM may sync at the same time, as the forks of the integration tests do, and
     * [stopDaemons] would then stop the daemon of a sync in progress there.
     */
    private val daemonRegistry: File by lazyDaemonRegistry

    /**
     * Makes the Tooling API of this JVM use the Gradle user home of the integration tests, and not the home of the
     * user that runs them. The Tooling API reads the system property when it connects.
     */
    fun useIntegrationTestUserHome() {
        System.setProperty("gradle.user.home", userHome.path)
    }

    /**
     * Makes the Tooling API of this JVM start and look up its daemons in [daemonRegistry]. The provider of the
     * distribution under test, which runs in this JVM, reads the property from its system properties when it connects
     * (`DaemonBuildOptions.BaseDirOption`).
     */
    fun useOwnDaemonRegistry() {
        System.setProperty("org.gradle.daemon.registry.base", daemonRegistry.path)
    }

    /** Stops the daemons that the syncs of this JVM started in [daemonRegistry]. */
    fun stopDaemons() {
        if (lazyDaemonRegistry.isInitialized()) {
            DaemonLogsAnalyzer.newAnalyzer(daemonRegistry, context.version.version).killAll()
        }
    }
}
