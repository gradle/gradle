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

package org.gradle.integtests

import org.gradle.test.fixtures.file.TestFile
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions

/**
 * {@code ./gradlew --quiet --print-tools-path}, the command through which editors and agents find the {@code tools}
 * directory of the distribution that a build's wrapper selects.
 */
@Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = NOT_EMBEDDED_REASON)
class WrapperPrintToolsPathIntegrationTest extends AbstractWrapperIntegrationSpec {

    def "prints the tools directory of the distribution that the wrapper installs, on one line"() {
        given:
        prepareWrapper().run()
        executer.beforeExecute {
            withWelcomeMessageEnabled()
        }

        when: "the wrapper downloads the distribution"
        args '--quiet', '--print-tools-path'
        result = wrapperExecuter.run()

        then:
        printsToolsDirectory(result.output)

        when: "the distribution is installed already"
        args '--print-tools-path'
        result = wrapperExecuter.run()

        then:
        printsToolsDirectory(result.output)
    }

    private boolean printsToolsDirectory(String output) {
        TestFile toolsDir = installedDistribution().file("tools")
        toolsDir.assertIsDir()
        assert output.endsWith("\n")
        assert output.readLines().size() == 1
        assert new File(output.readLines()[0]).canonicalFile == toolsDir.canonicalFile
        true
    }

    private TestFile installedDistribution() {
        installationIn(executer.gradleUserHomeDir)
        def distDir = executer.gradleUserHomeDir.file("wrapper/dists").listFiles()[0].listFiles()[0]
        distDir.file("gradle-${distribution.version.baseVersion.version}")
    }
}
