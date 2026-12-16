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

package org.gradle.testing.junit.jupiter

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

import static org.gradle.testing.fixture.JUnitCoverage.LATEST_JUPITER_VERSION

/**
 * Tests the warning logged when JUnit Jupiter discovers test suites, but none of them executes a test.
 */
class JUnitJupiterNoExecutedTestsIntegrationTest extends AbstractIntegrationSpec {
    static final String OPT_OUT = "If this is expected, this warning can be disabled by setting the 'failOnNoDiscoveredTests' property to false."

    def setup() {
        buildFile """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing.suites.test {
                useJUnitJupiter('$LATEST_JUPITER_VERSION')
            }
        """
    }

    def "warns when an empty test factory executes no tests"() {
        given:
        writeEmptyFactoryTest("EmptyFactoryTest")

        when:
        succeeds("test")

        then:
        outputContains("Test task ':test' discovered 1 test suite (EmptyFactoryTest) but executed no tests. This may indicate a misconfiguration. $OPT_OUT")
    }

    def "warns when a parameterized test with zero invocations executes no tests"() {
        given:
        javaFile "src/test/java/ZeroInvocationsTest.java", """
            import java.util.stream.Stream;
            import org.junit.jupiter.params.ParameterizedTest;
            import org.junit.jupiter.params.provider.MethodSource;

            public class ZeroInvocationsTest {
                static Stream<String> none() {
                    return Stream.empty();
                }

                @ParameterizedTest(allowZeroInvocations = true)
                @MethodSource("none")
                void parameterized(String value) {}
            }
        """

        when:
        succeeds("test")

        then:
        outputContains("Test task ':test' discovered 1 test suite (ZeroInvocationsTest) but executed no tests. This may indicate a misconfiguration. $OPT_OUT")
    }

    def "does not warn when another test executes"() {
        given:
        writeEmptyFactoryTest("EmptyFactoryTest")
        javaFile "src/test/java/RealTest.java", """
            import org.junit.jupiter.api.Test;

            public class RealTest {
                @Test
                void real() {}
            }
        """

        when:
        succeeds("test")

        then:
        outputDoesNotContain("executed no tests")
    }

    def "does not warn when failOnNoDiscoveredTests is disabled"() {
        given:
        writeEmptyFactoryTest("EmptyFactoryTest")
        buildFile """
            tasks.named('test', Test) {
                failOnNoDiscoveredTests = false
            }
        """

        when:
        succeeds("test")

        then:
        outputDoesNotContain("executed no tests")
    }

    def "lists only the first five discovered suites when more than five execute no tests"() {
        given:
        (1..6).each { writeEmptyFactoryTest("EmptyFactory${it}Test") }

        when:
        succeeds("test")

        then:
        outputContains("Test task ':test' discovered 6 test suites (EmptyFactory1Test, EmptyFactory2Test, EmptyFactory3Test, EmptyFactory4Test, EmptyFactory5Test, ...) but executed no tests. This may indicate a misconfiguration. $OPT_OUT")
    }

    def "lists discovered suites in sorted order"() {
        given:
        writeEmptyFactoryTest("ZuluTest")
        writeEmptyFactoryTest("MikeTest")
        writeEmptyFactoryTest("AlphaTest")

        when:
        succeeds("test")

        then:
        outputContains("Test task ':test' discovered 3 test suites (AlphaTest, MikeTest, ZuluTest) but executed no tests. This may indicate a misconfiguration. $OPT_OUT")
    }

    def "does not warn when the test filter matches no tests"() {
        given:
        writeEmptyFactoryTest("EmptyFactoryTest")

        when:
        fails("test", "--tests", "EmptyFactoryTest")

        then:
        failure.assertHasCause("No tests found for given includes: [EmptyFactoryTest](--tests filter)")
        outputDoesNotContain("Test task ':test' discovered 1 test suite (EmptyFactoryTest) but executed no tests. This may indicate a misconfiguration. $OPT_OUT")
    }

    def "does not warn when the test task is up-to-date"() {
        given:
        writeEmptyFactoryTest("EmptyFactoryTest")
        succeeds("test")

        when:
        succeeds("test")

        then:
        skipped(":test")
        outputDoesNotContain("executed no tests")
    }

    private void writeEmptyFactoryTest(String className) {
        javaFile "src/test/java/${className}.java", """
            import java.util.stream.Stream;
            import org.junit.jupiter.api.DynamicTest;
            import org.junit.jupiter.api.TestFactory;

            public class ${className} {
                @TestFactory
                Stream<DynamicTest> none() {
                    return Stream.empty();
                }
            }
        """
    }
}
