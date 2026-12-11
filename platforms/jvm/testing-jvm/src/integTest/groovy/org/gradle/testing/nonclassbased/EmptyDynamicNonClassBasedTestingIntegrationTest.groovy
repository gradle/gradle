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
 * Tests Non-Class-Based Testing with an engine that runs each test definition file as a container that may register tests,
 * and each test in it as a {@code CONTAINER_AND_TEST} node without children.
 */
class EmptyDynamicNonClassBasedTestingIntegrationTest extends AbstractNonClassBasedTestingIntegrationTest {
    @Override
    List<TestEngines> getEnginesToSetup() {
        return [TestEngines.EMPTY_RESOURCE_BASED_DYNAMIC]
    }

    def setup() {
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
    }

    def "warns when test definition files register no tests"() {
        given:
        file("$DEFAULT_DEFINITIONS_LOCATION/SomeTestSpec.rbt") << """<?xml version="1.0" encoding="UTF-8" ?>
            <tests>
            </tests>
        """

        when:
        succeeds("test")

        then:
        outputContains("Test task ':test' discovered 1 test suite (SomeTestSpec.rbt) but executed no tests. This may indicate a misconfiguration. If this is expected, this warning can be disabled by setting the 'failOnNoDiscoveredTests' property to false.")
    }

    def "counts container and test nodes without children as executed tests"() {
        given:
        file("$DEFAULT_DEFINITIONS_LOCATION/SomeTestSpec.rbt") << """<?xml version="1.0" encoding="UTF-8" ?>
            <tests>
                <test name="foo" />
                <test name="bar" />
            </tests>
        """

        when:
        succeeds("test")

        then:
        outputContains("Executed SomeTestSpec.rbt - foo")
        outputContains("Executed SomeTestSpec.rbt - bar")
        outputDoesNotContain("executed no tests")

        and:
        resultsFor().assertTestPathsExecuted(":SomeTestSpec.rbt:SomeTestSpec.rbt - foo:SomeTestSpec.rbt - foo", ":SomeTestSpec.rbt:SomeTestSpec.rbt - bar:SomeTestSpec.rbt - bar")
    }
}
