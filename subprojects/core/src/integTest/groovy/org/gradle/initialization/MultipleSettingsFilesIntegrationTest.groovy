/*
 * Copyright 2025 the original author or authors.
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
import org.gradle.internal.scripts.ScriptingLanguages

class MultipleSettingsFilesIntegrationTest extends AbstractIntegrationSpec {

    def setup() {
        enableProblemsApiCheck()
    }


    /**
     * If this test breaks, it means a new scripting language has been added.
     * It's important that this test covers all accepted extensions.
     *
     * Please update the tests in this file, and add the new extension to the list below.
     */
    def "list of extensions are what we expect"() {
        ScriptingLanguages.all().collect {it.extension} == [
            ".gradle",
            ".gradle.kts",
            ".gradle.dcl"
        ]
    }

    def "warns when multiple settings files exist in the same directory"() {
        given:
        // Create multiple settings files
        file("settings.gradle") << """
            // This is the selected settings file
        """
        file("settings.gradle.kts") << """
            // This file exists but should be ignored
        """
        file("settings.gradle.dcl") << """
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
            contextualLabel == "Multiple settings script files were found in directory '${testDirectory}'"
            details.contains("Selected 'settings.gradle'")
            details.contains("ignoring 'settings.gradle.kts'")
            solutions.size() == 1
            def solution = solutions[0]
            solution.contains("Delete the files 'settings.gradle.kts'")
            solution.contains("in directory '${testDirectory}'")
        }

        and:
        verifyKotlinScriptIgnoredDeprecationProblem(testDirectory)
    }

    def "does not warn when only one settings file exists: #settingsFile"() {
        given:
        file(settingsFile) << "// This is the only settings file"

        when:
        succeeds('help')

        then:
        collectedProblems.empty

        where:
        settingsFile << ['settings.gradle', 'settings.gradle.kts', 'settings.gradle.dcl']
    }

    def "warns about all ignored files when three settings files exist"() {
        given:
        file("settings.gradle") << """
            rootProject.name = 'from-groovy'
        """
        file("settings.gradle.kts") << """
            rootProject.name = "from-kotlin"
        """
        file("settings.gradle.dcl") << """
            rootProject {
                name = "from-dcl"
            }
        """

        when:
        expectKotlinScriptIgnoredDeprecation(testDirectory)
        succeeds('help')

        then:
        verifyAll(multipleScriptsProblem) {
            definition.id.fqid == 'Gradle:Build Definition:Multiple script files in one directory'
            definition.id.displayName == 'Multiple script files in one directory'
            contextualLabel == "Multiple settings script files were found in directory '${testDirectory}'"
            details.contains("Selected 'settings.gradle'")
            details.contains("'settings.gradle.kts'")
            details.contains("'settings.gradle.dcl'")
            solutions.size() == 1
            def solution = solutions[0]
            solution.contains("Delete the files")
            solution.contains("'settings.gradle.kts'")
            solution.contains("'settings.gradle.dcl'")
        }

        and:
        verifyKotlinScriptIgnoredDeprecationProblem(testDirectory)
    }

    def "uses the selected settings file (Groovy over Kotlin)"() {
        given:
        file("settings.gradle") << """
            rootProject.name = 'from-groovy'
        """
        file("settings.gradle.kts") << """
            rootProject.name = "from-kotlin"
        """
        buildFile << """
            task checkName {
                def projectName = rootProject.name
                doLast {
                    println "Root project name: \${projectName}"
                }
            }
        """

        when:
        expectKotlinScriptIgnoredDeprecation(testDirectory)
        succeeds('checkName')

        then:
        outputContains('Root project name: from-groovy')

        and:
        // Still reports the problem
        multipleScriptsProblem.definition.id.fqid == 'Gradle:Build Definition:Multiple script files in one directory'

        and:
        verifyKotlinScriptIgnoredDeprecationProblem(testDirectory)
    }

    def "warns in composite build when included build has multiple settings files"() {
        given:
        // Main build
        settingsFile << """
            rootProject.name = 'main-build'
            includeBuild 'included'
        """

        // Included build with multiple settings files
        file("included/settings.gradle") << """
            rootProject.name = 'included-groovy'
        """
        file("included/settings.gradle.kts") << """
            rootProject.name = "included-kotlin"
        """
        file("included/build.gradle") << """
            group = 'org.example'
            version = '1.0'
        """

        when:
        expectKotlinScriptIgnoredDeprecation(file("included"))
        succeeds('help')

        then:
        // Should have a problem for the included build
        verifyAll(multipleScriptsProblem) {
            definition.id.fqid == 'Gradle:Build Definition:Multiple script files in one directory'
            definition.id.displayName == 'Multiple script files in one directory'
            contextualLabel.contains("Multiple settings script files were found in directory")
            contextualLabel.contains("included")
            details.contains("Selected 'settings.gradle'")
            details.contains("ignoring 'settings.gradle.kts'")
        }

        and:
        verifyKotlinScriptIgnoredDeprecationProblem(file("included"))
    }

    def "warns even when only using Kotlin settings file in practice"() {
        given:
        // Create settings.gradle but make it invalid
        file("settings.gradle") << """
            // This file exists but we'll verify Groovy is selected
            rootProject.name = 'from-groovy'
        """
        file("settings.gradle.kts") << """
            rootProject.name = "from-kotlin"
        """

        when:
        expectKotlinScriptIgnoredDeprecation(testDirectory)
        succeeds('help')

        then:
        // Even though Kotlin file might work fine, if both exist, a warning should be shown
        verifyAll(multipleScriptsProblem) {
            definition.id.fqid == 'Gradle:Build Definition:Multiple script files in one directory'
            details.contains("Selected 'settings.gradle'")
        }

        and:
        verifyKotlinScriptIgnoredDeprecationProblem(testDirectory)
    }

    private ReceivedProblem getMultipleScriptsProblem() {
        findReceivedProblem { it.definition.id.fqid == 'Gradle:Build Definition:Multiple script files in one directory' }
    }

    private void expectKotlinScriptIgnoredDeprecation(File directory) {
        executer.expectDocumentedDeprecationWarning(
            "Directory '${directory}' contains both 'settings.gradle' and 'settings.gradle.kts'. Gradle runs 'settings.gradle'. " +
                "This behavior has been deprecated. " +
                "Starting with Gradle 10, Gradle will run 'settings.gradle.kts'. " +
                "Consult the upgrading guide for further information: https://docs.gradle.org/current/userguide/upgrading_version_9.html#kotlin_dsl_script_precedence"
        )
    }

    private void verifyKotlinScriptIgnoredDeprecationProblem(File directory) {
        verifyAll(findReceivedProblem { it.definition.id.fqid == 'Gradle:Deprecation:Groovy DSL script runs instead of Kotlin DSL script' }) {
            contextualLabel == "Directory '${directory}' contains both 'settings.gradle' and 'settings.gradle.kts'. Gradle runs 'settings.gradle'. This behavior has been deprecated."
        }
    }
}
