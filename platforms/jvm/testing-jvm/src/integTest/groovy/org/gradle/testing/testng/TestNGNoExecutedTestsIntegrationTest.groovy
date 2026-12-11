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

package org.gradle.testing.testng

import org.gradle.integtests.fixtures.AbstractIntegrationSpec

import static org.gradle.testing.fixture.TestNGCoverage.NEWEST

/**
 * Tests the warning logged when TestNG discovers test suites, but none of them executes a test.
 */
class TestNGNoExecutedTestsIntegrationTest extends AbstractIntegrationSpec {
    def "warns when a test with an empty data provider executes no tests"() {
        given:
        buildFile """
            plugins {
                id 'java'
            }

            ${mavenCentralRepository()}

            testing.suites.test {
                useTestNG('$NEWEST')
            }
        """
        javaFile "src/test/java/EmptyDataProviderTest.java", """
            import org.testng.annotations.DataProvider;
            import org.testng.annotations.Test;

            public class EmptyDataProviderTest {
                @DataProvider
                public Object[][] data() {
                    return new Object[0][];
                }

                @Test(dataProvider = "data")
                public void parameterized(String value) {}
            }
        """

        when:
        succeeds("test")

        then:
        outputContains("Test task ':test' discovered 1 test suite (EmptyDataProviderTest) but executed no tests.")
    }
}
