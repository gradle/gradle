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

package org.gradle.testing.junit

import org.gradle.testing.AbstractTestRetryIntegrationTest

/**
 * Retrying tests written against the JUnit 4 API, which can be run by JUnit 4 or by the JUnit Vintage engine.
 */
abstract class AbstractJUnit4TestRetryIntegrationTest extends AbstractTestRetryIntegrationTest {

    /**
     * Whether all invocations of a parameterized test are run again when one of them fails.
     */
    abstract boolean isRerunsAllParameterizedIterations()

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

        then:
        attempts("flaky") == 2
        attempts("passes") == (rerunsAllParameterizedIterations ? 2 : 1)
    }

    def "retries parameterized tests in a super class"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/java/acme/AbstractTest.java") << """
            package acme;

            import org.junit.Test;

            public abstract class AbstractTest {
                private final int input;

                public AbstractTest(int input) {
                    this.input = input;
                }

                @Test
                public void test() {
                    Attempts.record("parameter-" + input);
                    if (input != 0) {
                        throw new RuntimeException("fail me!");
                    }
                }
            }
        """
        file("src/test/java/acme/ParameterTest.java") << """
            package acme;

            import java.util.Arrays;

            import org.junit.runner.RunWith;
            import org.junit.runners.Parameterized;
            import org.junit.runners.Parameterized.Parameters;

            @RunWith(Parameterized.class)
            public class ParameterTest extends AbstractTest {
                @Parameters(name = "{index}: test({0})")
                public static Iterable<Object[]> data() {
                   return Arrays.asList(new Object[][] { { 0 }, { 1 } });
                }

                public ParameterTest(int input) {
                    super(input);
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("parameter-0") == (rerunsAllParameterizedIterations ? 2 : 1)
        attempts("parameter-1") == 2
    }

    def "handles flaky runner"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        file("src/test/java/acme/FlakyRunnerTests.java") << """
            package acme;

            import org.junit.runners.BlockJUnit4ClassRunner;
            import org.junit.runner.RunWith;
            import org.junit.runner.notification.RunNotifier;

            @RunWith(FlakyRunnerTests.MyRunner.class)
            public class FlakyRunnerTests {

                public static class MyRunner extends BlockJUnit4ClassRunner {
                    public MyRunner(Class<?> type) throws Exception {
                        super(type);
                    }

                    public void run(RunNotifier notifier) {
                        Attempts.failUntil("runner", 2);
                        super.run(notifier);
                    }
                }

                @org.junit.Test
                public void someTest() {
                    Attempts.record("someTest");
                }
            }
        """

        when:
        succeeds("test")

        then:
        attempts("runner") == 2
        attempts("someTest") == 1
    }

    def "handles failure in rule #description the test"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        ruleTests("@org.junit.Rule public", failBefore)

        when:
        succeeds("test")

        then:
        attempts("rule") == 2
        attempts("ruleTest") == (failBefore ? 1 : 2)

        where:
        failBefore << [true, false]
        description = failBefore ? "before" : "after"
    }

    def "handles failure in class rule #description the tests"() {
        given:
        buildFile << """
            test.retry.maxRetries = 1
        """
        ruleTests("@org.junit.ClassRule public static", failBefore)

        when:
        succeeds("test")

        then:
        attempts("rule") == 2
        attempts("ruleTest") == (failBefore ? 1 : 2)

        where:
        failBefore << [true, false]
        description = failBefore ? "before" : "after"
    }

    def "retries the whole suite when a suite inside another suite matches the class retry criteria"() {
        given:
        buildFile << """
            test {
                filter {
                    includeTestsMatching('*OuterSuite')
                }
                retry {
                    maxRetries = 1
                    classRetry {
                        includeClasses.add('*InnerSuite')
                    }
                }
            }
        """
        file("src/test/java/acme/SuiteTests.java") << """
            package acme;

            import org.junit.Test;

            public class SuiteTests {
                @Test
                public void testOk() {
                    Attempts.record("SuiteTests.testOk");
                }

                @Test
                public void testFlaky() {
                    Attempts.failUntil("SuiteTests.testFlaky", 2);
                }
            }
        """
        file("src/test/java/acme/InnerSuite.java") << """
            package acme;

            import org.junit.runner.RunWith;
            import org.junit.runners.Suite;

            @RunWith(Suite.class)
            @Suite.SuiteClasses(SuiteTests.class)
            public class InnerSuite {
            }
        """
        file("src/test/java/acme/OuterSuite.java") << """
            package acme;

            import org.junit.runner.RunWith;
            import org.junit.runners.Suite;

            @RunWith(Suite.class)
            @Suite.SuiteClasses(InnerSuite.class)
            public class OuterSuite {
            }
        """

        when:
        succeeds("test")

        then:
        attempts("SuiteTests.testFlaky") == 2
        attempts("SuiteTests.testOk") == 2
    }

    def "retries a test that fails because of unnecessary Mockito stubbings"() {
        given:
        buildFile << """
            dependencies {
                testImplementation 'org.mockito:mockito-core:4.11.0'
            }
            test.retry.maxRetries = 1
        """
        file("src/test/java/acme/TestWithUnnecessaryStubbings.java") << """
            package acme;

            import org.junit.Before;
            import org.junit.Test;
            import org.junit.runner.RunWith;
            import org.mockito.Mock;
            import org.mockito.junit.MockitoJUnitRunner;

            import static org.mockito.Mockito.when;

            @RunWith(MockitoJUnitRunner.class)
            public class TestWithUnnecessaryStubbings {
                @Mock
                CharSequence s;

                @Before
                public void setup() {
                    when(s.length()).thenReturn(3);
                }

                @Test
                public void someTest() {
                    Attempts.record("someTest");
                }
            }
        """

        when:
        fails("test")

        then:
        failure.assertHasCause("There were failing tests")
        attempts("someTest") == 2
    }

    private void ruleTests(String ruleFieldModifiers, boolean failBefore) {
        file("src/test/java/acme/RuleTests.java") << """
            package acme;

            public class RuleTests {

                public static class FailingRule implements org.junit.rules.TestRule {

                    @Override
                    public org.junit.runners.model.Statement apply(org.junit.runners.model.Statement base, org.junit.runner.Description description) {
                        return new org.junit.runners.model.Statement() {
                            @Override
                            public void evaluate() throws Throwable {
                                ${failBefore ? 'Attempts.failUntil("rule", 2);' : ''}
                                try {
                                    base.evaluate();
                                } finally {
                                    ${failBefore ? '' : 'Attempts.failUntil("rule", 2);'}
                                }
                            }
                        };
                    }
                }

                ${ruleFieldModifiers} FailingRule rule = new FailingRule();

                @org.junit.Test
                public void ruleTest() {
                    Attempts.record("ruleTest");
                }
            }
        """
    }
}
