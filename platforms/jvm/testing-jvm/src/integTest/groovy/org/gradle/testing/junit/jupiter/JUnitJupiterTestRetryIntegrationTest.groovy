/*
 * Copyright 2010 the original author or authors.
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
package org.gradle.testing.junit.jupiter

import org.gradle.integtests.fixtures.TargetCoverage
import org.gradle.testing.AbstractTestRetryIntegrationTest

import static org.gradle.testing.fixture.JUnitCoverage.JUNIT_JUPITER

@TargetCoverage({ JUNIT_JUPITER })
class JUnitJupiterTestRetryIntegrationTest extends AbstractTestRetryIntegrationTest implements JUnitJupiterMultiVersionTest {

    @Override
    String getSkipTestStatement() {
        return "org.junit.jupiter.api.Assumptions.assumeTrue(false);"
    }

    def "retries parameterized tests"() {
        given:
        buildFile << """
            dependencies {
                testImplementation 'org.junit.jupiter:junit-jupiter-params:${version}'
            }
            test.retry.maxRetries = 1
        """
        file("src/test/java/acme/ParameterTests.java") << """
            package acme;

            import org.junit.jupiter.params.ParameterizedTest;
            import org.junit.jupiter.params.provider.ValueSource;

            class ParameterTests {
                @ParameterizedTest
                @ValueSource(strings = { "passes", "flaky" })
                void test(String parameter) {
                    Attempts.failUntil(parameter, parameter.equals("flaky") ? 2 : 1);
                }
            }
        """

        when:
        succeeds("test")

        then: "all invocations of the test method are retried, since they cannot be selected individually"
        attempts("flaky") == 2
        attempts("passes") == 2
    }

    def "retries dynamic tests"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/java/acme/DynamicTests.java") << """
            package acme;

            import java.util.Arrays;
            import java.util.Collection;
            import org.junit.jupiter.api.DynamicTest;
            import org.junit.jupiter.api.TestFactory;

            class DynamicTests {
                @TestFactory
                Collection<DynamicTest> tests() {
                    return Arrays.asList(
                        DynamicTest.dynamicTest("passes", () -> Attempts.failUntil("dynamic-passes", 1)),
                        DynamicTest.dynamicTest("flaky", () -> Attempts.failUntil("dynamic-flaky", 2))
                    );
                }
            }
        """

        when:
        succeeds("test")

        then: "all tests of the factory are retried, since they cannot be selected individually"
        attempts("dynamic-flaky") == 2
        attempts("dynamic-passes") == 2
    }

    def "retries a failing test in a nested class"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        nestedTests()

        when:
        succeeds("test")

        then:
        attempts("outer") == 1
        attempts("nested-passes") == 1
        attempts("nested-flaky") == 2
    }

    def "retries the whole nested class when it matches the class retry criteria by name"() {
        given:
        buildFile << """
            test.retry {
                maxRetries = 1
                classRetry {
                    includeClasses.add('*NestedTests\$Inner')
                }
            }
        """
        nestedTests()

        when:
        succeeds("test")

        then:
        attempts("outer") == 1
        attempts("nested-passes") == 2
        attempts("nested-flaky") == 2
    }

    def "retries the outer class including nested classes when it matches the class retry criteria by name"() {
        given:
        buildFile << """
            test.retry {
                maxRetries = 1
                classRetry {
                    includeClasses.add("*NestedTests")
                }
            }
        """
        nestedTests()

        when:
        succeeds("test")

        then:
        attempts("outer") == 2
        attempts("nested-passes") == 2
        attempts("nested-flaky") == 2
    }

    private void nestedTests() {
        file("src/test/java/acme/NestedTests.java") << """
            package acme;

            import org.junit.jupiter.api.Nested;
            import org.junit.jupiter.api.Test;

            class NestedTests {
                @Test
                void outer() {
                    Attempts.failUntil("outer", 1);
                }

                @Nested
                class Inner {
                    @Test
                    void passes() {
                        Attempts.failUntil("nested-passes", 1);
                    }

                    @Test
                    void flaky() {
                        Attempts.failUntil("nested-flaky", 2);
                    }
                }
            }
        """
    }
}
