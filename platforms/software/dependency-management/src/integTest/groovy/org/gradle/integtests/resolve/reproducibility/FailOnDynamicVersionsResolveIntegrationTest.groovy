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

import groovy.transform.CompileStatic
import org.gradle.integtests.fixtures.GradleMetadataResolveRunner
import org.gradle.integtests.fixtures.executer.GradleContextualExecuter
import org.gradle.integtests.resolve.AbstractModuleDependencyResolveTest

import static org.gradle.integtests.fixtures.SuggestionsMessages.GET_HELP
import static org.gradle.integtests.fixtures.SuggestionsMessages.INFO_DEBUG
import static org.gradle.integtests.fixtures.SuggestionsMessages.SCAN
import static org.gradle.integtests.fixtures.SuggestionsMessages.STACKTRACE_MESSAGE

class FailOnDynamicVersionsResolveIntegrationTest extends AbstractModuleDependencyResolveTest {
    private static final String DYNAMIC_VERSIONS_DOCS = "Dynamic versions are explained in more detail at https://docs.gradle.org/current/userguide/dependency_versions.html#sec:declaring-dependency-with-dynamic-version."

    String getNotation() {
        "failOnDynamicVersions"
    }

    def setup() {
        buildFile << """
            configurations.all {
                resolutionStrategy.$notation()
            }
        """
    }

    def "does not fail with a project and direct dependency with non dynamic version"() {
        settingsFile << """
            include("other")
        """
        buildFile << """
            dependencies {
                conf(project(':other'))
                conf 'org:test:1.0'
            }
        """

        file("other/build.gradle") << """
            configurations.create('default')
        """
        repository {
            'org:test:1.0'()
        }

        when:
        repositoryInteractions {
            'org:test:1.0' {
                expectResolve()
            }
        }
        succeeds ':checkDeps'

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                project(":other", "test:other:unspecified") {
                    variant('default')
                    noArtifacts()
                }
                module('org:test:1.0')
            }
        }
    }

    def "fails to resolve a direct dependency using a dynamic version"() {
        enableProblemsApiCheck()
        buildFile << """
            dependencies {
                conf 'org:test:1.+'
            }
        """

        repository {
            'org:test:1.0'()
        }

        when:
        repositoryInteractions {
            'org:test' {
                expectVersionListing()
            }
            'org:test:1.0' {
                expectGetMetadata()
            }
        }
        fails ':checkDeps'

        then:
        failure.assertHasCause("Could not resolve org:test:1.+.")
        failure.assertHasCause("""The resolution strategy disallows dynamic versions, but org:test:1.0 was selected using dynamic versions:
   - org:test:1.+""")
        failure.assertHasResolutions(
            "Replace the dynamic versions with a static version, such as the currently selected version: 'org:test:1.0'.",
            DYNAMIC_VERSIONS_DOCS,
            STACKTRACE_MESSAGE,
            INFO_DEBUG,
            SCAN,
            GET_HELP
        )
        verifyAll(receivedProblem(0)) {
            fqid == 'Dependencies:Graph Resolution:Resolution strategy disallows dynamic versions'
            definition.documentationLink.url == "https://docs.gradle.org/${distribution.version.version}/userguide/dependency_versions.html#sec:declaring-dependency-with-dynamic-version"
        }
        if (GradleContextualExecuter.configCache) {
            // The configuration cache store resolves the graph again, then fails to write the unresolvable file collection
            verifyAll(receivedProblem(1)) {
                fqid == 'Dependencies:Graph Resolution:Resolution strategy disallows dynamic versions'
            }
            verifyAll(receivedProblem(2)) {
                fqid == 'Gradle:Configuration Cache:Error writing value'
            }
        }
    }

    def "fails to resolve a transitive dependency which uses a dynamic version"() {
        buildFile << """
            dependencies {
                conf 'org:test:1.0'
            }
        """

        repository {
            'org:test:1.0' {
                dependsOn 'org:transitive:1.+'
            }
            'org:transitive:1.0'()
        }

        when:
        repositoryInteractions {
            'org:test:1.0' {
                expectGetMetadata()
            }
            'org:transitive' {
                expectVersionListing()
                '1.0' {
                    expectGetMetadata()
                }
            }

        }
        fails ':checkDeps'

        then:
        failure.assertHasCause("""The resolution strategy disallows dynamic versions, but org:transitive:1.0 was selected using dynamic versions:
   - org:transitive:1.+""")
        failure.assertHasResolutions(
            "org:transitive:1.+ is selected transitively via org:test:1.0. Modify the resolution using a component metadata rule.",
            "Exclude the transitive dependency and declare a direct dependency on the static version org:transitive:1.0.",
            DYNAMIC_VERSIONS_DOCS,
            STACKTRACE_MESSAGE,
            INFO_DEBUG,
            SCAN,
            GET_HELP
        )
    }

    def "fails if a transitive dynamic selector participates in selection"() {
        buildFile << """
            dependencies {
                conf 'org:test:1.0'
                conf 'org:testB:1.0'
            }
        """

        repository {
            'org:test:1.0' {
                dependsOn 'org:transitive:1.+'
            }
            'org:testB:1.0' {
                dependsOn 'org:transitive:1.0'
            }
            'org:transitive:1.0'()
        }

        when:
        repositoryInteractions {
            'org:test:1.0' {
                expectGetMetadata()
            }
            'org:testB:1.0' {
                expectGetMetadata()
            }
            'org:transitive' {
                expectVersionListing()
                '1.0' {
                    expectGetMetadata()
                }
            }
        }
        fails ':checkDeps'

        then:
        failure.assertHasCause("""The resolution strategy disallows dynamic versions, but org:transitive:1.0 was selected using dynamic versions:
   - org:transitive:1.+""")
        failure.assertHasResolutions(
            "org:transitive:1.+ is selected transitively via org:test:1.0. Modify the resolution using a component metadata rule.",
            "Exclude the transitive dependency and declare a direct dependency on the static version org:transitive:1.0.",
            DYNAMIC_VERSIONS_DOCS,
            STACKTRACE_MESSAGE,
            INFO_DEBUG,
            SCAN,
            GET_HELP
        )
    }

    def "passes if a transitive dynamic selector doesn't participate in selection"() {
        buildFile << """
            dependencies {
                conf 'org:test:1.0'
                conf 'org:testB:1.0'
                conf 'org:testC:1.0'
            }

        """

        repository {
            'org:test:1.0' {
                dependsOn 'org:transitive:1.+'
            }
            'org:test:1.1' {
                dependsOn 'org:transitive:1.0'
            }
            'org:testB:1.0' {
                dependsOn 'org:transitive:1.0'
            }
            'org:testC:1.0' {
                dependsOn 'org:test:1.1'
            }
            'org:transitive:1.0'()
        }

        when:
        repositoryInteractions {
            'org:test' {
                '1.0' {
                    expectGetMetadata()
                }
                '1.1' {
                    expectResolve()
                }
            }
            'org:testB:1.0' {
                expectResolve()
            }
            'org:testC:1.0' {
                expectResolve()
            }
            'org:transitive' {
                expectVersionListing()
                '1.0' {
                    expectResolve()
                }
            }
        }
        succeeds ':checkDeps'

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                edge('org:test:1.0', 'org:test:1.1') {
                    byConflictResolution("between versions 1.1 and 1.0")
                    module('org:transitive:1.0')
                }
                module('org:testB:1.0') {
                    module('org:transitive:1.0')
                }
                module('org:testC:1.0') {
                    module('org:test:1.1')
                }
            }
        }
    }

    def "doesn't fail if selection within range"() {
        buildFile << """
            dependencies {
               conf 'org:test:[1.0, 2.0['
               conf 'org:testB:1.0'
            }
        """
        repository {
            'org:test' {
                '1.0'()
                '1.1'()
                '1.2'()
            }
            'org:testB:1.0' {
                dependsOn 'org:test:1.1' // solution within range
            }
        }
        when:
        repositoryInteractions {
            'org:test' {
                expectVersionListing()
                '1.2' {
                    expectGetMetadata()
                }
                '1.1' {
                    expectResolve()
                }
            }
            'org:testB:1.0' {
                expectResolve()
            }
        }
        run ':checkDeps'

        then:
        resolve.expectGraph {
            root(":", ":test:") {
                edge('org:test:[1.0, 2.0[', 'org:test:1.1')
                module('org:testB:1.0') {
                    module('org:test:1.1')
                }
            }
        }
    }

    def "fails if exact selector is below the range"() {
        buildFile << """
            dependencies {
               conf 'org:test:[1.2, 2.0['
               conf 'org:test:1.0'
            }
        """
        repository {
            'org:test' {
                '1.0'()
                '1.1'()
                '1.2'()
            }
        }
        when:
        repositoryInteractions {
            'org:test' {
                expectVersionListing()
                '1.2' {
                    expectGetMetadata()
                }
            }
        }
        fails ':checkDeps'

        then:
        failure.assertHasCause("""The resolution strategy disallows dynamic versions, but org:test:1.2 was selected using dynamic versions:
   - org:test:[1.2, 2.0[""")
        failure.assertHasResolutions(
            "Declare a static version for org:test, such as the currently selected version '1.2'.",
            "Add a dependency constraint with a static version of org:test that the version ranges accept, such as '1.2'.",
            DYNAMIC_VERSIONS_DOCS,
            STACKTRACE_MESSAGE,
            INFO_DEBUG,
            SCAN,
            GET_HELP
        )
    }

    def "does not suggest a static version when one already selects the component"() {
        buildFile << """
            dependencies {
               conf 'org:test:1.1'
               conf 'org:test:1.+'
            }
        """
        repository {
            'org:test' {
                '1.0'()
                '1.1'()
            }
        }
        when:
        repositoryInteractions {
            'org:test' {
                expectVersionListing()
                '1.0' {
                    allowAll()
                }
                '1.1' {
                    expectGetMetadata()
                }
            }
        }
        fails ':checkDeps'

        then:
        failure.assertHasCause("""The resolution strategy disallows dynamic versions, but org:test:1.1 was selected using dynamic versions:
   - org:test:1.+""")
        failure.assertHasResolutions(
            "Replace the dynamic versions with a static version, such as the currently selected version: 'org:test:1.1'.",
            DYNAMIC_VERSIONS_DOCS,
            STACKTRACE_MESSAGE,
            INFO_DEBUG,
            SCAN,
            GET_HELP
        )
    }

    def "does not suggest a static version for a strict range"() {
        buildFile << """
            dependencies {
               conf('org:test') {
                   version {
                       strictly '[1.0, 2.0['
                   }
               }
               conf 'org:test:1.1'
            }
        """
        repository {
            'org:test' {
                '1.0'()
                '1.1'()
            }
        }
        when:
        repositoryInteractions {
            'org:test:1.1' {
                expectGetMetadata()
            }
        }
        fails ':checkDeps'

        then:
        failure.assertHasCause("""The resolution strategy disallows dynamic versions, but org:test:1.1 was selected using dynamic versions:
   - org:test:{strictly [1.0, 2.0[}""")
        failure.assertHasResolutions(
            "Replace the dynamic versions with a static version, such as the currently selected version: 'org:test:1.1'.",
            DYNAMIC_VERSIONS_DOCS,
            STACKTRACE_MESSAGE,
            INFO_DEBUG,
            SCAN,
            GET_HELP
        )
    }

    def "fails with combination of selectors (#selector1 and #selector2)"() {
        buildFile << """
            dependencies {
               conf 'org:test:$selector1'
               conf 'org:testB:1.0'
            }
        """
        repository {
            'org:test' {
                '1.0'()
                '1.1'()
                '1.2'()
            }
            'org:testB:1.0' {
                dependsOn "org:test:$selector2"
            }
        }
        when:
        repositoryInteractions {
            'org:test' {
                expectVersionListing()
                '1.2' {
                    expectGetMetadata()
                }
                '1.0' {
                    allowAll()
                }
                '1.1' {
                    allowAll()
                }
            }
            'org:testB:1.0' {
                expectGetMetadata()
            }
        }
        fails ':checkDeps'

        then:
        failure.assertHasCause("Could not resolve org:test:$selector1.")
        failure.assertHasCause("The resolution strategy disallows dynamic versions, but org:test:1.2 was selected using dynamic versions:\n" + dynamicSelectors.collect { "   - org:test:$it" }.join("\n"))

        where:
        selector1        | selector2        | dynamicSelectors
        '[1.0, 2.0['     | '[1.0, 1.5['     | ['[1.0, 2.0[', '[1.0, 1.5[']
        latestNotation() | '1.1'            | [latestNotation()]
        '1.+'            | '[1.0, 1.5'      | ['1.+']
        '[1.0, 1.5['     | '[1.0, 2.0['     | ['[1.0, 1.5[', '[1.0, 2.0[']
        '1.1'            | latestNotation() | [latestNotation()]
        '[1.0, 1.5['     | '1.+'            | ['[1.0, 1.5[', '1.+']
        latestNotation() | latestNotation() | [latestNotation()]
        '1.+'            | '+'              | ['1.+', '+']
    }

    @CompileStatic
    static Closure<String> latestNotation() {
        return new Closure(this) {
            @Override
            Object call() {
                return GradleMetadataResolveRunner.useIvy() ? "latest.integration" : "latest.release"
            }

            @Override
            String toString() {
                return GradleMetadataResolveRunner.useIvy() ? "latest.integration" : "latest.release"
            }
        }
    }
}
