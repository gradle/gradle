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

package org.gradle.ide.visualstudio

import org.gradle.ide.visualstudio.fixtures.AbstractVisualStudioIntegrationSpec
import org.gradle.ide.visualstudio.fixtures.ProjectFile
import org.gradle.test.precondition.Requires
import org.gradle.test.preconditions.TestExecutionPreconditions
import spock.lang.Issue

import static org.gradle.ide.fixtures.DistributionInGradleUserHome.runBuildsFromGradleUserHome

/**
 * Checks which Gradle wrapper the generated Visual Studio projects run.
 */
@Issue("https://github.com/gradle/gradle/issues/40163")
@Requires(value = TestExecutionPreconditions.NotEmbeddedExecutor, reason = "Builds run from a copy of the distribution")
class VisualStudioGradleWrapperIntegrationTest extends AbstractVisualStudioIntegrationSpec {

    def setup() {
        runBuildsFromGradleUserHome(executer, distribution)
    }

    def "projects of subprojects run the wrapper of the root project"() {
        given:
        settingsFile """
            rootProject.name = 'app'
            include 'exe', 'lib'
        """
        buildFile """
            apply plugin: 'visual-studio'
        """
        writeExeAndLibBuildFiles("")
        file(gradlew) << "wrapper script"

        when:
        succeeds ":visualStudio"

        then:
        commandsOf(projectFile("exe/exe.vcxproj")) == ["\"../${gradlew}\" -p \"..\" :exe:installDebug", "\"../${gradlew}\" -p \"..\" :exe:installRelease"]
        commandsOf(projectFile("lib/libDll.vcxproj")) == ["\"../${gradlew}\" -p \"..\" :lib:linkDebug", "\"../${gradlew}\" -p \"..\" :lib:linkRelease"]
    }

    def "projects run the wrapper in the root project directory when it differs from the settings directory"() {
        given:
        settingsFile """
            rootProject.name = 'app'
            rootProject.projectDir = file('root')
            include 'exe', 'lib'
        """
        buildFile "root/build.gradle", """
            apply plugin: 'visual-studio'
        """
        writeExeAndLibBuildFiles("root/")
        file("root/${gradlew}") << "wrapper script of the root project directory"
        file(gradlew) << "wrapper script of the settings directory"

        when:
        succeeds ":visualStudio"

        then:
        commandsOf(projectFile("root/exe/exe.vcxproj")) == ["\"../${gradlew}\" -p \"..\" :exe:installDebug", "\"../${gradlew}\" -p \"..\" :exe:installRelease"]
        commandsOf(projectFile("root/lib/libDll.vcxproj")) == ["\"../${gradlew}\" -p \"..\" :lib:linkDebug", "\"../${gradlew}\" -p \"..\" :lib:linkRelease"]
    }

    def "projects of an included build run the wrapper of that build"() {
        given:
        settingsFile """
            rootProject.name = 'app'
            include 'exe'
            includeBuild 'util'
        """
        buildFile """
            apply plugin: 'visual-studio'
        """
        buildFile "exe/build.gradle", """
            apply plugin: 'visual-studio'
            apply plugin: 'cpp-application'
        """
        settingsFile "util/settings.gradle", """
            rootProject.name = 'util'
        """
        buildFile "util/build.gradle", """
            apply plugin: 'visual-studio'
            apply plugin: 'cpp-library'
        """
        file(gradlew) << "wrapper script of the root build"
        file("util/${gradlew}") << "wrapper script of the included build"

        when:
        succeeds ":visualStudio"

        then:
        commandsOf(projectFile("exe/exe.vcxproj")) == ["\"../${gradlew}\" -p \"..\" :exe:installDebug", "\"../${gradlew}\" -p \"..\" :exe:installRelease"]
        commandsOf(projectFile("util/utilDll.vcxproj")) == ["\"${gradlew}\" :linkDebug", "\"${gradlew}\" :linkRelease"]
    }

    private void writeExeAndLibBuildFiles(String rootProjectPath) {
        buildFile "${rootProjectPath}exe/build.gradle", """
            apply plugin: 'visual-studio'
            apply plugin: 'cpp-application'

            dependencies {
                implementation project(':lib')
            }
        """
        buildFile "${rootProjectPath}lib/build.gradle", """
            apply plugin: 'visual-studio'
            apply plugin: 'cpp-library'
        """
    }

    private static List<String> commandsOf(ProjectFile projectFile) {
        projectFile.projectConfigurations.values().collect { it.buildCommand }.sort()
    }

    private String getGradlew() {
        hostGradleWrapperFile.name
    }
}
