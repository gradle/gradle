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
package org.gradle.testing.junit.junit4

import org.gradle.integtests.fixtures.TargetCoverage
import org.gradle.testing.AbstractTestRetryIntegrationTest

import static org.gradle.testing.fixture.JUnitCoverage.LATEST_JUNIT4_VERSION

@TargetCoverage({ [LATEST_JUNIT4_VERSION] })
class JUnit4TestRetryIntegrationTest extends AbstractTestRetryIntegrationTest implements JUnit4MultiVersionTest {

    @Override
    String getSkipTestStatement() {
        return "org.junit.Assume.assumeTrue(false);"
    }

    def "retries parameterized tests"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/java/acme/ParameterTests.java") << """
            package acme;

            import java.util.Arrays;
            import java.util.Collection;
            import org.junit.Test;
            import org.junit.runner.RunWith;
            import org.junit.runners.Parameterized;
            import org.junit.runners.Parameterized.Parameters;

            @RunWith(Parameterized.class)
            public class ParameterTests {
                @Parameters(name = "test({0})")
                public static Collection<Object[]> data() {
                    return Arrays.asList(new Object[][] { { "passes" }, { "flaky" } });
                }

                private final String parameter;

                public ParameterTests(String parameter) {
                    this.parameter = parameter;
                }

                @Test
                public void test() {
                    Attempts.failUntil(parameter, parameter.equals("flaky") ? 2 : 1);
                }
            }
        """

        when:
        succeeds("test")

        then: "only the failed invocation is retried"
        attempts("flaky") == 2
        attempts("passes") == 1
    }
}
