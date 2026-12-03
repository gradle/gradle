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

package org.gradle.initialization

import org.gradle.integtests.fixtures.AbstractIntegrationSpec
import org.gradle.integtests.fixtures.problems.ReceivedProblem

class MultipleBuildFilesIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        enableProblemsApiCheck()
    }

    def "warns when multiple build files exist in the same directory"() {
        given:
        // Create multiple build files
        file("build.gradle") << """
            // This is the selected build file
        """
        file("build.gradle.kts") << """
            // This file exists but should be ignored
        """
        file("build.gradle.dcl") << """
            // This file exists but should be ignored
        """

        when:
        expectKotlinScriptIgnoredDeprecation(testDirectory)
        succeeds('help')

        then:
        // Verify that a problem was reported
        verifyAll(multipleScriptsProblem) {
            definition.id.fqid == 'Gradle:Build Definition:Multiple script files in one directory'
            definition.id.displayName == 'Multiple script files in one directory'
            contextualLabel == "Multiple build script files were found in directory '${testDirectory}'"
            details.contains("Selected 'build.gradle'")
            details.contains("ignoring 'build.gradle.kts'")
            solutions.size() == 1
            def solution = solutions[0]
            solution.contains("Delete the files 'build.gradle.kts'")
            solution.contains("in directory '${testDirectory}'")
        }

        and:
        verifyKotlinScriptIgnoredDeprecationProblem(testDirectory)
    }

    def "does not warn when only one build file exists: #buildFileName"() {
        given:
        file(buildFileName) << "// This is the only build file"

        when:
        succeeds('help')

        then:
        collectedProblems.empty

        where:
        buildFileName << ['build.gradle', 'build.gradle.kts', 'build.gradle.dcl']
    }

    def "warns about all ignored files when three build files exist"() {
        given:
        file("build.gradle") << """
            // from groovy
        """
        file("build.gradle.kts") << """
            // from kotlin
        """
        file("build.gradle.dcl") << """
            // from dcl
        """

        when:
        expectKotlinScriptIgnoredDeprecation(testDirectory)
        succeeds('help')

        then:
        verifyAll(multipleScriptsProblem) {
            definition.id.fqid == 'Gradle:Build Definition:Multiple script files in one directory'
            definition.id.displayName == 'Multiple script files in one directory'
            contextualLabel == "Multiple build script files were found in directory '${testDirectory}'"
            details.contains("Selected 'build.gradle'")
            details.contains("'build.gradle.kts'")
            details.contains("'build.gradle.dcl'")
            solutions.size() == 1
            def solution = solutions[0]
            solution.contains("Delete the files")
            solution.contains("'build.gradle.kts'")
            solution.contains("'build.gradle.dcl'")
        }

        and:
        verifyKotlinScriptIgnoredDeprecationProblem(testDirectory)
    }

    def "uses the selected build file (Groovy over Kotlin)"() {
        given:
        file("build.gradle") << """
            task checkName {
                doLast {
                    println "From Groovy"
                }
            }
        """
        file("build.gradle.kts") << """
            tasks.register("checkName") {
                doLast {
                    println("From Kotlin")
                }
            }
        """

        when:
        expectKotlinScriptIgnoredDeprecation(testDirectory)
        succeeds('checkName')

        then:
        outputContains('From Groovy')

        and:
        // Still reports the problem
        multipleScriptsProblem.definition.id.fqid == 'Gradle:Build Definition:Multiple script files in one directory'

        and:
        verifyKotlinScriptIgnoredDeprecationProblem(testDirectory)
    }

    def "warns in composite build when included build has multiple build files"() {
        given:
        // Main build
        settingsFile << """
            rootProject.name = 'main-build'
            includeBuild 'included'
        """

        // Included build with multiple build files
        file("included/settings.gradle") << """
            rootProject.name = 'included-build'
        """
        file("included/build.gradle") << """
            // groovy
        """
        file("included/build.gradle.kts") << """
            // kotlin
        """

        when:
        expectKotlinScriptIgnoredDeprecation(file("included"))
        succeeds('help')

        then:
        // Should have a problem for the included build
        verifyAll(multipleScriptsProblem) {
            definition.id.fqid == 'Gradle:Build Definition:Multiple script files in one directory'
            definition.id.displayName == 'Multiple script files in one directory'
            contextualLabel.contains("Multiple build script files were found in directory")
            contextualLabel.contains("included")
            details.contains("Selected 'build.gradle'")
            details.contains("ignoring 'build.gradle.kts'")
        }

        and:
        verifyKotlinScriptIgnoredDeprecationProblem(file("included"))
    }

    def "does not emit a deprecation warning when the build files are #selected and #ignored"() {
        given:
        file(selected) << "// selected"
        file(ignored) << "// ignored"

        when:
        succeeds('help')

        then:
        verifyAll(multipleScriptsProblem) {
            details.contains("Selected '${selected}'")
            details.contains("ignoring '${ignored}'")
        }

        where:
        selected           | ignored
        'build.gradle'     | 'build.gradle.dcl'
        'build.gradle.kts' | 'build.gradle.dcl'
    }

    def "does not emit a deprecation warning when settings set the build file name to build.gradle"() {
        given:
        // With the configuration cache, Gradle also reports the multiple scripts problem when the build file name is set
        disableProblemsApiCheck()
        settingsFile << """
            rootProject.buildFileName = 'build.gradle'
        """
        buildFile << """
            println("from Groovy")
        """
        file("build.gradle.kts") << """
            println("from Kotlin")
        """

        when:
        succeeds('help')

        then:
        outputContains("from Groovy")
        outputDoesNotContain("from Kotlin")
    }

    def "emits the deprecation warning once for a project with build.gradle and build.gradle.kts in a multi-project build"() {
        given:
        settingsFile << """
            include 'sub'
        """
        file("sub/build.gradle") << "// groovy"
        file("sub/build.gradle.kts") << "// kotlin"

        when:
        expectKotlinScriptIgnoredDeprecation(file("sub"))
        succeeds('help')

        then:
        multipleScriptsProblem.contextualLabel.contains("sub")

        and:
        verifyKotlinScriptIgnoredDeprecationProblem(file("sub"))
    }

    private ReceivedProblem getMultipleScriptsProblem() {
        findReceivedProblem { it.definition.id.fqid == 'Gradle:Build Definition:Multiple script files in one directory' }
    }

    private void expectKotlinScriptIgnoredDeprecation(File directory) {
        executer.expectDocumentedDeprecationWarning(
            "Directory '${directory}' contains both 'build.gradle' and 'build.gradle.kts'. Gradle runs 'build.gradle'. " +
                "This behavior has been deprecated. " +
                "Starting with Gradle 10, Gradle will run 'build.gradle.kts'. " +
                "Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_9.html#kotlin_dsl_script_precedence"
        )
    }

    private void verifyKotlinScriptIgnoredDeprecationProblem(File directory) {
        verifyAll(findReceivedProblem { it.definition.id.fqid == 'Gradle:Deprecation:Groovy DSL script runs instead of Kotlin DSL script' }) {
            contextualLabel == "Directory '${directory}' contains both 'build.gradle' and 'build.gradle.kts'. Gradle runs 'build.gradle'. This behavior has been deprecated."
        }
    }
}
