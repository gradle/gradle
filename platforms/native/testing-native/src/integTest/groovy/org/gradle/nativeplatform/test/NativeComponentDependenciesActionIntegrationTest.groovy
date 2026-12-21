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

package org.gradle.nativeplatform.test

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

class NativeComponentDependenciesActionIntegrationTest extends AbstractIntegrationSpec {

    def "can configure dependencies of #extension from #plugin in Groovy DSL"() {
        buildFile """
            plugins {
                id '$plugin'
            }

            $extension {
                dependencies {
                    implementation 'org.test:implementation:1.0'
                }
            }

            def configuration = configurations.getByName("$configuration")
            def summary = "\${configuration.name}=\${configuration.dependencies.collect { it.name }}"
            println(summary)
        """

        when:
        run 'help'

        then:
        outputContains("$configuration=[implementation]")

        where:
        plugin              | extension     | configuration
        'cpp-application'   | 'application' | 'implementation'
        'cpp-library'       | 'library'     | 'implementation'
        'cpp-unit-test'     | 'unitTest'    | 'testImplementation'
        'swift-application' | 'application' | 'implementation'
        'swift-library'     | 'library'     | 'implementation'
        'xctest'            | 'xctest'      | 'testImplementation'
    }

    def "can configure dependencies of #extension from #plugin in Kotlin DSL"() {
        buildKotlinFile """
            plugins {
                id("$plugin")
            }

            $extension {
                dependencies {
                    // Compiles only when the receiver is the component's dependencies
                    val receiver: org.gradle.language.ComponentDependencies = this
                    implementation("org.test:implementation:1.0")
                }
            }

            val configuration = configurations.getByName("$configuration")
            val summary = "\${configuration.name}=\${configuration.dependencies.map { it.name }}"
            println(summary)
        """

        when:
        run 'help'

        then:
        outputContains("$configuration=[implementation]")

        where:
        plugin              | extension     | configuration
        'cpp-application'   | 'application' | 'implementation'
        'cpp-library'       | 'library'     | 'implementation'
        'cpp-unit-test'     | 'unitTest'    | 'testImplementation'
        'swift-application' | 'application' | 'implementation'
        'swift-library'     | 'library'     | 'implementation'
        'xctest'            | 'xctest'      | 'testImplementation'
    }

    def "can configure api dependencies of library from #plugin in Groovy DSL"() {
        buildFile """
            plugins {
                id '$plugin'
            }

            library {
                dependencies {
                    api 'org.test:api:1.0'
                }
            }

            def configuration = configurations.getByName("api")
            def summary = "\${configuration.name}=\${configuration.dependencies.collect { it.name }}"
            println(summary)
        """

        when:
        run 'help'

        then:
        outputContains("api=[api]")

        where:
        plugin << ['cpp-library', 'swift-library']
    }

    def "can configure api dependencies of library from #plugin in Kotlin DSL"() {
        buildKotlinFile """
            plugins {
                id("$plugin")
            }

            library {
                dependencies {
                    // Compiles only when the receiver is the library's dependencies
                    val receiver: org.gradle.language.LibraryDependencies = this
                    api("org.test:api:1.0")
                }
            }

            val configuration = configurations.getByName("api")
            val summary = "\${configuration.name}=\${configuration.dependencies.map { it.name }}"
            println(summary)
        """

        when:
        run 'help'

        then:
        outputContains("api=[api]")

        where:
        plugin << ['cpp-library', 'swift-library']
    }
}
