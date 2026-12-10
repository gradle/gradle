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

package org.gradle.launcher.cli

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

/**
 * {@code --print-tools-path} with a distribution that has no {@code tools} directory, as the core distribution that
 * the tests of this project run on.
 */
@Requires(
    value = [TestExecutionPreconditions.NotEmbeddedExecutor, TestExecutionPreconditions.NotNoDaemonExecutor],
    reason = "the tools directory is a directory of the distribution that runs the build, and the no-daemon executor runs the full distribution, which has one"
)
class PrintToolsPathWithoutToolsIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        // The option starts no daemon, but requiring one keeps the test off the in-process executer
        executer.requireDaemon().requireIsolatedDaemons()
    }

    def "fails with one line on standard error and nothing on standard output"() {
        given:
        def gradleHome = distribution.gradleHomeDir
        gradleHome.file("tools").assertDoesNotExist()

        when:
        fails("--print-tools-path")

        then:
        failure.output.empty
        failure.error.readLines() == ["Cannot print the tools path: the Gradle installation in '${gradleHome.canonicalPath}' has no 'tools' directory."]
    }
}
