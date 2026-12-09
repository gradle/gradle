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

package org.gradle.ide.xcode

import org.gradle.ide.xcode.fixtures.XcodeProjectPackage
import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.OsTestPreconditions
import org.gradle.test.preconditions.TestExecutionPreconditions
import spock.lang.Issue

import static org.gradle.ide.fixtures.DistributionInGradleUserHome.runBuildsFromGradleUserHome

/**
 * Configures the Xcode plugin in multi-project builds on hosts without Xcode.
 */
@Issue("https://github.com/gradle/gradle/issues/40163")
@Requires(value = OsTestPreconditions.NotWindows, reason = "Xcode projects reference Unix paths")
class XcodeMultiProjectConfigurationIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        settingsFile """
            rootProject.name = 'root'
            include 'app', 'lib'
        """
        buildFile """
            apply plugin: 'xcode'
        """
    }

    def "generates Xcode projects for C++ components in subprojects"() {
        given:
        writeCppAppAndLibBuildFiles()

        when:
        succeeds ":xcode"

        then:
        result.assertTasksScheduled(":xcode", ":xcodeWorkspace", ":xcodeWorkspaceWorkspaceSettings", ":xcodeProject", ":xcodeProjectWorkspaceSettings",
            ":app:xcodeProject", ":app:xcodeProjectWorkspaceSettings", ":app:xcodeScheme",
            ":lib:xcodeProject", ":lib:xcodeProjectWorkspaceSettings", ":lib:xcodeScheme")

        and:
        buildToolOf("app/app.xcodeproj") == executer.distribution.gradleHomeDir.file("bin/gradle").canonicalFile
        buildToolOf("lib/lib.xcodeproj") == executer.distribution.gradleHomeDir.file("bin/gradle").canonicalFile
    }

    def "configures Xcode for Swift components and XCTest suites in subprojects"() {
        given:
        buildFile "app/build.gradle", """
            apply plugin: 'xcode'
            apply plugin: 'swift-application'
            apply plugin: 'xctest'

            dependencies {
                implementation project(':lib')
            }
        """
        buildFile "lib/build.gradle", """
            apply plugin: 'xcode'
            apply plugin: 'swift-library'
            apply plugin: 'xctest'
        """

        expect:
        succeeds "help"
    }

    @Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "Builds run from a copy of the distribution")
    def "Xcode projects of subprojects run the wrapper of the root project"() {
        given:
        runBuildsFromGradleUserHome(executer, distribution)
        writeCppAppAndLibBuildFiles()
        file("gradlew") << "wrapper script"

        when:
        succeeds ":xcode"

        then:
        buildToolOf("app/app.xcodeproj") == file("gradlew").canonicalFile
        buildToolOf("lib/lib.xcodeproj") == file("gradlew").canonicalFile
    }

    private void writeCppAppAndLibBuildFiles() {
        buildFile "app/build.gradle", """
            apply plugin: 'xcode'
            apply plugin: 'cpp-application'

            dependencies {
                implementation project(':lib')
            }
        """
        buildFile "lib/build.gradle", """
            apply plugin: 'xcode'
            apply plugin: 'cpp-library'
        """
    }

    private File buildToolOf(String xcodeProjectPath) {
        new File(new XcodeProjectPackage(file(xcodeProjectPath)).projectFile.gradleTarget.buildToolPath).canonicalFile
    }
}
