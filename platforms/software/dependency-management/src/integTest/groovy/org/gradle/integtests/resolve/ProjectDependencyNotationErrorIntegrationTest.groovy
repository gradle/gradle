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

package org.gradle.integtests.resolve

import org.gradle.api.problems.Severity
import org.gradle.integtests.fixtures.AbstractIntegrationSpec

import static org.hamcrest.CoreMatchers.containsString

/**
 * Tests the error raised when a Project object is used directly as a dependency or dependency
 * constraint notation. This notation was deprecated in Gradle 9.6.0 and is an error since Gradle 10.0.0.
 */
class ProjectDependencyNotationErrorIntegrationTest extends AbstractIntegrationSpec {

    private static final String DEPENDENCY_MESSAGE = "Using a Project instance as a dependency notation is not supported."
    private static final String CONSTRAINT_MESSAGE = "Using a Project instance as a dependency constraint notation is not supported."

    // region Error expected

    def "fails when a Project object is used directly as dependency notation"() {
        given:
        buildFile """
            plugins { id 'java-library' }
            dependencies {
                implementation project
            }
        """

        expect:
        fails("dependencies")
        failure.assertThatCause(containsString(DEPENDENCY_MESSAGE))
    }

    def "fails when a subproject Project object is used via findProject"() {
        given:
        settingsFile "include 'sub'"
        buildFile "sub/build.gradle", """
            plugins { id 'java-library' }
        """
        buildFile """
            plugins { id 'java-library' }
            dependencies {
                implementation rootProject.findProject(':sub')
            }
        """

        expect:
        fails("dependencies")
        failure.assertThatCause(containsString(DEPENDENCY_MESSAGE))
    }

    def "fails when using dependencies.create with a Project object"() {
        given:
        buildFile """
            plugins { id 'java-library' }
            dependencies.create(project)
        """

        expect:
        fails("help")
        failure.assertThatCause(containsString(DEPENDENCY_MESSAGE))
    }

    def "fails when a Project object is passed to platform()"() {
        given:
        settingsFile "include 'sub'"
        buildFile "sub/build.gradle", """
            plugins { id 'java-platform' }
        """
        buildFile """
            plugins { id 'java-library' }
            dependencies {
                implementation platform(rootProject.findProject(':sub'))
            }
        """

        expect:
        fails("dependencies")
        failure.assertThatCause(containsString(DEPENDENCY_MESSAGE))
    }

    def "fails when a Project object is passed to testFixtures()"() {
        given:
        settingsFile "include 'sub'"
        buildFile "sub/build.gradle", """
            plugins {
                id 'java-library'
                id 'java-test-fixtures'
            }
        """
        buildFile """
            plugins { id 'java-library' }
            dependencies {
                implementation testFixtures(rootProject.findProject(':sub'))
            }
        """

        expect:
        fails("dependencies")
        failure.assertThatCause(containsString(DEPENDENCY_MESSAGE))
    }

    def "fails when a Project object is used as dependency constraint notation"() {
        given:
        buildFile """
            plugins { id 'java-library' }
            dependencies {
                constraints {
                    implementation project
                }
            }
        """

        expect:
        fails("dependencies")
        failure.assertThatCause(containsString(CONSTRAINT_MESSAGE))
    }

    def "reports the dependency notation error through the Problems API with solutions"() {
        given:
        enableProblemsApiCheck()
        buildFile """
            plugins { id 'java-library' }
            dependencies {
                implementation project
            }
        """

        when:
        fails("dependencies")

        then:
        verifyAll(receivedProblem) {
            definition.id.displayName == "Project used as dependency notation"
            definition.id.group.displayName == "Declaration"
            severity == Severity.ERROR
            contextualLabel == DEPENDENCY_MESSAGE
            solutions.size() == 3
            solutions.any { it.startsWith("Use the project(String) method") }
            solutions.any { it.contains("asDependency()") }
            solutions.any { it.contains("createProjectDependency") }
            definition.documentationLink.url.contains("upgrading_major_version_10.html#removal_of_project_dependency_notation")
        }
    }

    def "reports the dependency constraint notation error through the Problems API"() {
        given:
        enableProblemsApiCheck()
        buildFile """
            plugins { id 'java-library' }
            dependencies {
                constraints {
                    implementation project
                }
            }
        """

        when:
        fails("dependencies")

        then:
        verifyAll(receivedProblem) {
            definition.id.displayName == "Project used as dependency constraint notation"
            severity == Severity.ERROR
            contextualLabel == CONSTRAINT_MESSAGE
        }
    }

    // endregion

    // region No error when using the supported APIs

    def "no error when using project(path) on DependencyHandler"() {
        given:
        settingsFile "include 'sub'"
        buildFile "sub/build.gradle", """
            plugins { id 'java-library' }
        """
        buildFile """
            plugins { id 'java-library' }
            dependencies {
                implementation project(":sub")
            }
        """

        expect:
        succeeds("dependencies")
    }

    def "no error when using asDependency() on a Project"() {
        given:
        settingsFile "include 'sub'"
        buildFile "sub/build.gradle", """
            plugins { id 'java-library' }
        """
        buildFile """
            plugins { id 'java-library' }
            def sub = project(":sub")
            dependencies {
                implementation sub.asDependency()
            }
        """

        expect:
        succeeds("dependencies")
    }

    def "no error when using dependencyFactory createProjectDependency"() {
        given:
        settingsFile "include 'sub'"
        buildFile "sub/build.gradle", """
            plugins { id 'java-library' }
        """
        buildFile """
            plugins { id 'java-library' }
            dependencies {
                implementation project.dependencyFactory.createProjectDependency(":sub")
            }
        """

        expect:
        succeeds("dependencies")
    }

    def "no error when creating a constraint using project(path)"() {
        given:
        settingsFile "include 'sub'"
        buildFile "sub/build.gradle", """
            plugins { id 'java-library' }
        """
        buildFile """
            plugins { id 'java-library' }
            dependencies {
                constraints {
                    implementation project(":sub")
                }
            }
        """

        expect:
        succeeds("dependencies")
    }

    // endregion
}
