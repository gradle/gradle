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

package xdl.gradleplugin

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
import java.util.Properties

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

    /** A runner of [arguments] in [projectDir]. */
    fun runner(projectDir: File, vararg arguments: String): Runner =
        Runner(projectDir, arguments.toList())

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

    /**
     * A build of [arguments] in [projectDir]. A build whose `gradle.properties` sets `org.gradle.jvmargs` runs its
     * daemon with those arguments, and not with those of the executer.
     */
    inner class Runner(private val projectDir: File, private val arguments: List<String>) {

        /** Runs the build, and fails when the build fails. */
        fun build(): Result = Result(configured().run())

        /** Runs the build, and fails when the build succeeds. */
        fun buildAndFail(): Result = Result(configured().runWithFailure())

        private fun configured(): GradleExecuter {
            executer.inDirectory(projectDir).withArguments(arguments)
            if (setsDaemonJvmArgs()) {
                executer.useOnlyRequestedJvmOpts()
            }
            return executer
        }

        private fun setsDaemonJvmArgs(): Boolean {
            val properties = File(projectDir, "gradle.properties")
            return properties.isFile &&
                Properties().apply { properties.reader().use { load(it) } }.containsKey("org.gradle.jvmargs")
        }
    }

    /** The outcome of a build. */
    class Result(result: ExecutionResult) {
        /** The standard output of the build, followed by its standard error. */
        val output: String = result.output + result.error

        private val outcomes: Map<String, TaskOutcome> = taskOutcomes(result.output)

        /** The task of [taskPath] that the build ran, or null when it ran no such task. */
        fun task(taskPath: String): BuildTask? = outcomes[taskPath]?.let { BuildTask(taskPath, it) }
    }

    /** A task that a build ran, at [path], and its [outcome]. */
    class BuildTask(val path: String, val outcome: TaskOutcome)
}

/** The outcome of a task that a build ran, with the names of TestKit's `TaskOutcome`. */
internal enum class TaskOutcome {
    SUCCESS, FAILED, UP_TO_DATE, SKIPPED, FROM_CACHE, NO_SOURCE
}

private val TASK_HEADER = Regex("""^> Task (:\S+)(?: (FAILED|UP-TO-DATE|SKIPPED|FROM-CACHE|NO-SOURCE))?$""")

/**
 * The outcome of each task of [output], from its `> Task` lines. A line with a status follows the line with none of a
 * task whose output came before its outcome.
 */
private fun taskOutcomes(output: String): Map<String, TaskOutcome> {
    val outcomes = mutableMapOf<String, TaskOutcome>()
    for (line in output.lineSequence()) {
        val match = TASK_HEADER.matchEntire(line.trimEnd()) ?: continue
        val (path, status) = match.destructured
        outcomes[path] = if (status.isEmpty()) {
            outcomes[path] ?: TaskOutcome.SUCCESS
        } else {
            TaskOutcome.valueOf(status.replace('-', '_'))
        }
    }
    return outcomes
}
