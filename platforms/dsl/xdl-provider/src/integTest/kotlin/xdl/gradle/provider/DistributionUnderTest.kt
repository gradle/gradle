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

import io.kotest.core.TestConfiguration
import org.gradle.integtests.fixtures.executer.ExecutionResult
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter
import org.gradle.integtests.fixtures.executer.GradleExecuter
import org.gradle.integtests.fixtures.executer.IntegrationTestBuildContext
import org.gradle.integtests.fixtures.executer.UnderDevelopmentGradleDistribution
import org.gradle.test.fixtures.file.TestDirectoryProvider
import org.gradle.test.fixtures.file.TestFile
import java.io.File
import java.nio.file.Files

/**
 * The Gradle distribution under test, which runs the builds of this spec, and stops the daemons that they started when
 * the spec ends.
 */
internal fun TestConfiguration.distributionUnderTest(): DistributionUnderTest {
    val distribution = DistributionUnderTest()
    afterSpec { distribution.stop() }
    return distribution
}

/**
 * The Gradle distribution under test, which runs builds with the executer of the integration test task that runs the
 * spec, in the Gradle user home of the integration tests. The daemons that the builds start are those of this object,
 * in a directory of its own.
 */
internal class DistributionUnderTest : TestDirectoryProvider {

    private val directory = TestFile(Files.createTempDirectory("xdl-distribution-under-test").toFile())

    private val executer = IntegrationTestBuildContext.INSTANCE.let { context ->
        GradleContextualExecuter(UnderDevelopmentGradleDistribution(context), this, context)
    }.also { it.requireIsolatedDaemons() }

    /**
     * A runner of [tasks] in [projectDir], with [extraArgs] before them. [daemonJvmArgs] are JVM options of the daemon
     * that runs the build, which a build that runs in this JVM does not take.
     */
    fun runner(
        projectDir: File,
        vararg tasks: String,
        extraArgs: List<String> = emptyList(),
        daemonJvmArgs: List<String> = emptyList(),
    ): Runner = Runner(projectDir, extraArgs + tasks, daemonJvmArgs)

    /** Stops the daemons that the builds started, and deletes their directory. */
    fun stop() {
        try {
            executer.cleanup()
        } finally {
            directory.deleteDir()
        }
    }

    override fun getTestDirectory(): TestFile = directory

    override fun suppressCleanup() = Unit

    override fun suppressCleanupErrors() = Unit

    /** A build of [arguments] in [projectDir], whose daemon takes [daemonJvmArgs]. */
    inner class Runner(
        private val projectDir: File,
        private val arguments: List<String>,
        private val daemonJvmArgs: List<String>,
    ) {

        /** Runs the build, and fails when the build fails. */
        fun build(): Result = Result(configured().run())

        /** Runs the build, and fails when the build succeeds. */
        fun buildAndFail(): Result = Result(configured().runWithFailure())

        private fun configured(): GradleExecuter =
            executer.inDirectory(projectDir).withArguments(arguments).withBuildJvmOpts(daemonJvmArgs)
    }

    /** The outcome of a build. */
    class Result(result: ExecutionResult) {
        /** The standard output of the build, followed by its standard error. */
        val output: String = result.output + result.error
    }
}
