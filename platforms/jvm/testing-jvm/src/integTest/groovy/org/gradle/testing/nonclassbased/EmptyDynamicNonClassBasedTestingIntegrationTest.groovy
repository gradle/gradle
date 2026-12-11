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

package org.gradle.testing.nonclassbased

/**
 * Tests Non-Class-Based Testing with an engine whose test definitions register no dynamic tests.
 */
class EmptyDynamicNonClassBasedTestingIntegrationTest extends AbstractNonClassBasedTestingIntegrationTest {
    @Override
    List<TestEngines> getEnginesToSetup() {
        return [TestEngines.EMPTY_RESOURCE_BASED_DYNAMIC]
    }

    def "warns when test definitions register no tests"() {
        given:
        buildFile """
            plugins {
                id 'java-library'
            }

            ${mavenCentralRepository()}

            testing.suites.test {
                ${enableEngineForSuite()}

                targets.all {
                    testTask.configure {
                        testDefinitionDirs.from("$DEFAULT_DEFINITIONS_LOCATION")
                    }
                }
            }
        """
        file("$DEFAULT_DEFINITIONS_LOCATION/SomeTestSpec.rbt") << """<?xml version="1.0" encoding="UTF-8" ?>
            <tests>
                <test name="foo" />
                <test name="bar" />
            </tests>
        """

        when:
        succeeds("test")

        then:
        outputContains("Test task ':test' discovered 1 test suite (SomeTestSpec.rbt) but executed no tests.")
    }

    def "warns although childless container and test nodes executed"() {
        given:
        buildFile """
            plugins {
                id 'java-library'
            }

            ${mavenCentralRepository()}

            testing.suites.test {
                ${enableEngineForSuite()}

                targets.all {
                    testTask.configure {
                        testDefinitionDirs.from("$DEFAULT_DEFINITIONS_LOCATION")
                        testLogging.showStandardStreams = true
                    }
                }
            }
        """
        file("$DEFAULT_DEFINITIONS_LOCATION/SomeTestSpec.rbt") << """<?xml version="1.0" encoding="UTF-8" ?>
            <tests>
                <test name="foo" />
                <test name="bar" />
            </tests>
        """

        when:
        succeeds("test")

        then:
        // The engine executes both test definitions as CONTAINER_AND_TEST nodes without children
        outputContains("Executed SomeTestSpec.rbt - foo")
        outputContains("Executed SomeTestSpec.rbt - bar")

        and:
        // Gradle reports those nodes as suites, so it counts no executed tests and warns anyway.
        // This false positive goes away once such nodes are reported as tests.
        outputContains("Test task ':test' discovered 1 test suite (SomeTestSpec.rbt) but executed no tests.")
    }
}
