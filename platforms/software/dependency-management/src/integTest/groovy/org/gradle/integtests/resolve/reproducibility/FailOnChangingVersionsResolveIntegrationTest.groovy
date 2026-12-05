/*
 * Copyright 2019 the original author or authors.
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

package org.gradle.integtests.resolve.reproducibility

import org.gradle.integtests.fixtures.GradleMetadataResolveRunner
import org.gradle.integtests.fixtures.RequiredFeature
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter
import org.gradle.integtests.resolve.AbstractModuleDependencyResolveTest

import static org.hamcrest.CoreMatchers.allOf
import static org.hamcrest.CoreMatchers.endsWith
import static org.hamcrest.CoreMatchers.startsWith

class FailOnChangingVersionsResolveIntegrationTest extends AbstractModuleDependencyResolveTest {

    String getNotation() {
        "failOnChangingVersions"
    }

    def setup() {
        buildFile << """
            configurations.all {
                resolutionStrategy.$notation()
            }
        """
    }

    def "fails to resolve a direct changing dependency"() {
        enableProblemsApiCheck()
        buildFile << """
            dependencies {
                conf('org:test:1.0') {
                    changing = true
                }
            }
        """

        repository {
            'org:test:1.0'()
        }

        when:
        repositoryInteractions {
            'org:test:1.0' {
                expectGetMetadata()
            }
        }
        fails ':checkDeps'

        then:
        failure.assertHasCause("Could not resolve org:test:1.0.")
        failure.assertHasCause("The resolution strategy disallows changing versions, but org:test:1.0 was requested as changing.")
        failure.assertHasResolution("If org:test:1.0 does not change, remove 'changing = true' from the dependency declaration.")
        failure.assertHasResolution("If changing versions are expected, remove failOnChangingVersions() or failOnNonReproducibleResolution() from the resolution strategy.")
        verifyAll(receivedProblem(0)) {
            fqid == 'Dependencies:Graph Resolution:Resolution strategy disallows changing versions'
            definition.documentationLink.url == "https://docs.gradle.org/${distribution.version.version}/userguide/dependency_versions.html#sec:declaring-dependency-with-changing-version"
        }
        if (GradleContextualExecuter.configCache) {
            // The configuration cache store resolves the graph again, then fails to write the unresolvable file collection
            verifyAll(receivedProblem(1)) {
                fqid == 'Dependencies:Graph Resolution:Resolution strategy disallows changing versions'
            }
            verifyAll(receivedProblem(2)) {
                fqid == 'Gradle:Configuration Cache:Error writing value'
            }
        }
    }

    def "fails to resolve a transitive changing dependency"() {
        buildFile << """
            dependencies {
                conf('org:test:1.0')
                components {
                    withModule('org:testB') {
                        changing = true
                    }
                }
            }
        """

        repository {
            'org:test:1.0' {
                dependsOn 'org:testB:1.0'
            }
            'org:testB:1.0'()
        }

        when:
        repositoryInteractions {
            'org:test:1.0' {
                expectGetMetadata()
            }
            'org:testB:1.0' {
                expectGetMetadata()
            }
        }
        fails ':checkDeps'

        then:
        failure.assertHasCause("The resolution strategy disallows changing versions, but org:testB:1.0 is a changing version.")
        failure.assertHasResolution("Depend on a version of org:testB that is not changing, such as a release instead of a snapshot, and ensure it is not marked as changing by a component metadata rule.")
        failure.assertHasResolution("If changing versions are expected, remove failOnChangingVersions() or failOnNonReproducibleResolution() from the resolution strategy.")
    }

    @RequiredFeature(feature = GradleMetadataResolveRunner.REPOSITORY_TYPE, value = "maven")
    def "can deny a direct snapshot dependency (unique = #unique)"() {
        buildFile << """
            dependencies {
                conf('org:test:1.0-SNAPSHOT')
            }
        """

        repository {
            'org:test:1.0-SNAPSHOT' {
                withModule {
                    if (!unique) {
                        withNonUniqueSnapshots()
                    }
                }
            }
        }

        when:
        repositoryInteractions {
            'org:test:1.0-SNAPSHOT' {
                allowAll()
            }
        }
        fails ':checkDeps'

        then:
        failure.assertHasCause("Could not resolve org:test:1.0-SNAPSHOT.")
        failure.assertThatCause(allOf(startsWith("The resolution strategy disallows changing versions, but org:test:1.0-SNAPSHOT"), endsWith(" is a changing version.")))

        where:
        unique << [true, false]
    }

    @RequiredFeature(feature = GradleMetadataResolveRunner.REPOSITORY_TYPE, value = "maven")
    def "can deny a transitive snapshot dependency (unique = #unique)"() {
        buildFile << """
            dependencies {
                conf 'org:test:1.0'
            }
        """

        repository {
            'org:test:1.0' {
                dependsOn 'org:testB:1.0-SNAPSHOT' // oh noes!
            }
            'org:testB:1.0-SNAPSHOT' {
                withModule {
                    if (!unique) {
                        withNonUniqueSnapshots()
                    }
                }
            }
        }

        when:
        repositoryInteractions {
            'org:test:1.0' {
                expectGetMetadata()
            }
            'org:testB:1.0-SNAPSHOT' {
                allowAll()
            }
        }
        fails ':checkDeps'

        then:
        failure.assertThatCause(allOf(startsWith("The resolution strategy disallows changing versions, but org:testB:1.0-SNAPSHOT"), endsWith(" is a changing version.")))

        where:
        unique << [true, false]
    }
}
