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

package org.gradle.testing.junit.junit4

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

import static org.gradle.testing.fixture.JUnitCoverage.LATEST_JUNIT4_VERSION

/**
 * Tests the warning logged when JUnit 4 discovers test suites, but none of them executes a test.
 */
class JUnit4NoExecutedTestsIntegrationTest extends AbstractIntegrationSpec {
    def setup() {
        buildFile """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing.suites.test {
                useJUnit('$LATEST_JUNIT4_VERSION')
            }
        """
    }

    def "warns when a parameterized test without parameters executes no tests"() {
        given:
        javaFile "src/test/java/EmptyParameterizedTest.java", """
            import java.util.Collections;
            import org.junit.Test;
            import org.junit.runner.RunWith;
            import org.junit.runners.Parameterized;

            @RunWith(Parameterized.class)
            public class EmptyParameterizedTest {
                @Parameterized.Parameters
                public static Iterable<Object[]> data() {
                    return Collections.emptyList();
                }

                @Test
                public void parameterized() {}
            }
        """

        when:
        succeeds("test")

        then:
        outputContains("Test task ':test' discovered 1 test suite (EmptyParameterizedTest) but executed no tests.")
    }

    def "fails without warning when no tests are discovered"() {
        given:
        javaFile "src/test/java/NotATest.java", """
            public class NotATest {
                public void notATest() {}
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("There are test sources present and no filters are applied, but the test task did not discover any tests to execute.")
        outputDoesNotContain("executed no tests")
    }
}
