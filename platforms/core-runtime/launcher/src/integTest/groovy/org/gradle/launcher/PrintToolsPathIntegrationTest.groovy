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

package org.gradle.launcher

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

/**
 * The output of {@code --print-tools-path} with a distribution that has a {@code tools} directory. Editors and agents
 * read it, so standard output holds the path and nothing else.
 */
@Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "the tools directory is a directory of the distribution that runs the build")
class PrintToolsPathIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        // The option starts no daemon, but requiring one keeps the test off the in-process executer
        executer.requireDaemon().requireIsolatedDaemons()
    }

    def "prints the tools directory of the distribution on one line"() {
        when:
        succeeds("--print-tools-path")

        then:
        assertPrintsToolsDirectory()
    }

    def "prints only the tools directory with the welcome message enabled and a task requested"() {
        given:
        // Gradle shows the welcome message once for each Gradle user home
        executer.requireOwnGradleUserHomeDir("the welcome message shows in a Gradle user home where it never showed")
        executer.withWelcomeMessageEnabled()
        buildFile """
            tasks.register("hello") {
                doLast { println("hello from the task") }
            }
        """

        when:
        succeeds("--print-tools-path", "hello")

        then:
        assertPrintsToolsDirectory()
    }

    def "prints only the tools directory when agent mode is requested via #description"() {
        given:
        if (property) {
            propertiesFile << "org.gradle.agent=true"
        }
        executer.withEnvironmentVars(environment)

        when:
        succeeds("--print-tools-path", *arguments)

        then:
        assertPrintsToolsDirectory()
        errorOutput.empty
        file(".gradle/agent").assertDoesNotExist()

        where:
        description            | arguments   | environment                | property
        "command-line option"  | ["--agent"] | [:]                        | false
        "environment variable" | []          | [ORG_GRADLE_AGENT: "true"] | false
        "Gradle property"      | []          | [:]                        | true
    }

    private void assertPrintsToolsDirectory() {
        def toolsDir = distribution.gradleHomeDir.file("tools")
        toolsDir.assertIsDir()
        assert output.endsWith("\n")
        assert output.readLines().size() == 1
        assert new File(output.readLines()[0]) == toolsDir.canonicalFile
    }
}
